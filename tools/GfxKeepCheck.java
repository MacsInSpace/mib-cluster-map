import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Verifies build/ClusterMapGfxKeep.jar against a converted stock lsd.jar of
 * MHI2_ER_AU57x_K3663:
 *  1. Runs WheelZoomCheck on UpdateGfxState + GfxKeep + ManeuverMapper +
 *     SideStreets + HudTelemetry (class version 46, bytecode verification,
 *     stock UpdateGfxState shape).
 *  2. Verifies every class, method (public or declared), constructor, and
 *     field (public or declared) accessed via Java reflection in GfxKeep and
 *     HudTelemetry against the stock lsd.jar class files.
 */
public final class GfxKeepCheck {
    static final int ACC_PUBLIC = 0x1, ACC_STATIC = 0x8;
    static ZipFile stockJar;
    static final Map<String, CInfo> cache = new HashMap<>();
    static int failures;

    static final class CInfo {
        String name, superName;
        int access;
        List<String> interfaces = new ArrayList<>();
        Map<String, Integer> methods = new HashMap<>();
        Map<String, Integer> fields = new HashMap<>();
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: java -Xverify:all tools/GfxKeepCheck.java <ClusterMapGfxKeep.jar> <stock lsd.jar>");
            System.exit(2);
        }
        stockJar = new ZipFile(args[1]);

        /* Check every reflected class, method, constructor, and field in K3663 */
        checkMethod("de/audi/tghu/navi/app/Navigation", "getInstance", "()", false, true);
        checkMethod("de/audi/tghu/navi/app/Navigation", "getFramework", "()", false, true);
        String csType = checkMethodReturnClass("de/audi/tghu/navi/app/Navigation", "getClusterService", "()");
        String gscType = checkMethodReturnClass("de/audi/tghu/navi/app/Navigation", "getGfxStreamController", "()");
        String miType = checkMethodReturnClass("de/audi/tghu/navi/app/Navigation", "getMapInterface", "()");

        if (gscType != null) {
            checkMethod(gscType, "switchViewMode", "(I)", false, false);
            checkMethod(gscType, "printGfxStreamStatus", "()", false, false);
        }
        if (miType != null) {
            String mapType = checkMethodReturnClass(miType, "getMap", "()");
            if (mapType != null) {
                String riType = checkMethodReturnClass(mapType, "getRouteInfo", "()");
                if (riType != null) {
                    checkMethod(riType, "setKombiStreetViewSelected", "(Z)", false, false);
                }
            }
        }

        if (csType != null) {
            /* Stock path reflected methods & fields on ClusterService */
            checkMethod(csType, "mostAvailable", "(Z)", false, false);
            checkMethod(csType, "updateRgActive", "(Z)", false, false);
            checkMethod(csType, "updateCurrentStreet", "(Ljava/lang/String;)", false, false);
            checkMethod(csType, "updateTurnToStreet", "(Ljava/lang/String;Z)", false, false);
            checkMethod(csType, "updateRGIString", "([S)", false, false);
            checkMethod(csType, "refreshDistanceToNextManeuver", "()", false, false);
            checkMethod(csType, "setRouteInfo", "([Lorg/dsi/ifc/komoview/RouteInfoElement;)", false, false);
            checkMethod(csType, "updateDistanceToDestination", "(I)", true, false);
            checkMethod(csType, "updateRemainingTravelTime", "(ZJ)", true, false);
            checkMethod(csType, "setDefaultValues", "()", true, false);

            String cilType = checkMethodReturnClass(csType, "getClusterInputListener", "()");
            if (cilType != null) checkMethod(cilType, "setFavoredViewMode", "(IZ)", false, false);
            String cvmType = checkMethodReturnClass(csType, "getClusterViewMode", "()");
            if (cvmType != null) checkMethod(cvmType, "getNewValidViewMode", "()", false, false);

            checkField(csType, "rgActive", "Z", true);
            checkField(csType, "rgiDataValid", "Z", true);
            checkField(csType, "travelParametersGroup", "Lde/audi/atip/hmi/model/ModelGroup;", true);
            checkField(csType, "distanceToManeuver", "Lde/audi/atip/metrics/Distance;", true);
            checkField(csType, "distanceToDestination", "Lde/audi/atip/metrics/Distance;", true);
            checkField(csType, "komoManager", "Lde/audi/tghu/navi/app/cluster/DSIKOMOManager;", true);
            checkField(csType, "combiService", "Lde/audi/atip/interapp/combi/ddp2/CombiService;", true);
        }

