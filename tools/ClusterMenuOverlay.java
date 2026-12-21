/* Host-only generator for the K3663/MU1425 navigation menu draft. */
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import jdk.internal.org.objectweb.asm.ClassReader;
import jdk.internal.org.objectweb.asm.ClassVisitor;
import jdk.internal.org.objectweb.asm.ClassWriter;
import jdk.internal.org.objectweb.asm.MethodVisitor;
import jdk.internal.org.objectweb.asm.Opcodes;

public final class ClusterMenuOverlay implements Opcodes {
    private static final String FACTORY = "de/audi/tghu/combi/hmi/CombiScreenFactory";
    private static final String FACTORY_HASH =
            "f6661ae07b8618756f6e295cef1ecfdba2b6eff3a685a9142ad5c33540f99a2e";
    private static final String DDP2 = "de/audi/tghu/hmi/view/combi/ddp2/";
    private static final String MENU = DDP2 + "CombiMenu";
    private static final String ACTION = DDP2 + "CombiAction";
    private static final String ADD = "(Lde/audi/tghu/hmi/view/AbstractWidget;)V";
    private static final String SIGNATURE = "(L" + FACTORY + ";)Lde/audi/atip/hmi/view/Screen;";

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            throw new IllegalArgumentException("Usage: ClusterMenuOverlay.java <stock-lsd.jar> <new-overlay.jar>");
        }
        String member = FACTORY + ".class";
        byte[] stock;
        try (JarFile input = new JarFile(args[0])) {
            JarEntry entry = input.getJarEntry(member);
            if (entry == null) {
                throw new IllegalArgumentException("Missing " + member);
            }
            try (var stream = input.getInputStream(entry)) {
                stock = stream.readAllBytes();
            }
        }
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(stock));
        if (!FACTORY_HASH.equals(hash)) {
            throw new IllegalArgumentException("Stock CombiScreenFactory does not match K3663/MU1425: " + hash);
        }
        byte[] patched = patch(stock);
        try (var output = Files.newOutputStream(Path.of(args[1]), StandardOpenOption.CREATE_NEW);
             var jar = new JarOutputStream(output)) {
            jar.putNextEntry(new JarEntry(member));
            jar.write(patched);
            jar.closeEntry();
        }
    }

    private static byte[] patch(byte[] stock) {
        ClassReader reader = new ClassReader(stock);
        ClassWriter writer = new ClassWriter(reader, 0);
        ClassVisitor factory = new ClassVisitor(ASM8, writer) {
            private int patchedMenus;

            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                                             String signature, String[] exceptions) {
                MethodVisitor method = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (!SIGNATURE.equals(descriptor)) {
                    return method;
                }
                switch (name) {
                    case "kombiNavMenu":
                        return appendRow(method, 4);
                    case "kombiNavMenuActiveRG":
                        return appendRow(method, 5);
                    default:
                        return method;
                }
            }

            private MethodVisitor appendRow(MethodVisitor method, int stockRows) {
                return new MethodVisitor(ASM8, method) {
                    private int rows;
                    private boolean added;

                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name,
                                                String descriptor, boolean isInterface) {
                        if (opcode == INVOKEVIRTUAL && MENU.equals(owner) &&
                                "add".equals(name) && ADD.equals(descriptor)) {
                            rows++;
                        }
                        super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                    }

                    @Override
                    public void visitTypeInsn(int opcode, String type) {
                        if (opcode == NEW && (DDP2 + "CombiController").equals(type)) {
                            if (added || rows != stockRows) {
                                throw new IllegalStateException("Unexpected stock navigation menu layout");
                            }
                            // Local 14 is the CombiMenu in both pinned methods.
                            method.visitVarInsn(ALOAD, 14);
                            method.visitTypeInsn(NEW, ACTION);
                            method.visitInsn(DUP);
                            method.visitMethodInsn(INVOKESPECIAL, ACTION, "<init>", "()V", false);
                            method.visitInsn(DUP);
                            method.visitLdcInsn("Android Auto / CarPlay");
                            method.visitMethodInsn(INVOKEVIRTUAL, ACTION, "setText", "(Ljava/lang/String;)V", false);
                            method.visitInsn(DUP);
                            method.visitInsn(ICONST_5);
                            method.visitMethodInsn(INVOKEVIRTUAL, ACTION, "setWidgetID", "(I)V", false);
                            method.visitInsn(DUP);
                            method.visitInsn(ICONST_0);
                            method.visitMethodInsn(INVOKEVIRTUAL, ACTION, "setEnabled", "(Z)V", false);
                            method.visitMethodInsn(INVOKEVIRTUAL, MENU, "add", ADD, false);
                            added = true;
                        }
                        super.visitTypeInsn(opcode, type);
                    }

                    @Override
                    public void visitMaxs(int maxStack, int maxLocals) {
                        super.visitMaxs(Math.max(maxStack, 4), maxLocals);
                    }

                    @Override
                    public void visitEnd() {
                        if (!added || rows != stockRows) {
                            throw new IllegalStateException("Missing or unexpected navigation menu rows");
                        }
                        patchedMenus++;
                        super.visitEnd();
                    }
                };
            }

            @Override
            public void visitEnd() {
                if (patchedMenus != 2) {
                    throw new IllegalStateException("Expected both standard navigation menus");
                }
                super.visitEnd();
            }
        };
        reader.accept(factory, 0);
        return preserveStockMembers(stock, writer.toByteArray());
    }

    private static byte[] preserveStockMembers(byte[] stock, byte[] generated) {
        ClassReader original = new ClassReader(stock);
        ClassReader patched = new ClassReader(generated);
        // The OEM pool has duplicate entries. ASM can normalize references even
        // in untouched members; copy the raw members against the unchanged pool.
        if (patched.header < original.header ||
                !Arrays.equals(stock, 10, original.header, generated, 10, original.header)) {
            throw new IllegalStateException("Stock constant pool changed");
        }
        ByteBuffer oldMethods = methods(original, stock);
        ByteBuffer newMethods = methods(patched, generated);
        int count = Short.toUnsignedInt(oldMethods.getShort());
        if (count != Short.toUnsignedInt(newMethods.getShort())) {
            throw new IllegalStateException("Factory method count changed");
        }
        var output = new ByteArrayOutputStream(generated.length);
        output.write(generated, 0, patched.header);
        output.write(stock, original.header, oldMethods.position() - original.header);
        char[] oldChars = new char[original.getMaxStringLength()];
        char[] newChars = new char[patched.getMaxStringLength()];
        for (int i = 0; i < count; i++) {
            int oldStart = oldMethods.position();
            int newStart = newMethods.position();
            String name = original.readUTF8(oldStart + 2, oldChars);
            String descriptor = original.readUTF8(oldStart + 4, oldChars);
            if (!name.equals(patched.readUTF8(newStart + 2, newChars)) ||
                    !descriptor.equals(patched.readUTF8(newStart + 4, newChars))) {
                throw new IllegalStateException("Factory method order changed");
            }
            skipMember(oldMethods);
            skipMember(newMethods);
            if (SIGNATURE.equals(descriptor) &&
                    ("kombiNavMenu".equals(name) || "kombiNavMenuActiveRG".equals(name))) {
                output.write(generated, newStart, newMethods.position() - newStart);
            } else {
                output.write(stock, oldStart, oldMethods.position() - oldStart);
            }
        }
        output.write(stock, oldMethods.position(), oldMethods.remaining());
        return output.toByteArray();
    }

    private static ByteBuffer methods(ClassReader reader, byte[] bytes) {
        ByteBuffer data = ByteBuffer.wrap(bytes);
        data.position(reader.header + 6); // access_flags, this_class, super_class
        int interfaces = Short.toUnsignedInt(data.getShort());
        data.position(data.position() + 2 * interfaces);
        int fields = Short.toUnsignedInt(data.getShort());
        for (int i = 0; i < fields; i++) {
            skipMember(data);
        }
        return data;
    }

    private static void skipMember(ByteBuffer data) {
        data.position(data.position() + 6); // access_flags, name_index, descriptor_index
        int attributes = Short.toUnsignedInt(data.getShort());
        for (int i = 0; i < attributes; i++) {
            data.getShort(); // attribute_name_index
            int length = data.getInt();
            data.position(data.position() + length);
        }
    }
}
