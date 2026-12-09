package com.mhi2.vcview;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Timer;
import java.util.TimerTask;
import java.util.Vector;

public class VCViewWatcher {
    private static String lastView = "";
    private static Object bundleContext;
    private static Object clusterService;
    private static Object combiListener;
    private static Object combiNavi;
    private static Object viewSizeManager;
    private static Object bapStatus;
    private static Object viewSizeManagerOwner;
    private static Class appClass;
    private static Field listenerLargeMapField;
    private static Field viewSizeManagerField;
    private static Field bapContainerField;
    private static Field bapLargeMapField;
    private static Field bapStatusLargeMapField;
    private static Method bapPropertyMethod;
    private static Method bapStatusMethod;
    private static Method sportMethod;
    private static Object[] bapFct54Args = new Object[]{new Integer(54)};
    private static Timer timer;
    private static boolean loggedClusterService;
    private static boolean loggedCombiListener;
    private static boolean loggedCombiNavi;
    private static boolean loggedViewSizeManager;

    public static synchronized void setAppClass(Class cls) {
        appClass = cls;
    }

    public static synchronized void setBundleContext(Object bc) {
        bundleContext = bc;
    }

    public static synchronized void setServiceObject(Object obj) {
        discoverObject(obj);
    }

    public static synchronized void start() {
        if (timer != null) return;
        timer = new Timer(true);
        timer.scheduleAtFixedRate(new TimerTask() {
            public void run() {
                pollView();
            }
        }, 35L, 35L);
    }

    public static void onFct54(Object listener, boolean largeMapView) {
        if (listener != null) combiListener = listener;
        pollView();
    }

    private static synchronized void pollView() {
        if (clusterService == null || combiListener == null || combiNavi == null ||
            viewSizeManager == null) discoverObjects();
        if (combiListener == null && combiNavi == null) return;

        boolean largeFound = false;
        boolean large = false;

        if (combiListener != null) {
            if (listenerLargeMapField == null) listenerLargeMapField =
                findField(combiListener.getClass(), "largeMapView");
            if (listenerLargeMapField != null) {
                try {
                    Object value = listenerLargeMapField.get(combiListener);
                    if (value instanceof Boolean) {
                        large = ((Boolean)value).booleanValue();
                        largeFound = true;
                    }
                } catch (Throwable t) {}
            }
        }

        if (combiNavi != null) {
            try {
                if (bapPropertyMethod == null) {
                    bapPropertyMethod = combiNavi.getClass().getMethod(
                        "getBAPFunctionPropertyFSG", new Class[]{int.class});
                    bapPropertyMethod.setAccessible(true);
                }
                if (bapStatusMethod == null && bapPropertyMethod != null) {
                    Object property = bapPropertyMethod.invoke(combiNavi, bapFct54Args);
                    if (property != null) {
                        bapStatusMethod = property.getClass().getMethod("getLastStatus", new Class[0]);
                        bapStatusMethod.setAccessible(true);
                    }
                }
                if (bapPropertyMethod != null && bapStatusMethod != null) {
                    Object property = bapPropertyMethod.invoke(combiNavi, bapFct54Args);
                    if (property != null) {
                        bapStatus = bapStatusMethod.invoke(property, new Object[0]);
                    }
                }
                if (bapStatus != null) {
                    if (bapContainerField == null) {
                        bapContainerField = findField(bapStatus.getClass(), "asg_Hmi_State");
                    }
                    Object container = bapContainerField != null ?
                        bapContainerField.get(bapStatus) : bapStatus;
                    if (container != null && container != bapStatus) {
                        if (bapLargeMapField == null) {
                            bapLargeMapField = findField(container.getClass(), "largeMapView");
                        }
                    } else if (bapStatusLargeMapField == null) {
                        bapStatusLargeMapField = findField(bapStatus.getClass(), "largeMapView");
                    }
                    Field activeLargeField = container != null && container != bapStatus ?
                        bapLargeMapField : bapStatusLargeMapField;
                    Object largeOwner = container != null ? container : bapStatus;
                    if (activeLargeField != null) {
                        Object value = activeLargeField.get(largeOwner);
                        if (value instanceof Boolean) {
                            large = ((Boolean)value).booleanValue();
                            largeFound = true;
                        }
                    }
                }
            } catch (Throwable t) {}
        }

        if (!largeFound) return;
        if (large) {
            writeGalView("large");
            return;
        }

        resolveViewSizeManager();

        if (viewSizeManager != null) {
            try {
                if (sportMethod == null) {
                    sportMethod = viewSizeManager.getClass().getMethod(
                        "isSportskinSmallStage", new Class[0]);
                }
                Object value = sportMethod.invoke(viewSizeManager, new Object[0]);
                if (value instanceof Boolean) {
                    boolean sport = ((Boolean)value).booleanValue();
                    writeGalView(sport ? "sport" : "classic");
                    return;
                }
            } catch (Throwable t) {}
        }
        return;
    }