        checkMethod("de/audi/atip/hmi/model/ModelGroup", "flush", "()", false, false);
        checkMethod("de/audi/atip/metrics/Distance", "setValue", "(F)", false, false);
        checkMethod("de/audi/atip/metrics/Distance", "formatByMode", "(I)", false, false);

        checkMethod("org/dsi/ifc/navigation/DistanceToNextManeuver", "<init>", "(ZIZI)", false, false);
        checkMethod("de/audi/tghu/navi/app/command/DSIResponseContainer", "getInstance", "()", false, true);
        checkMethod("de/audi/tghu/navi/app/command/DSIResponseContainer", "setDistanceToNextManeuver",
                "(Lorg/dsi/ifc/navigation/DistanceToNextManeuver;)", false, false);
        checkMethod("de/audi/tghu/navi/app/command/DSIResponseContainer", "getRGIString", "()", false, false);
        String posType = checkMethodReturnClass("de/audi/tghu/navi/app/command/DSIResponseContainer", "getSoPosPosition", "()");
        if (posType != null) {
            checkField(posType, "speed", "I", false);
        }

        /* KOMO RouteInfoElement & DSIKOMONavInfo */
        checkMethod("org/dsi/ifc/komoview/ManeuverElement", "<init>", "()", false, false);
        checkField("org/dsi/ifc/komoview/ManeuverElement", "element", "I", false);
        checkField("org/dsi/ifc/komoview/ManeuverElement", "direction", "S", false);
        checkField("org/dsi/ifc/komoview/ManeuverElement", "attribute", "I", false);

        checkMethod("org/dsi/ifc/komoview/RouteInfoElement", "<init>", "()", false, false);
        checkField("org/dsi/ifc/komoview/RouteInfoElement", "distanceToElement", "Ljava/lang/String;", false);
        checkField("org/dsi/ifc/komoview/RouteInfoElement", "estimatedTimeToElement", "Ljava/lang/String;", false);
        checkField("org/dsi/ifc/komoview/RouteInfoElement", "distanceToManeuver", "Ljava/lang/String;", false);
        checkField("org/dsi/ifc/komoview/RouteInfoElement", "estimatedTimeToManeuver", "Ljava/lang/String;", false);
        checkField("org/dsi/ifc/komoview/RouteInfoElement", "routeInfoElementType", "I", false);
        checkField("org/dsi/ifc/komoview/RouteInfoElement", "maneuverDescriptor", "[Lorg/dsi/ifc/komoview/ManeuverElement;", false);
        checkField("org/dsi/ifc/komoview/RouteInfoElement", "turnToStreet", "Ljava/lang/String;", false);
        checkField("org/dsi/ifc/komoview/RouteInfoElement", "exitNumber", "Ljava/lang/String;", false);

        String navInfoType = checkMethodReturnClass("de/audi/tghu/navi/app/cluster/DSIKOMOManager", "getDSIKOMONavInfo", "()");
        if (navInfoType != null) {
            checkMethod(navInfoType, "setDistanceToNextManeuver", "(JIZ)", false, false);
            checkMethod(navInfoType, "setCurrentStreet", "(Ljava/lang/String;)", false, false);
            checkMethod(navInfoType, "setTurnToStreet", "(Ljava/lang/String;Ljava/lang/String;)", false, false);
            checkMethod(navInfoType, "setDistanceToDestination", "(JIZ)", false, false);
            checkMethod(navInfoType, "setETA", "(ISSSZZ)", false, false);
        }

