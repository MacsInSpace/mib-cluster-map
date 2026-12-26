package local.clustermap;

import java.nio.ByteBuffer;

/**
 * mib-cluster-map: draws AaTouch's cursor on the newer Audi interface (AUG22,
 * AU37x, AU43x, AU62x, AU276), which has EALManager in place of HWGManager.
 * As the stock EALVisualFeedback does it: pixels in a direct ByteBuffer, an
 * image, a texture and a 2D image node, put on the root node above the
 * drawers and popups (its feedback is at 230, the statistics at 240). The
 * node is made once; moving is its translation, hiding its visibility.
 *
 * The engine draws only what is marked changed (partial rendering): a new
 * translation alone is not, so the dot stayed where it was first drawn
 * (A3 8V P5089, 2026-12-25). Each change marks the node before (its old place,
 * to clear) and after (its new one), then asks for one render, as the stock
 * EALManager.fireRenderEvent does: no repaint of the whole screen, which took
 * 118 ms there.
 *
 * The same look as AaTouchView's: its sizes, colours and rings, blended here
 * as there is no path to fill, 8x8 samples a pixel for smooth edges.
 *
 * Stock classes by reflection. HMI thread only. AaTouchView handles failures.
 */
final class AaTouchViewEal {
    private static final String WRAP = "de.esolutions.hmi.widgets.audi.base.eal.";
    private static final String EAL = "de.esolutions.graphics.eal.";
    private static final int RGBA_8888 = 6; // HMIImage.PIXEL_FORMAT_RGBA8888
    private static final int ON_TOP = 235, SAMPLES = 8;

    private static Object node;
    /* Day and night, each for the dot's sizes: DOT, DOT_TAP, DOT_GRAB. */
    private static final Object[][] textures = new Object[2][3];
    private static int drawnDot = (int) AaTouchView.DOT;
    private static final ByteBuffer[] pixels = new ByteBuffer[2];
    private static int theme = -1;
    private static boolean shown;
    /* Frames whose place is logged after the cursor is made, to see it move. */
    private static int placeLogs = 12;

    private AaTouchViewEal() {
    }

    /** False while the interface is not up yet. */
    static boolean show(Object gui, int x, int y, boolean night, int dot) throws Exception {
        int t = night ? 1 : 0;
        int k = dot == AaTouchView.DOT_GRAB ? 2 : dot == AaTouchView.DOT_TAP ? 1 : 0;
        dot = k == 2 ? AaTouchView.DOT_GRAB : k == 1 ? AaTouchView.DOT_TAP : (int) AaTouchView.DOT;
        if (textures[t][k] == null) {
            textures[t][k] = texture(gui, t, dot);
        }
        Class nc = Class.forName(EAL + "api.INode2DImage"), tc = Class.forName(EAL + "api.ITexture");
        if (node == null) {
            Object project = manager().getMethod("getProject", new Class[0]).invoke(gui, new Object[0]);
            Object n = nc.getConstructor(new Class[] {Class.forName(EAL + "api.IProject"),
                Class.forName("java.lang.String"), tc})
                    .newInstance(new Object[] {project, "clusterMapCursor", textures[t][k]});
            valid(n, "node");
            Object root = manager().getMethod("getMasterRoot", new Class[0]).invoke(gui, new Object[0]);
            Object ok = Class.forName(WRAP + "IWrappedManagedNode").getMethod("addToScreen",
                    new Class[] {Class.forName(EAL + "api.INode2D"), Integer.TYPE})
                    .invoke(root, new Object[] {n, new Integer(ON_TOP)});
            if (!Boolean.TRUE.equals(ok)) {
                throw new IllegalStateException("the node could not be put on screen");
            }
            node = n;
            theme = t;
            drawnDot = dot;
            AaTouch.log("cursor: made (24 px image, 9 px dot, 11 for a click, 13 while held, EAL node)");
        } else {
            invalidate(); // the old place, to clear
            if (theme != t || drawnDot != dot) {
                nc.getMethod("setTexture", new Class[] {tc}).invoke(node, new Object[] {textures[t][k]});
                theme = t;
                drawnDot = dot;
            }
        }
        int half = AaTouchView.SIZE / 2;
        nc.getMethod("setTranslation", new Class[] {Float.TYPE, Float.TYPE})
                .invoke(node, new Object[] {new Float(x - half), new Float(y - half)});
        if (!shown) {
            visible(true);
            shown = true;
        }
        boolean marked = invalidate(); // the new place
        render(gui);
        if (placeLogs > 0) {
            placeLogs--;
            AaTouch.log(new StringBuffer(64).append("cursor at ").append(x).append(' ').append(y)
                    .append(marked ? ", marked changed" : ", not marked changed").toString());
        }
        return true;
    }

    static void hide(Object gui) throws Exception {
        if (shown) {
            shown = false;
            invalidate();
            visible(false);
            render(gui);
        }
    }