    private static void discoverObjects() {
        Vector current = new Vector();
        Vector next = new Vector();
        Vector visited = new Vector();
        if (clusterService != null) current.addElement(clusterService);
        if (combiListener != null) current.addElement(combiListener);
        if (combiNavi != null) current.addElement(combiNavi);

        resolveBundleContext();
        scanBundleContext(current);

        int depth = 0;
        while (!current.isEmpty() && depth < 8) {
            for (int i = 0; i < current.size(); i++) {
                Object obj = current.elementAt(i);
                if (obj == null) continue;
                boolean seen = false;
                for (int j = 0; j < visited.size(); j++) {
                    if (visited.elementAt(j) == obj) {
                        seen = true;
                        break;
                    }
                }
                if (seen) continue;
                visited.addElement(obj);

                discoverObject(obj);
                walkFields(obj, next);
            }
            current = next;
            next = new Vector();
            depth++;
        }

        resolveViewSizeManager();
    }

    private static void scanBundleContext(Vector current) {
        if (bundleContext == null) return;
        try {
            Method getRefs = bundleContext.getClass().getMethod(
                "getServiceReferences", new Class[]{String.class, String.class});
            Object[] refs = (Object[])getRefs.invoke(
                bundleContext, new Object[]{null, null});
            if (refs == null) return;
            Method getService = bundleContext.getClass().getMethod(
                "getService", new Class[]{Class.forName("org.osgi.framework.ServiceReference")});
            Method unget = bundleContext.getClass().getMethod(
                "ungetService", new Class[]{Class.forName("org.osgi.framework.ServiceReference")});
            Vector services = new Vector();
            Vector serviceRefs = new Vector();
            for (int i = 0; i < refs.length; i++) {
                Object ref = refs[i];
                if (ref == null) continue;
                Object service = getService.invoke(bundleContext,
                    new Object[]{ref});
                if (service != null) {
                    services.addElement(service);
                    serviceRefs.addElement(ref);
                    current.addElement(service);
                }
            }
            discoverServices(current);
            for (int i = 0; i < services.size(); i++) {
                Object service = services.elementAt(i);
                if (!isTargetService(service)) {
                    unget.invoke(bundleContext, new Object[]{serviceRefs.elementAt(i)});
                }
            }
        } catch (Throwable t) {}
    }

    private static void discoverServices(Vector services) {
        Vector next = new Vector();
        Vector visited = new Vector();
        int depth = 0;
        while (!services.isEmpty() && depth < 8) {
            for (int i = 0; i < services.size(); i++) {
                Object obj = services.elementAt(i);
                if (obj == null) continue;
                boolean seen = false;
                for (int j = 0; j < visited.size(); j++) {
                    if (visited.elementAt(j) == obj) {
                        seen = true;
                        break;
                    }
                }
                if (seen) continue;
                visited.addElement(obj);
                discoverObject(obj);
                walkFields(obj, next);
            }
            services = next;
            next = new Vector();
            depth++;
        }
    }