        /* CombiAppConnector / Frame 5 verification & Direct DDP2 fallback */
        checkField("de/audi/tghu/combi/ddp2/fw/CombiAppConnector", "commandQueue",
                "Lde/audi/tghu/combi/ddp2/CombiCommandQueue;", true);
        checkField("de/audi/tghu/combi/ddp2/fw/CombiAppConnector", "frameStatusHandler",
                "Lde/audi/tghu/combi/ddp2/CombiFrameStatusHandler;", true);
        String dsiCtrlType = checkMethodReturnClass("de/audi/tghu/combi/ddp2/CombiCommandQueue", "getDSIController", "()");
        if (dsiCtrlType != null) {
            checkMethod(dsiCtrlType, "applicationNaviUpdate", "(II)", false, false);
            checkMethod(dsiCtrlType, "setManeuver", "(I[SZ)", false, false);
            checkMethod(dsiCtrlType, "updateText", "(ISLjava/lang/String;SZ)", false, false);
            checkMethod(dsiCtrlType, "setDistanceBar", "(ISZZ)", false, false);
            checkMethod(dsiCtrlType, "frameUpdate", "(Lorg/dsi/ifc/ddp20/UpdateRequest;)", false, false);
        }
        checkMethod("de/audi/tghu/combi/ddp2/CombiFrameStatusHandler", "getActiveNaviFrameID", "()", false, false);
        checkMethod("de/audi/tghu/combi/ddp2/CombiFrameStatusHandler", "getFrameStatusRequest", "(I)", false, false);
        checkMethod("de/audi/tghu/combi/ddp2/CombiFrameStatusHandler", "setActiveNaviFrame", "(I)", false, false);
        checkMethod("de/audi/tghu/combi/ddp2/CombiFrameStatusHandler", "resetFrameStatus", "(I)", false, false);
        checkMethod("de/audi/tghu/combi/ddp2/CombiFrameStatusHandler", "updateFrame", "(III)", false, false);

        checkMethod("de/audi/atip/hmi/combi/ddp2/CombiSignConverter", "convertSign", "(I)", false, true);
        checkMethod("de/audi/atip/hmi/combi/ddp2/CombiElementBankDDP2", "getInstance", "()", false, true);
        String intElemType = checkMethodReturnClass("de/audi/atip/hmi/combi/ddp2/CombiElementBankDDP2", "getIntegerElementAt", "(II)");
        if (intElemType != null) {
            checkMethod(intElemType, "setValue", "(I)", false, false);
            checkField(intElemType, "dirty", "Z", false);
        }
        String txtElemType = checkMethodReturnClass("de/audi/atip/hmi/combi/ddp2/CombiElementBankDDP2", "getTextElementAt", "(II)");
        if (txtElemType != null) {
            checkMethod(txtElemType, "setText", "(Ljava/lang/String;)", false, false);
            checkField(txtElemType, "deleteText", "Z", false);
            checkField(txtElemType, "dirty", "Z", false);
        }
        String rgiElemType = checkMethodReturnClass("de/audi/atip/hmi/combi/ddp2/CombiElementBankDDP2", "getRGIElement", "()");
        if (rgiElemType != null) {
            checkField(rgiElemType, "rgiStream", "[S", false);
            checkField(rgiElemType, "dirty", "Z", false);
        }
        checkMethod("de/audi/tghu/combi/ddp2/CombiApplicationStatusHandler", "setRGState", "(I)", false, true);
        checkMethod("de/audi/tghu/combi/ddp2/fw/CombiModelAccess", "setCombiRouteGuidanceStateChoiceValue", "(I)", false, true);
        checkMethod("org/dsi/ifc/ddp20/FrameUpdate", "<init>", "(II)", false, false);
        checkMethod("org/dsi/ifc/ddp20/UpdateRequest", "<init>", "(I[Lorg/dsi/ifc/ddp20/FrameUpdate;)", false, false);