    /* Marks the node's area to be drawn again; false if the engine says no. */
    private static boolean invalidate() throws Exception {
        return Boolean.TRUE.equals(Class.forName(EAL + "api.INode").getMethod("invalidateObject", new Class[0])
                .invoke(node, new Object[0]));
    }

    /* One render of what is marked, posted on the HMI thread by the stock manager. */
    private static void render(Object gui) throws Exception {
        if (gui != null) {
            manager().getMethod("fireRenderEvent", new Class[0]).invoke(gui, new Object[0]);
        }
    }

    static boolean shown() {
        return shown;
    }

    private static void visible(boolean on) throws Exception {
        Class.forName(EAL + "api.INode2DImage").getMethod("setVisible", new Class[] {Boolean.TYPE})
                .invoke(node, new Object[] {on ? Boolean.TRUE : Boolean.FALSE});
    }

    private static Class manager() throws Exception {
        return Class.forName(WRAP + "EALManager");
    }

    private static Object texture(Object gui, int t, int dot) throws Exception {
        int n = AaTouchView.SIZE;
        byte[] rgba = rgba(t == 1, dot);
        ByteBuffer b = ByteBuffer.allocateDirect(rgba.length);
        for (int i = 0; i < rgba.length; i++) {
            b.put(rgba[i]);
        }
        b.rewind();
        pixels[t] = b; // kept: the image may read it later
        Class ic = Class.forName(EAL + "api.IImage"), fi = Class.forName(EAL + "FlagImage");
        Object flags = manager().getMethod("getImageFlags", new Class[] {Integer.TYPE})
                .invoke(null, new Object[] {new Integer(RGBA_8888)});
        Object man = manager().getMethod("getManager", new Class[0]).invoke(null, new Object[0]);
        Object image = ic.getConstructor(new Class[] {Class.forName(EAL + "api.IManager"),
            Class.forName("java.nio.ByteBuffer"), Long.TYPE, Long.TYPE, fi})
                .newInstance(new Object[] {man, b, new Long(n), new Long(n), flags});
        valid(image, "image");
        Object tex = manager().getMethod("createTexture", new Class[] {ic, Class.forName(EAL + "FlagTexture")})
                .invoke(gui, new Object[] {image, manager().getMethod("getTextureFlags",
                        new Class[] {Integer.TYPE, Boolean.TYPE})
                        .invoke(null, new Object[] {new Integer(RGBA_8888), Boolean.FALSE})});
        valid(tex, "texture");
        manager().getMethod("destroy", new Class[] {Class.forName(EAL + "api.IObject")})
                .invoke(gui, new Object[] {image});
        return tex;
    }

    private static void valid(Object o, String what) throws Exception {
        if (o == null || !Boolean.TRUE.equals(o.getClass().getMethod("isValid", new Class[0])
                .invoke(o, new Object[0]))) {
            throw new IllegalStateException(AaTouch.cat("not valid: ", what));
        }
    }

    /** The cursor's pixels, red, green, blue, alpha (not multiplied by it). */
    static byte[] rgba(boolean night, int dot) {
        int n = AaTouchView.SIZE, rings = AaTouchView.HALO_ALPHA.length;
        int fill = night ? AaTouchView.NIGHT_FILL : AaTouchView.DAY_FILL;
        int halo = night ? AaTouchView.NIGHT_HALO : AaTouchView.DAY_HALO;
        byte[] out = new byte[n * n * 4];
        float mid = n / 2.0f + 0.5f, all = SAMPLES * SAMPLES;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                float a = 0, r = 0, g = 0, b = 0; // sums, colours times alpha
                for (int s = 0; s < SAMPLES * SAMPLES; s++) {
                    float dx = x + (s % SAMPLES + 0.5f) / SAMPLES - mid;
                    float dy = y + (s / SAMPLES + 0.5f) / SAMPLES - mid;
                    float d2 = dx * dx + dy * dy, sa = 0, sr = 0, sg = 0, sb = 0;
                    for (int i = 0; i <= rings; i++) { // outermost ring first, then the dot
                        float rad = dot / 2.0f + rings - i;
                        if (d2 > rad * rad) {
                            break; // the rest are smaller
                        }
                        int c = i < rings ? (AaTouchView.HALO_ALPHA[i] << 24) | halo : fill;
                        float ca = (c >>> 24) / 255.0f, rest = 1 - ca;
                        sa = ca + sa * rest;
                        sr = (c >> 16 & 255) * ca + sr * rest;
                        sg = (c >> 8 & 255) * ca + sg * rest;
                        sb = (c & 255) * ca + sb * rest;
                    }
                    a += sa;
                    r += sr;
                    g += sg;
                    b += sb;
                }
                int o = (y * n + x) * 4;
                if (a > 0) {
                    out[o] = (byte) (int) (r / a + 0.5f);
                    out[o + 1] = (byte) (int) (g / a + 0.5f);
                    out[o + 2] = (byte) (int) (b / a + 0.5f);
                    out[o + 3] = (byte) (int) (a / all * 255 + 0.5f);
                }
            }
        }
        return out;
    }
}