    private static boolean isTargetService(Object service) {
        if (service == null) return false;
        String name = service.getClass().getName();
        return "de.audi.tghu.navi.app.cluster.ClusterService".equals(name) ||
            "de.audi.tghu.navi.app.cluster.CombiBAPListener".equals(name) ||
            name.indexOf("CombiModuleNavi") >= 0 ||
            name.indexOf("CombiBAPServiceNavi") >= 0 ||
            name.indexOf("AppConnectorNavi") >= 0;
    }

    private static void discoverObject(Object obj) {
        if (obj == null) return;
        String name = obj.getClass().getName();
        if ("de.audi.tghu.navi.app.cluster.ClusterService".equals(name)) {
            clusterService = obj;
            if (!loggedClusterService) {
                loggedClusterService = true;
                debugLog("discovery: ClusterService found");
            }
        }
        if ("de.audi.tghu.navi.app.cluster.CombiBAPListener".equals(name)) {
            combiListener = obj;
            if (!loggedCombiListener) {
                loggedCombiListener = true;
                debugLog("discovery: CombiBAPListener found");
            }
        }
        if (name.indexOf("AppConnectorNavi") >= 0) {
            Field moduleFsgField = findField(obj.getClass(), "moduleFsg");
            if (moduleFsgField != null) {
                try {
                    discoverObject(moduleFsgField.get(obj));
                } catch (Throwable t) {}
            }
        }
        if (name.indexOf("CombiModuleNavi") >= 0 ||
            name.indexOf("CombiBAPServiceNavi") >= 0) {
            if (combiNavi == null || combiNavi != obj) {
                combiNavi = obj;
                bapPropertyMethod = null;
                bapStatusMethod = null;
                bapContainerField = null;
                bapLargeMapField = null;
                bapStatusLargeMapField = null;
                bapStatus = null;
            }
            if (!loggedCombiNavi) {
                loggedCombiNavi = true;
                debugLog("discovery: CombiModuleNavi found");
            }
        }
    }

    private static void resolveBundleContext() {
        if (bundleContext != null || appClass == null) return;
        try {
            Class framework = Class.forName("org.osgi.framework.FrameworkUtil");
            Method getBundle = framework.getMethod("getBundle", new Class[]{Class.class});
            Object bundle = getBundle.invoke(null, new Object[]{appClass});
            if (bundle != null) {
                Method getContext = bundle.getClass().getMethod("getBundleContext", new Class[0]);
                bundleContext = getContext.invoke(bundle, new Object[0]);
                if (bundleContext != null) debugLog("discovery: BundleContext found through FrameworkUtil");
            }
        } catch (Throwable t) {}
    }

    private static void resolveViewSizeManager() {
        if (viewSizeManager != null) return;
        Object[] roots = new Object[]{combiListener, clusterService, combiNavi};
        for (int i = 0; i < roots.length; i++) {
            Object root = roots[i];
            if (root == null) continue;
            Object[] result = findFieldValue(root, "viewSizeManagerFPK");
            if (result != null) {
                viewSizeManagerOwner = result[0];
                viewSizeManagerField = (Field)result[1];
                try {
                    viewSizeManager = viewSizeManagerField.get(viewSizeManagerOwner);
                } catch (Throwable t) {
                    viewSizeManager = null;
                }
                if (viewSizeManager != null) {
                    if (!loggedViewSizeManager) {
                        loggedViewSizeManager = true;
                        debugLog("discovery: viewSizeManagerFPK found");
                    }
                    return;
                }
            }
        }
    }

    private static Object[] findFieldValue(Object start, String fieldName) {
        Vector current = new Vector();
        Vector next = new Vector();
        Vector visited = new Vector();
        current.addElement(start);
        int depth = 0;
        while (!current.isEmpty() && depth < 8) {
            for (int i = 0; i < current.size(); i++) {
                Object obj = current.elementAt(i);
                if (obj == null) continue;
                if (obj.getClass().getName().startsWith("java.")) continue;
                boolean seen = false;
                for (int j = 0; j < visited.size(); j++) {
                    if (visited.elementAt(j) == obj) {
                        seen = true;
                        break;
                    }
                }
                if (seen) continue;
                visited.addElement(obj);
                Field field = findField(obj.getClass(), fieldName);
                if (field != null) {
                    try {
                        Object value = field.get(obj);
                        if (value != null) return new Object[]{obj, field};
                    } catch (Throwable t) {}
                }
                walkFields(obj, next);
            }
            current = next;
            next = new Vector();
            depth++;
        }
        return null;
    }