        /* Framework, CarPlay session liveness, & SysConst */
        checkMethod("de/audi/atip/base/IFrameworkAccess", "getSysApp", "()", false, false);
        checkMethod("de/audi/atip/base/IFrameworkAccess", "getBundleCxt", "()", false, false);
        checkMethod("de/audi/atip/base/IFrameworkAccess", "startDSIService", "(Ljava/lang/String;I)", false, false);
        checkMethod("org/osgi/framework/BundleContext", "getServiceReference", "(Ljava/lang/String;)", false, false);
        if (lookup("org/dsi/ifc/carplay/DSICarplay") == null) {
            fail("class not found: org/dsi/ifc/carplay/DSICarplay");
        }
        checkMethod("de/audi/atip/sysapp/ISysApp", "getChoiceModelApp", "(I)", false, false);
        checkMethod("de/audi/atip/hmi/modelaccess/ChoiceModelApp", "getValue", "()", false, false);
        checkMethod("de/audi/atip/hmi/modelaccess/ChoiceModelApp", "setValue", "(I)", false, false);
        checkMethod("de/audi/atip/sysapp/SysConst", "getSysConst", "(I)", false, true);

        if (failures > 0) {
            System.out.println("GFXKEEP_REFLECTION_CHECK_FAILED (" + failures + ")");
            System.exit(1);
        }
        System.out.println("ok    all reflected K3663 classes, methods, constructors, and fields verified");

