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
    private static Object bapStatusContainer;
    private static Field listenerLargeMapField;
    private static Field viewSizeManagerField;
    private static Field bapLargeMapField;
    private static Method bapPropertyMethod;
    private static Method bapStatusMethod;
    private static Method sportMethod;
    private static Object[] bapFct54Args = new Object[]{new Integer(54)};
    private static Timer timer;

    public static synchronized void setAppClass(Class cls) {}

    public static synchronized void setBundleContext(Object bc) {
        bundleContext = bc;
    }

    public static synchronized void setServiceObject(Object obj) {
        if (obj != null && "de.audi.tghu.navi.app.cluster.ClusterService".equals(obj.getClass().getName())) {
            clusterService = obj;
        }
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

    private static void pollView() {
        if (combiListener == null || combiNavi == null) discoverObjects();
        if (combiListener == null) return;

        boolean largeFound = false;
        boolean large = false;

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

        if (combiNavi != null) {
            try {
                if (bapPropertyMethod == null) {
                    bapPropertyMethod = combiNavi.getClass().getMethod(
                        "getBAPFunctionPropertyFSG", new Class[]{int.class});
                }
                if (bapStatusMethod == null && bapPropertyMethod != null) {
                    Object property = bapPropertyMethod.invoke(combiNavi, bapFct54Args);
                    if (property != null) {
                        bapStatusMethod = property.getClass().getMethod("getLastStatus", new Class[0]);
                        bapStatus = bapStatusMethod.invoke(property, new Object[0]);
                    }
                } else if (bapPropertyMethod != null) {
                    Object property = bapPropertyMethod.invoke(combiNavi, bapFct54Args);
                    if (property != null) {
                        bapStatus = bapStatusMethod.invoke(property, new Object[0]);
                    }
                }
                if (bapStatus != null) {
                    if (bapLargeMapField == null) {
                        bapLargeMapField = findNestedField(bapStatus, "asg_Hmi_State", "largeMapView");
                        if (bapLargeMapField == null) {
                            bapLargeMapField = findField(bapStatus.getClass(), "largeMapView");
                        }
                        if (bapLargeMapField != null) {
                            Field nestedOwner = findField(bapStatus.getClass(), "asg_Hmi_State");
                            if (nestedOwner == null) bapStatusContainer = null;
                        }
                    }
                    if (bapLargeMapField != null) {
                        Object owner = bapStatus;
                        if (bapStatusContainer != null) owner = bapStatusContainer;
                        Object value = bapLargeMapField.get(owner);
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

        if (viewSizeManager == null) {
            if (viewSizeManagerField == null) {
                viewSizeManagerField = findField(combiListener.getClass(), "viewSizeManagerFPK");
                if (viewSizeManagerField == null && clusterService != null) {
                    viewSizeManagerField = findField(clusterService.getClass(), "viewSizeManagerFPK");
                }
            }
            if (viewSizeManagerField != null) {
                try {
                    viewSizeManager = viewSizeManagerField.get(combiListener);
                    if (viewSizeManager == null && clusterService != null) {
                        viewSizeManager = viewSizeManagerField.get(clusterService);
                    }
                } catch (Throwable t) {}
            }
        }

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
        writeGalView("classic");
    }

    private static void discoverObjects() {
        Vector current = new Vector();
        Vector next = new Vector();
        Vector visited = new Vector();
        if (clusterService != null) current.addElement(clusterService);
        if (bundleContext != null) current.addElement(bundleContext);
        if (combiListener != null) current.addElement(combiListener);
        if (combiNavi != null) current.addElement(combiNavi);

        scanBundleContext();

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

                String name = obj.getClass().getName();
                if ("de.audi.tghu.navi.app.cluster.CombiBAPListener".equals(name)) {
                    combiListener = obj;
                }
                if (name.indexOf("CombiModuleNavi") >= 0 ||
                    name.indexOf("CombiBAPServiceNavi") >= 0) {
                    if (combiNavi == null) combiNavi = obj;
                }
                walkFields(obj, next);
            }
            current = next;
            next = new Vector();
            depth++;
        }

        if (combiListener == null && clusterService != null) {
            combiListener = findNamedObject(clusterService, "CombiBAPListener");
        }
        if (combiNavi == null && clusterService != null) {
            combiNavi = findNamedObject(clusterService, "CombiModuleNavi");
            if (combiNavi == null) combiNavi = findNamedObject(clusterService, "CombiBAPServiceNavi");
        }
    }

    private static void scanBundleContext() {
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
            for (int i = 0; i < refs.length; i++) {
                Object ref = refs[i];
                if (ref == null) continue;
                Object service = getService.invoke(bundleContext,
                    new Object[]{ref});
                if (service != null) {
                    String name = service.getClass().getName();
                    if ("de.audi.tghu.navi.app.cluster.CombiBAPListener".equals(name)) {
                        combiListener = service;
                    }
                    if (name.indexOf("CombiModuleNavi") >= 0 ||
                        name.indexOf("CombiBAPServiceNavi") >= 0) {
                        if (combiNavi == null) combiNavi = service;
                    }
                    if (combiListener != service && combiNavi != service &&
                        !"de.audi.tghu.navi.app.cluster.ClusterService".equals(name)) {
                        unget.invoke(bundleContext, new Object[]{ref});
                    }
                } else {
                    unget.invoke(bundleContext, new Object[]{ref});
                }
            }
        } catch (Throwable t) {}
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

    private static Field findNestedField(Object owner, String containerName, String leafName) {
        if (owner == null) return null;
        Field container = findField(owner.getClass(), containerName);
        if (container == null) return null;
        try {
            bapStatusContainer = container.get(owner);
            if (bapStatusContainer == null) return null;
            return findField(bapStatusContainer.getClass(), leafName);
        } catch (Throwable t) {
            return null;
        }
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
