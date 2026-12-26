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
    private static Object lastmodeStorage;
    private static Object bapStatus;
    private static Class appClass;
    private static Vector extraRoots = new Vector();
    private static Field listenerLargeMapField;
    private static Field bapContainerField;
    private static Field bapLargeMapField;
    private static Field bapStatusLargeMapField;
    private static Method bapPropertyMethod;
    private static Method bapStatusMethod;
    private static Method getSkinMethod;
    private static Object[] bapFct54Args = new Object[]{new Integer(54)};
    private static Timer timer;
    private static boolean loggedClusterService;
    private static boolean loggedCombiListener;
    private static boolean loggedCombiNavi;
    private static boolean loggedLastmodeStorage;
    private static int lastLoggedSkin = -999;
    private static long lastDiscoveryMs;
    private static int discoveryAttempts;
    private static boolean pollRunning;

    public static synchronized void setAppClass(Class cls) {
        appClass = cls;
    }

    public static synchronized void setBundleContext(Object bc) {
        bundleContext = bc;
        discoveryAttempts = 0;
        lastDiscoveryMs = 0L;
    }

    public static void setServiceObject(Object obj) {
        synchronized (VCViewWatcher.class) {
            discoveryAttempts = 0;
            lastDiscoveryMs = 0L;
            if (obj != null && extraRoots.size() < 16) {
                boolean exists = false;
                for (int i = 0; i < extraRoots.size(); i++) {
                    if (extraRoots.elementAt(i) == obj) {
                        exists = true;
                        break;
                    }
                }
                if (!exists) extraRoots.addElement(obj);
            }
        }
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
        if (listener != null) {
            synchronized (VCViewWatcher.class) {
                combiListener = listener;
            }
        }
        pollView();
    }

    private static void pollView() {
        Object listener;
        Object navi;
        boolean doDiscover;
        synchronized (VCViewWatcher.class) {
            if (pollRunning) return;
            pollRunning = true;
            long now = System.currentTimeMillis();
            doDiscover = ((combiListener == null && combiNavi == null) ||
                lastmodeStorage == null) && now - lastDiscoveryMs >= 2000L &&
                discoveryAttempts < 30;
            if (doDiscover) {
                lastDiscoveryMs = now;
                discoveryAttempts++;
            }
        }
        try {
            if (doDiscover) discoverObjects();
            synchronized (VCViewWatcher.class) {
                listener = combiListener;
                navi = combiNavi;
            }
            if (listener == null && navi == null) return;

            boolean largeFound = false;
            boolean large = false;

            if (listener != null) {
                Field largeField = listenerLargeMapField;
                if (largeField == null) {
                    largeField = findField(listener.getClass(), "largeMapView");
                    synchronized (VCViewWatcher.class) {
                        if (listenerLargeMapField == null) listenerLargeMapField = largeField;
                        largeField = listenerLargeMapField;
                    }
                }
                if (largeField != null) {
                    try {
                        Object value = largeField.get(listener);
                        if (value instanceof Boolean) {
                            large = ((Boolean)value).booleanValue();
                            largeFound = true;
                        }
                    } catch (Throwable t) {}
                }
            }

            if (navi != null) {
                try {
                    Method propertyMethod = bapPropertyMethod;
                    if (propertyMethod == null) {
                        propertyMethod = navi.getClass().getMethod(
                            "getBAPFunctionPropertyFSG", new Class[]{int.class});
                        propertyMethod.setAccessible(true);
                        synchronized (VCViewWatcher.class) {
                            if (bapPropertyMethod == null) bapPropertyMethod = propertyMethod;
                            propertyMethod = bapPropertyMethod;
                        }
                    }
                    Method statusMethod = bapStatusMethod;
                    if (statusMethod == null && propertyMethod != null) {
                        Object property = propertyMethod.invoke(navi, bapFct54Args);
                        if (property != null) {
                            statusMethod = property.getClass().getMethod("getLastStatus", new Class[0]);
                            statusMethod.setAccessible(true);
                            synchronized (VCViewWatcher.class) {
                                if (bapStatusMethod == null) bapStatusMethod = statusMethod;
                                statusMethod = bapStatusMethod;
                            }
                        }
                    }
                    if (propertyMethod != null && statusMethod != null) {
                        Object property = propertyMethod.invoke(navi, bapFct54Args);
                        if (property != null) {
                            Object currentStatus = statusMethod.invoke(property, new Object[0]);
                            synchronized (VCViewWatcher.class) {
                                bapStatus = currentStatus;
                            }
                        }
                    }
                    Object currentStatus;
                    synchronized (VCViewWatcher.class) {
                        currentStatus = bapStatus;
                    }
                    if (currentStatus != null) {
                        Field containerField = bapContainerField;
                        if (containerField == null) {
                            containerField = findField(currentStatus.getClass(), "asg_Hmi_State");
                            synchronized (VCViewWatcher.class) {
                                if (bapContainerField == null) bapContainerField = containerField;
                                containerField = bapContainerField;
                            }
                        }
                        Object container = containerField != null ?
                            containerField.get(currentStatus) : currentStatus;
                        Field activeLargeField;
                        if (container != null && container != currentStatus) {
                            activeLargeField = bapLargeMapField;
                            if (activeLargeField == null) {
                                activeLargeField = findField(container.getClass(), "largeMapView");
                                synchronized (VCViewWatcher.class) {
                                    if (bapLargeMapField == null) bapLargeMapField = activeLargeField;
                                    activeLargeField = bapLargeMapField;
                                }
                            }
                        } else {
                            activeLargeField = bapStatusLargeMapField;
                            if (activeLargeField == null) {
                                activeLargeField = findField(currentStatus.getClass(), "largeMapView");
                                synchronized (VCViewWatcher.class) {
                                    if (bapStatusLargeMapField == null) bapStatusLargeMapField = activeLargeField;
                                    activeLargeField = bapStatusLargeMapField;
                                }
                            }
                        }
                        Object largeOwner = container != null ? container : currentStatus;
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

            Object storage;
            synchronized (VCViewWatcher.class) {
                storage = lastmodeStorage;
            }
            if (storage != null) {
                try {
                    Method skinMethod = getSkinMethod;
                    if (skinMethod == null) {
                        skinMethod = storage.getClass().getMethod("getSkin", new Class[0]);
                        skinMethod.setAccessible(true);
                        synchronized (VCViewWatcher.class) {
                            if (getSkinMethod == null) getSkinMethod = skinMethod;
                            skinMethod = getSkinMethod;
                        }
                    }
                    Object value = skinMethod.invoke(storage, new Object[0]);
                    if (value instanceof Integer) {
                        int skin = ((Integer)value).intValue();
                        if (skin != lastLoggedSkin) {
                            lastLoggedSkin = skin;
                            StringBuffer message = new StringBuffer("getSkin() returned: ");
                            message.append(skin);
                            debugLog(message.toString());
                        }
                        if (skin == 1) {
                            writeGalView("sport");
                            return;
                        } else if (skin == 0) {
                            writeGalView("classic");
                            return;
                        }
                    }
                } catch (Throwable t) {
                    StringBuffer message = new StringBuffer("getSkin() failed: ");
                    message.append(t);
                    debugLog(message.toString());
                }
            }

            // Not large, and the skin could not be read this time: a car last
            // seen in Sport stays there, so one failed read does not move the map.
            if (lastView.length() > 0 && !"sport".equals(lastView)) {
                writeGalView("classic");
            }
        } finally {
            synchronized (VCViewWatcher.class) {
                pollRunning = false;
            }
        }
    }

    private static void discoverObjects() {
        Vector current = new Vector();
        Vector visited = new Vector();
        Vector services = new Vector();
        Vector serviceRefs = new Vector();
        Object currentCluster;
        Object currentListener;
        Object currentNavi;
        Object[] rootsSnapshot;
        synchronized (VCViewWatcher.class) {
            currentCluster = clusterService;
            currentListener = combiListener;
            currentNavi = combiNavi;
            rootsSnapshot = new Object[extraRoots.size()];
            for (int i = 0; i < extraRoots.size(); i++) {
                rootsSnapshot[i] = extraRoots.elementAt(i);
            }
        }
        enqueue(current, currentCluster);
        enqueue(current, currentListener);
        enqueue(current, currentNavi);
        for (int i = 0; i < rootsSnapshot.length; i++) {
            enqueue(current, rootsSnapshot[i]);
        }

        resolveBundleContext();
        queryNamedServices(current, services, serviceRefs);
        scanBundleContext(current, services, serviceRefs);

        discoverServices(current, visited);

        releaseUnmatchedServices(services, serviceRefs);
    }

    private static void queryNamedServices(Vector current, Vector services, Vector serviceRefs) {
        if (lastmodeStorage != null) return;
        Object context;
        synchronized (VCViewWatcher.class) {
            context = bundleContext;
        }
        if (context == null) return;
        String[] targets = new String[]{
            "de.audi.atip.start.ILastmodeStorage",
            "de.audi.atip.start.ILastmodeHandler",
            "de.audi.atip.base.IFrameworkAccess"
        };
        try {
            Method getRef = context.getClass().getMethod(
                "getServiceReference", new Class[]{String.class});
            Method getService = context.getClass().getMethod(
                "getService", new Class[]{Class.forName("org.osgi.framework.ServiceReference")});
            for (int i = 0; i < targets.length; i++) {
                Object ref = getRef.invoke(context, new Object[]{targets[i]});
                if (ref != null) {
                    Object svc = getService.invoke(context, new Object[]{ref});
                    if (svc != null) {
                        services.addElement(svc);
                        serviceRefs.addElement(ref);
                        discoverObject(svc);
                        enqueue(current, svc);
                    }
                }
            }
        } catch (Throwable t) {}
    }

    private static void discoverServices(Vector current, Vector visited) {
        Vector next = new Vector();
        int depth = 0;
        while (!current.isEmpty() && depth < 6) {
            for (int i = 0; i < current.size(); i++) {
                Object obj = current.elementAt(i);
                if (obj == null) continue;
                if (isFrameworkObject(obj)) continue;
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
    }

    private static void scanBundleContext(Vector current, Vector services, Vector serviceRefs) {
        Object context;
        synchronized (VCViewWatcher.class) {
            context = bundleContext;
        }
        if (context == null) return;
        try {
            Method getRefs = context.getClass().getMethod(
                "getServiceReferences", new Class[]{String.class, String.class});
            Object[] refs = (Object[])getRefs.invoke(
                context, new Object[]{null, null});
            if (refs == null) return;
            Method getService = context.getClass().getMethod(
                "getService", new Class[]{Class.forName("org.osgi.framework.ServiceReference")});
            for (int i = 0; i < refs.length; i++) {
                Object ref = refs[i];
                if (ref == null) continue;
                Object service = getService.invoke(context,
                    new Object[]{ref});
                if (service != null) {
                    services.addElement(service);
                    serviceRefs.addElement(ref);
                    enqueue(current, service);
                }
            }
        } catch (Throwable t) {}
    }

    private static void releaseUnmatchedServices(Vector services, Vector refs) {
        Object context;
        synchronized (VCViewWatcher.class) {
            context = bundleContext;
        }
        if (context == null) return;
        try {
            Method unget = context.getClass().getMethod("ungetService",
                new Class[]{Class.forName("org.osgi.framework.ServiceReference")});
            for (int i = 0; i < services.size(); i++) {
                if (!isTargetService(services.elementAt(i))) {
                    unget.invoke(context, new Object[]{refs.elementAt(i)});
                }
            }
        } catch (Throwable t) {}
    }

    private static void enqueue(Vector queue, Object obj) {
        if (obj == null || isFrameworkObject(obj)) return;
        for (int i = 0; i < queue.size(); i++) {
            if (queue.elementAt(i) == obj) return;
        }
        queue.addElement(obj);
    }

    private static boolean isFrameworkObject(Object obj) {
        if (obj == null) return true;
        String name = obj.getClass().getName();
        return name.startsWith("java.") || name.startsWith("javax.") ||
            name.startsWith("org.osgi.") || name.startsWith("org.eclipse.") ||
            name.startsWith("de.dreisoft.");
    }

    private static boolean isTargetService(Object service) {
        if (service == null) return false;
        String name = service.getClass().getName();
        return "de.audi.tghu.navi.app.cluster.ClusterService".equals(name) ||
            "de.audi.tghu.navi.app.cluster.CombiBAPListener".equals(name) ||
            name.indexOf("CombiModuleNavi") >= 0 ||
            name.indexOf("CombiBAPServiceNavi") >= 0 ||
            name.indexOf("AppConnectorNavi") >= 0 ||
            implementsInterface(service, "de.audi.atip.base.IFrameworkAccess") ||
            implementsInterface(service, "de.audi.atip.start.ILastmodeStorage") ||
            implementsInterface(service, "de.audi.atip.start.ILastmodeHandler") ||
            name.indexOf("Lastmode") >= 0;
    }

    private static void discoverObject(Object obj) {
        if (obj == null) return;
        String name = obj.getClass().getName();
        boolean logCluster = false;
        boolean logListener = false;
        boolean logNavi = false;
        if ("de.audi.tghu.navi.app.cluster.ClusterService".equals(name)) {
            synchronized (VCViewWatcher.class) {
                clusterService = obj;
                if (!loggedClusterService) {
                    loggedClusterService = true;
                    logCluster = true;
                }
            }
        }
        if ("de.audi.tghu.navi.app.cluster.CombiBAPListener".equals(name)) {
            synchronized (VCViewWatcher.class) {
                combiListener = obj;
                if (!loggedCombiListener) {
                    loggedCombiListener = true;
                    logListener = true;
                }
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
            synchronized (VCViewWatcher.class) {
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
                    logNavi = true;
                }
            }
        }

        if (lastmodeStorage == null) {
            resolveLastmodeStorageFrom(obj, 0);
        }

        if (logCluster) debugLog("discovery: ClusterService found");
        if (logListener) debugLog("discovery: CombiBAPListener found");
        if (logNavi) debugLog("discovery: CombiModuleNavi found");
    }

    private static void resolveLastmodeStorageFrom(Object obj, int depth) {
        if (obj == null || depth > 2) return;
        Object found = null;
        if (implementsInterface(obj, "de.audi.atip.start.ILastmodeStorage")) {
            found = obj;
        } else if (implementsInterface(obj, "de.audi.atip.start.ILastmodeHandler") ||
            obj.getClass().getName().indexOf("Lastmode") >= 0) {
            try {
                Method m = obj.getClass().getMethod("getLastmodeStorage", new Class[0]);
                m.setAccessible(true);
                found = m.invoke(obj, new Object[0]);
            } catch (Throwable t) {}
        }
        if (found == null) {
            try {
                Method getHandler = obj.getClass().getMethod("getLastmodeHandler", new Class[0]);
                getHandler.setAccessible(true);
                Object handler = getHandler.invoke(obj, new Object[0]);
                if (handler != null) {
                    Method getStorage = handler.getClass().getMethod("getLastmodeStorage", new Class[0]);
                    getStorage.setAccessible(true);
                    found = getStorage.invoke(handler, new Object[0]);
                }
            } catch (Throwable t) {}
        }
        if (found == null) {
            try {
                Method getFw = obj.getClass().getMethod("getFramework", new Class[0]);
                getFw.setAccessible(true);
                Object fw = getFw.invoke(obj, new Object[0]);
                if (fw != null && fw != obj) {
                    resolveLastmodeStorageFrom(fw, depth + 1);
                    return;
                }
            } catch (Throwable t) {}
        }
        if (found != null) {
            boolean log = false;
            synchronized (VCViewWatcher.class) {
                if (lastmodeStorage == null) {
                    lastmodeStorage = found;
                    getSkinMethod = null;
                }
                if (!loggedLastmodeStorage) {
                    loggedLastmodeStorage = true;
                    log = true;
                }
            }
            if (log) {
                StringBuffer message = new StringBuffer("discovery: ILastmodeStorage found via ");
                message.append(found.getClass().getName());
                debugLog(message.toString());
            }
        }
    }

    private static boolean implementsInterface(Object obj, String ifaceName) {
        if (obj == null || ifaceName == null) return false;
        Class cls = obj.getClass();
        while (cls != null) {
            Class[] ifaces = cls.getInterfaces();
            for (int i = 0; i < ifaces.length; i++) {
                if (interfaceMatches(ifaces[i], ifaceName)) return true;
            }
            cls = cls.getSuperclass();
        }
        return false;
    }

    private static boolean interfaceMatches(Class iface, String targetName) {
        if (iface == null) return false;
        if (targetName.equals(iface.getName())) return true;
        Class[] parents = iface.getInterfaces();
        for (int i = 0; i < parents.length; i++) {
            if (interfaceMatches(parents[i], targetName)) return true;
        }
        return false;
    }

    private static void resolveBundleContext() {
        Object currentContext;
        Class currentAppClass;
        synchronized (VCViewWatcher.class) {
            currentContext = bundleContext;
            currentAppClass = appClass;
        }
        if (currentContext != null || currentAppClass == null) return;
        try {
            Class framework = Class.forName("org.osgi.framework.FrameworkUtil");
            Method getBundle = framework.getMethod("getBundle", new Class[]{Class.class});
            Object bundle = getBundle.invoke(null, new Object[]{currentAppClass});
            if (bundle != null) {
                Method getContext = bundle.getClass().getMethod("getBundleContext", new Class[0]);
                Object resolvedContext = getContext.invoke(bundle, new Object[0]);
                if (resolvedContext != null) {
                    synchronized (VCViewWatcher.class) {
                        if (bundleContext == null) bundleContext = resolvedContext;
                    }
                    debugLog("discovery: BundleContext found through FrameworkUtil");
                }
            }
        } catch (Throwable t) {}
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
                        enqueue(next, val);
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

    /* The view as a state (the hook removes /tmp/gal_view once read): the
     * CarPlay map's view areas follow it (CLUSTERMAP_CARPLAY_VIEW_AREAS). */
    private static void writeViewState(String view) {
        try {
            File tmp = new File("/tmp/clustermap_view.tmp");
            FileOutputStream fos = new FileOutputStream(tmp);
            StringBuffer line = new StringBuffer(view);
            line.append('\n');
            fos.write(line.toString().getBytes("US-ASCII"));
            fos.close();
            File dst = new File("/tmp/clustermap_view");
            dst.delete();
            if (!tmp.renameTo(dst)) tmp.delete();
        } catch (Throwable t) {}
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
            writeViewState(view);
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