    private static Object findNamedObject(Object start, String marker) {
        if (start == null) return null;
        Vector current = new Vector();
        Vector next = new Vector();
        Vector visited = new Vector();
        current.addElement(start);
        int depth = 0;
        while (!current.isEmpty() && depth < 6) {
            for (int i = 0; i < current.size(); i++) {
                Object obj = current.elementAt(i);
                if (obj == null) continue;
                if (obj.getClass().getName().startsWith("java.")) continue;
                boolean seen = false;
                for (int j = 0; j < visited.size(); j++) {
                    if (visited.elementAt(j) == obj) {
                        seen = true;
                        break;
                    }
                }
                if (seen) continue;
                visited.addElement(obj);
                String name = obj.getClass().getName();
                if (name.indexOf(marker) >= 0) return obj;
                walkFields(obj, next);
            }
            current = next;
            next = new Vector();
            depth++;
        }
        return null;
    }

    private static void walkFields(Object obj, Vector next) {
        try {
            Class cls = obj.getClass();
            while (cls != null) {
                Field[] fields = cls.getDeclaredFields();
                for (int i = 0; i < fields.length; i++) {
                    try {
                        fields[i].setAccessible(true);
                        Object val = fields[i].get(obj);
                        if (val != null) next.addElement(val);
                    } catch (Throwable t) {}
                }
                cls = cls.getSuperclass();
            }
        } catch (Throwable t) {}
    }

    private static Field findField(Class cls, String name) {
        while (cls != null) {
            try {
                Field field = cls.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (Throwable t) {}
            cls = cls.getSuperclass();
        }
        return null;
    }

    private static void writeGalView(String view) {
        if (view == null || view.equals(lastView)) return;
        try {
            File tmp = new File("/tmp/gal_view.tmp");
            File dst = new File("/tmp/gal_view");
            FileOutputStream fos = new FileOutputStream(tmp);
            StringBuffer line = new StringBuffer(view);
            line.append('\n');
            fos.write(line.toString().getBytes("US-ASCII"));
            fos.close();
            if (!tmp.renameTo(dst)) {
                FileOutputStream fos2 = new FileOutputStream(dst);
                fos2.write(line.toString().getBytes("US-ASCII"));
                fos2.close();
                tmp.delete();
            }
            lastView = view;
            StringBuffer message = new StringBuffer("writeGalView: wrote view=");
            message.append(view);
            debugLog(message.toString());
        } catch (Throwable t) {
            StringBuffer error = new StringBuffer("writeGalView failed: ");
            error.append(t);
            debugLog(error.toString());
        }
    }

    public static void debugLog(String msg) {
        if (!new File("/tmp/aa_debug").exists()) return;
        FileWriter fw = null;
        try {
            File log = new File("/tmp/vcviewswitch.log");
            if (log.length() > 65536L && !log.delete()) {
                throw new java.io.IOException("could not reset oversized vcviewswitch.log");
            }
            fw = new FileWriter(log, true);
            fw.write(msg);
            fw.write('\n');
            fw.close();
            fw = null;
        } catch (Throwable t) {
            StringBuffer error = new StringBuffer("VCViewWatcher log write failed: ");
            error.append(t);
            System.err.println(error.toString());
        } finally {
            if (fw != null) {
                try {
                    fw.close();
                } catch (Throwable t) {
                    StringBuffer error = new StringBuffer("VCViewWatcher log close failed: ");
                    error.append(t);
                    System.err.println(error.toString());
                }
            }
        }
    }
}