        /* Delegate bytecode / class-version / UpdateGfxState replacement check to WheelZoomCheck */
        WheelZoomCheck.main(new String[] {
            args[0],
            args[1],
            "de/audi/tghu/navi/app/cluster/UpdateGfxState",
            "local/clustermap/GfxKeep",
            "local/clustermap/ManeuverMapper",
            "local/clustermap/SideStreets",
            "local/clustermap/HudTelemetry"
        });
    }

    static String checkMethodReturnClass(String owner, String name, String paramsPrefix) throws IOException {
        String[] found = findMethodByParams(owner, name, paramsPrefix, false);
        if (found == null) {
            fail(owner + "." + name + paramsPrefix + ": method not found");
            return null;
        }
        int acc = Integer.parseInt(found[2]);
        if ((acc & ACC_PUBLIC) == 0) {
            fail(owner + "." + name + found[1] + ": not public");
        }
        String ret = found[1].substring(found[1].indexOf(')') + 1);
        if (ret.startsWith("L") && ret.endsWith(";")) {
            return ret.substring(1, ret.length() - 1);
        }
        return null;
    }

    static void checkMethod(String owner, String name, String paramsPrefix, boolean declaredOnly, boolean expectStatic) throws IOException {
        CInfo ci = lookup(owner);
        if (ci == null) {
            fail("class not found: " + owner);
            return;
        }
        if (!declaredOnly && (ci.access & ACC_PUBLIC) == 0) {
            fail("class not public for getMethod: " + owner);
        }
        String[] found = findMethodByParams(owner, name, paramsPrefix, declaredOnly);
        if (found == null) {
            fail(owner + "." + name + paramsPrefix + ": method not found");
            return;
        }
        int acc = Integer.parseInt(found[2]);
        if (!declaredOnly && (acc & ACC_PUBLIC) == 0) {
            fail(owner + "." + name + found[1] + ": called via getMethod but not public");
            return;
        }
        if (expectStatic && (acc & ACC_STATIC) == 0) {
            fail(owner + "." + name + found[1] + ": expected static method");
        }
    }

    static void checkField(String owner, String name, String expectedDesc, boolean declaredOnly) throws IOException {
        CInfo ci = lookup(owner);
        if (ci == null) {
            fail("class not found: " + owner);
            return;
        }
        String[] found = findField(owner, name, declaredOnly);
        if (found == null) {
            fail(owner + "." + name + ": field not found");
            return;
        }
        if (!found[1].equals(expectedDesc)) {
            fail(owner + "." + name + ": descriptor is " + found[1] + ", expected " + expectedDesc);
            return;
        }
        int acc = Integer.parseInt(found[2]);
        if (!declaredOnly && (acc & ACC_PUBLIC) == 0) {
            fail(owner + "." + name + ": accessed via getField but not public");
        }
    }

    static String[] findMethodByParams(String owner, String name, String paramsPrefix, boolean declaredOnly) throws IOException {
        CInfo ci = lookup(owner);
        if (ci == null) return null;
        String prefix = name + ":" + paramsPrefix;
        for (Map.Entry<String, Integer> e : ci.methods.entrySet()) {
            if (e.getKey().startsWith(prefix)) {
                String desc = e.getKey().substring(name.length() + 1);
                return new String[] { ci.name, desc, String.valueOf(e.getValue()) };
            }
        }
        if (declaredOnly) return null;
        if (ci.superName != null) {
            String[] f = findMethodByParams(ci.superName, name, paramsPrefix, false);
            if (f != null) return f;
        }
        for (String itf : ci.interfaces) {
            String[] f = findMethodByParams(itf, name, paramsPrefix, false);
            if (f != null) return f;
        }
        return null;
    }

    static String[] findField(String owner, String name, boolean declaredOnly) throws IOException {
        CInfo ci = lookup(owner);
        if (ci == null) return null;
        String prefix = name + ":";
        for (Map.Entry<String, Integer> e : ci.fields.entrySet()) {
            if (e.getKey().startsWith(prefix)) {
                String desc = e.getKey().substring(prefix.length());
                return new String[] { ci.name, desc, String.valueOf(e.getValue()) };
            }
        }
        if (declaredOnly) return null;
        if (ci.superName != null) {
            String[] f = findField(ci.superName, name, false);
            if (f != null) return f;
        }
        for (String itf : ci.interfaces) {
            String[] f = findField(itf, name, false);
            if (f != null) return f;
        }
        return null;
    }

    static CInfo lookup(String name) throws IOException {
        if (cache.containsKey(name)) return cache.get(name);
        CInfo info = null;
        ZipEntry e = stockJar.getEntry(name + ".class");
        if (e != null) {
            try (InputStream in = stockJar.getInputStream(e)) {
                info = parse(in.readAllBytes());
            }
        } else {
            try (InputStream in = ClassLoader.getSystemResourceAsStream(name + ".class")) {
                if (in != null) info = parse(in.readAllBytes());
            }
        }
        cache.put(name, info);
        return info;
    }

    static CInfo parse(byte[] b) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(b));
        CInfo info = new CInfo();
        in.readInt();
        in.readUnsignedShort();
        in.readUnsignedShort();
        int n = in.readUnsignedShort();
        Object[] pool = new Object[n];
        for (int i = 1; i < n; i++) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1: pool[i] = in.readUTF(); break;
                case 3: case 4: in.readInt(); break;
                case 5: case 6: in.readLong(); i++; break;
                case 7: case 8: case 16: case 19: case 20: pool[i] = new int[] { in.readUnsignedShort() }; break;
                case 9: case 10: case 11: case 12: case 17: case 18:
                    pool[i] = new int[] { in.readUnsignedShort(), in.readUnsignedShort() }; break;
                case 15: in.readUnsignedByte(); in.readUnsignedShort(); break;
                default: throw new IOException("constant tag " + tag);
            }
        }
        info.access = in.readUnsignedShort();
        info.name = (String) pool[((int[]) pool[in.readUnsignedShort()])[0]];
        int sup = in.readUnsignedShort();
        info.superName = sup == 0 ? null : (String) pool[((int[]) pool[sup])[0]];
        for (int k = in.readUnsignedShort(); k > 0; k--) {
            info.interfaces.add((String) pool[((int[]) pool[in.readUnsignedShort()])[0]]);
        }
        for (int pass = 0; pass < 2; pass++) {
            for (int k = in.readUnsignedShort(); k > 0; k--) {
                int acc = in.readUnsignedShort();
                String nm = (String) pool[in.readUnsignedShort()];
                String desc = (String) pool[in.readUnsignedShort()];
                (pass == 0 ? info.fields : info.methods).put(nm + ":" + desc, acc);
                for (int a = in.readUnsignedShort(); a > 0; a--) {
                    in.readUnsignedShort();
                    in.skipBytes(in.readInt());
                }
            }
        }
        return info;
    }

    static void fail(String s) {
        System.out.println("FAIL  " + s);
        failures++;
    }
}

