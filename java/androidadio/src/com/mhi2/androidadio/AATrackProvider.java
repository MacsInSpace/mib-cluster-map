package com.mhi2.androidadio;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.FilenameFilter;
import java.io.RandomAccessFile;
import java.io.PrintWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Vector;
import java.util.zip.CRC32;
import org.dsi.ifc.androidauto2.TrackData;
import org.dsi.ifc.global.ResourceLocator;

public class AATrackProvider {
    private static AATrackProvider instance;
    private Object log;
    private Object terminalModeService;
    private Object combiModule;
    private Object pictureManager;
    private Object mediaConnector;
    private java.util.Timer pendingStationTimer;
    private String lastTitle;
    private String lastArtist;
    private String lastAlbum;
    private String lastCoverUrl;
    private long lastDurationMs;
    private boolean sentWithoutCover;
    private int lastSentArtworkCrc;
    private long lastZeroSentMs;
    // Non-zero 16-bit listRef (1..65534) used in responseCoverArt() so the
    // Virtual Cockpit matches cover art to its requestPicture() entry.
    private long lastListRef;
    // Which cover art file is currently active: "/var/app/icab/tmp/37/aa_cover_<picId>.png".
    // Set by normalizeCoverArtUrl().
    private String currentCoverPath;
    // Non-zero CRC32-derived pictureId (31-bit, >0). 0 means "no picture" to
    // Audi's PictureManager, so we always force >= 1.
    private int currentPicId;
    // Live ActiveSource_Status.sourceType from BAP Function 16.
    private int currentSourceType;
    // Instance fields read by IPictureProvider proxy so it always serves the
    // latest track's cover art (registered once, not per-track).
    private Object pictureProviderProxy;
    private Object registeredOnPictureManager;

    private synchronized void cancelPendingTimer() {
        if (pendingStationTimer != null) {
            try { pendingStationTimer.cancel(); } catch (Throwable t) {}
            pendingStationTimer = null;
        }
    }

    public static AATrackProvider getInstance() {
        return instance;
    }

    public AATrackProvider() {
        instance = this;
        log = getLogChannel();
        lastTitle = "";
        lastArtist = "";
        lastAlbum = "";
        lastCoverUrl = "";
        lastDurationMs = 0;
        sentWithoutCover = false;
        lastSentArtworkCrc = 0;
        lastZeroSentMs = 0L;
        lastListRef = 0;
        currentCoverPath = "";
        currentPicId = 0;
        currentSourceType = 21;
        pictureProviderProxy = null;
        registeredOnPictureManager = null;
        debugLog("AATrackProvider.<init> entered (lazy service lookup)");
    }

    private Object getLogChannel() {
        try {
            Object bc = getBundleContext();
            if (bc != null) {
                Method getSR = bc.getClass().getMethod("getServiceReference", new Class[]{String.class});
                Object ref = getSR.invoke(bc, new Object[]{"de.audi.atip.base.IFrameworkAccess"});
                if (ref != null) {
                Method getService = findMethod1(bc, "getService");
                Object fa = getService.invoke(bc, new Object[]{ref});
                if (fa != null) {
                    Method getLC = fa.getClass().getMethod("getLogChannel", new Class[]{String.class});
                    Object lc = getLC.invoke(fa, new Object[]{"AATrackProvider"});
                    Method unget = findMethod1(bc, "ungetService");
                    unget.invoke(bc, new Object[]{ref});
                    return lc;
                }
                Method unget = findMethod1(bc, "ungetService");
                unget.invoke(bc, new Object[]{ref});
                }
            }
        } catch (Throwable t) {
            StringBuffer sb = new StringBuffer("getLogChannel: OSGi IFrameworkAccess lookup threw ");
            sb.append(t);
            debugLog(sb.toString());
        }
        try {
            Class<?> cls = forName("de.audi.atip.base.IFrameworkAccess");
            if (cls == null) {
                debugLog("getLogChannel: static instance lookup threw ClassNotFoundException");
            }
            Class<?> c = cls;
            java.lang.reflect.Field f = null;
            while (c != null) {
                try {
                    f = c.getDeclaredField("instance");
                    break;
                } catch (NoSuchFieldException e) {
                    c = c.getSuperclass();
                }
            }
            if (f != null) {
                f.setAccessible(true);
                Object fa = f.get(null);
                if (fa != null) {
                    Method getLC = fa.getClass().getMethod("getLogChannel", new Class[]{String.class});
                    return getLC.invoke(fa, new Object[]{"AATrackProvider"});
                }
            }
        } catch (Throwable t) {
            StringBuffer sb = new StringBuffer("getLogChannel: static instance lookup threw ");
            sb.append(t);
            debugLog(sb.toString());
        }
        return null;
    }

    private Object getBundleContext() {
        try {
            Object bc = AAJavaBridge.getBundleContext();
            if (bc != null) {
                debugLog("AATrackProvider.getBundleContext: from AAJavaBridge");
                return bc;
            }
        } catch (Throwable t) {}
        try {
            ClassLoader tccl = Thread.currentThread().getContextClassLoader();
            Class<?> fuCls;
            if (tccl != null) {
                try {
                    fuCls = Class.forName("org.osgi.framework.FrameworkUtil", true, tccl);
                } catch (ClassNotFoundException e) {
                    fuCls = forName("org.osgi.framework.FrameworkUtil");
                }
            } else {
                fuCls = forName("org.osgi.framework.FrameworkUtil");
            }
            if (fuCls == null) {
                debugLog("AATrackProvider.getBundleContext: FrameworkUtil not found");
                return null;
            }
            Method getBundle = fuCls.getMethod("getBundle", new Class[]{Class.class});
            Class<?> appCls = AAJavaBridge.getAppClass();
            Class<?> osgiCls = appCls != null ? appCls : AATrackProvider.class;
            Object bundle = null;
            // Bootstrap-loaded classes (-Xbootclasspath/p:) have no OSGi Bundle, so
            // FrameworkUtil.getBundle(...) returns null for them. Try the app class
            // first, then named Audi service classes that are bundle-loaded, until
            // one yields a non-null Bundle -> BundleContext.
            Class<?>[] candidates = new Class<?>[]{
                osgiCls,
                forName("de.audi.app.combi.bap.app.audio.CombiModuleAudio"),
                forName("de.audi.app.combi.bap.app.audio.AppConnectorTerminalMode"),
                forName("de.audi.app.combi.bap.app.kombipictures.IPictureManager")
            };
            for (int k = 0; k < candidates.length && bundle == null; k++) {
                if (candidates[k] == null) continue;
                Object b = getBundle.invoke(null, new Object[]{candidates[k]});
                if (b != null) bundle = b;
            }
            if (bundle != null) {
                Method getBC = bundle.getClass().getMethod("getBundleContext", new Class[0]);
                Object bc2 = getBC.invoke(bundle, new Object[0]);
                StringBuffer sb = new StringBuffer("AATrackProvider.getBundleContext: from FrameworkUtil, bc=");
                sb.append(bc2 != null ? "non-null" : "null");
                debugLog(sb.toString());
                return bc2;
            }
        } catch (Throwable t) {}
        debugLog("AATrackProvider.getBundleContext: returning null");
        return null;
    }

    private static Class<?> forName(String name) {
        ClassLoader tccl = Thread.currentThread().getContextClassLoader();
        if (tccl != null) {
            try {
                return Class.forName(name, true, tccl);
            } catch (ClassNotFoundException e) {
                // fall through to appClassLoader
            }
        }
        ClassLoader cl = AAJavaBridge.getAppClassLoader();
        if (cl != null) {
            try {
                return Class.forName(name, true, cl);
            } catch (ClassNotFoundException e) {
                // fall through to bundleClassLoader
            }
        }
        ClassLoader bcl = AAJavaBridge.getBundleClassLoader();
        if (bcl != null) {
            try {
                return Class.forName(name, true, bcl);
            } catch (ClassNotFoundException e) {
                // fall through to 1-arg
            }
        }
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    private static Object findStaticInstance(Class<?> cls) throws Exception {
        Class<?> c = cls;
        while (c != null) {
            try {
                java.lang.reflect.Field f = c.getDeclaredField("instance");
                f.setAccessible(true);
                return f.get(null);
            } catch (NoSuchFieldException e) {
                c = c.getSuperclass();
            }
        }
        return null;
    }

    // Finds a single-argument method by name on target's runtime class.
    // Used for BundleContext.getService(ServiceReference) / ungetService(ServiceReference)
    // where the declared param type is ServiceReference but the runtime class is
    // de.dreisoft.lsd.ServiceInfo (which implements ServiceReference).
    private static Method findMethod1(Object target, String name) {
        if (target == null) return null;
        Method[] methods = target.getClass().getMethods();
        for (int i = 0; i < methods.length; i++) {
            if (name.equals(methods[i].getName()) && methods[i].getParameterTypes().length == 1) {
                return methods[i];
            }
        }
        return null;
    }

    // Returns true if obj matches a target service type and was stored.
    private boolean tryStoreService(Object obj) {
        if (obj == null) return false;
        Class<?> cls = obj.getClass();
        String clsName = cls.getName();
        // Capture bundleClassLoader from any live service
        if (AAJavaBridge.getAppClassLoader() == null && cls.getClassLoader() != null) {
            AAJavaBridge.setBundleClassLoader(cls.getClassLoader());
        }
        java.lang.reflect.Method[] methods = cls.getMethods();
        boolean hasTMS = false; boolean hasGPM = false;
        for (int m = 0; m < methods.length; m++) {
            String mn = methods[m].getName();
            if ("getTerminalModeService".equals(mn)) hasTMS = true;
            if ("getPictureManager".equals(mn)) hasGPM = true;
        }
        boolean matched = false;
        if ("de.audi.app.combi.bap.app.audio.CombiModuleAudio".equals(clsName)) {
            matched = true;
            if (AAJavaBridge.getCombiModule() == null) {
                AAJavaBridge.setCombiModule(obj);
            }
            combiModule = obj;
            StringBuffer _d1 = new StringBuffer("discoverServicesFromBundleContext: CombiModuleAudio=");
            _d1.append(clsName);
            debugLog(_d1.toString());
            try {
                Object tms = cls.getMethod("getTerminalModeService", new Class[0]).invoke(obj, new Object[0]);
                if (tms != null) {
                    terminalModeService = tms;
                    AAJavaBridge.setTerminalModeConnector(tms);
                    StringBuffer _d2 = new StringBuffer("discoverServicesFromBundleContext: terminalModeService=");
                    _d2.append(tms.getClass().getName());
                    debugLog(_d2.toString());
                }
            } catch (Throwable t) {}
            try {
                Object pm = cls.getMethod("getPictureManager", new Class[0]).invoke(obj, new Object[0]);
                if (pm != null) {
                    pictureManager = pm;
                    AAJavaBridge.setPictureManager(pm);
                    StringBuffer _d3 = new StringBuffer("discoverServicesFromBundleContext: pictureManager=");
                    _d3.append(pm.getClass().getName());
                    debugLog(_d3.toString());
                }
            } catch (Throwable t) {}
        }
        if ("de.audi.app.combi.bap.app.audio.AppConnectorTerminalMode".equals(clsName)) {
            matched = true;
            terminalModeService = obj;
            AAJavaBridge.setTerminalModeConnector(obj);
            StringBuffer _d4 = new StringBuffer("discoverServicesFromBundleContext: AppConnectorTerminalMode=");
            _d4.append(clsName);
            debugLog(_d4.toString());
        }
        if ("de.audi.app.combi.bap.app.kombipictures.evo.PictureManagerEvo".equals(clsName)) {
            matched = true;
            pictureManager = obj;
            AAJavaBridge.setPictureManager(obj);
            StringBuffer _d5 = new StringBuffer("discoverServicesFromBundleContext: PictureManagerEvo=");
            _d5.append(clsName);
            debugLog(_d5.toString());
        }
        return matched;
    }

    private void discoverServicesFromBundleContext() {
        // Early return: once both services are discovered, onPlayPosition ticks do zero OSGi scanning
        if (terminalModeService != null && pictureManager != null) return;
        Object bc = getBundleContext();
        if (bc == null) return;
        try {
            Method getSR = bc.getClass().getMethod(
                "getServiceReferences", new Class[]{String.class, String.class});
            Object[] refs = (Object[]) getSR.invoke(bc, new Object[]{null, null});
            if (refs == null) return;
            StringBuffer _d0 = new StringBuffer("discoverServicesFromBundleContext: refs.length=");
            _d0.append(refs.length);
            debugLog(_d0.toString());
            Method getService = findMethod1(bc, "getService");
            Method ungetService = findMethod1(bc, "ungetService");
            Vector visited = new Vector();
            for (int i = 0; i < refs.length; i++) {
                Object ref = refs[i];
                if (ref == null) continue;
                Object svc;
                try {
                    svc = getService.invoke(bc, new Object[]{ref});
                } catch (Throwable t) {
                    continue;
                }
                if (svc == null) continue;
                boolean matched = tryStoreService(svc);
                // Shallow field scan (depth 2, cycle-guarded) for services reachable from svc
                if (!matched) {
                    Vector toScan = new Vector();
                    toScan.addElement(svc);
                    for (int depth = 0; depth < 2 && !toScan.isEmpty(); depth++) {
                        Vector next = new Vector();
                        for (int j = 0; j < toScan.size(); j++) {
                            Object o = toScan.elementAt(j);
                            if (o == null) continue;
                            boolean seen = false;
                            for (int k = 0; k < visited.size(); k++) {
                                if (visited.elementAt(k) == o) { seen = true; break; }
                            }
                            if (seen) continue;
                            visited.addElement(o);
                            if (tryStoreService(o)) { matched = true; continue; }
                            try {
                                java.lang.reflect.Field[] fields = o.getClass().getDeclaredFields();
                                for (int f = 0; f < fields.length; f++) {
                                    try {
                                        fields[f].setAccessible(true);
                                        Object val = fields[f].get(o);
                                        if (val != null) next.addElement(val);
                                    } catch (Throwable t) {}
                                }
                            } catch (Throwable t) {}
                        }
                        toScan = next;
                    }
                }
                if (!matched) {
                    try { ungetService.invoke(bc, new Object[]{ref}); } catch (Throwable t) {}
                }
            }
        } catch (Throwable t) {
            StringBuffer sb = new StringBuffer("discoverServicesFromBundleContext threw ");
            sb.append(t);
            debugLog(sb.toString());
        }
    }

    private Object findTerminalModeService() {
        // First: discover all OSGi services via BundleContext.getAllServiceReferences(null,null)
        discoverServicesFromBundleContext();
        // First: direct AAJavaBridge references (discovered by AndroidAuto2ListenerDistributor BFS walker)
        Object tms = AAJavaBridge.getTerminalModeConnector();
        if (tms != null) {
            debugLog("findTerminalModeService: found terminalModeConnector via AAJavaBridge");
            return tms;
        }
        // Second: CombiModule captured by discovery walker (CombiModuleAudio / AppConnectorTerminalMode)
        Object cm = AAJavaBridge.getCombiModule();
        if (cm != null) {
            try {
                Object service = cm.getClass().getMethod(
                    "getTerminalModeService", new Class[0]).invoke(cm, new Object[0]);
                if (service != null) {
                    debugLog("findTerminalModeService: found AppConnectorTerminalMode via CombiModule.getTerminalModeService()");
                    return service;
                }
            } catch (Throwable t) {
                StringBuffer sb = new StringBuffer("findTerminalModeService: getTerminalModeService threw ");
                sb.append(t);
                debugLog(sb.toString());
            }
        }
        // Third: OSGi service lookup via BundleContext (CombiModuleAudio, then AppConnectorTerminalMode)
        try {
            Object bc = getBundleContext();
            if (bc != null) {
                Method getSR = bc.getClass().getMethod("getServiceReference", new Class[]{String.class});
                // 1) CombiModuleAudio -> setCombiModule + getTerminalModeService()
                Object ref = getSR.invoke(bc, new Object[]{"de.audi.app.combi.bap.app.audio.CombiModuleAudio"});
                if (ref != null) {
                    Method getService = findMethod1(bc, "getService");
                    Object cm2 = getService.invoke(bc, new Object[]{ref});
                    if (cm2 != null) {
                        AAJavaBridge.setCombiModule(cm2);
                        try {
                            Object service = cm2.getClass().getMethod(
                                "getTerminalModeService", new Class[0]).invoke(cm2, new Object[0]);
                            if (service != null) {
                                debugLog("findTerminalModeService: found CombiModuleAudio via OSGi getTerminalModeService()");
                                return service;
                            }
                        } catch (Throwable t) {
                            StringBuffer sb = new StringBuffer("findTerminalModeService: OSGi CombiModuleAudio.getTerminalModeService threw ");
                            sb.append(t);
                            debugLog(sb.toString());
                        }
                        Method unget = findMethod1(bc, "ungetService");
                        unget.invoke(bc, new Object[]{ref});
                    }
                }
                // 2) AppConnectorTerminalMode -> return directly
                Object ref2 = getSR.invoke(bc, new Object[]{"de.audi.app.combi.bap.app.audio.AppConnectorTerminalMode"});
                if (ref2 != null) {
                    Method getService = findMethod1(bc, "getService");
                    Object svc = getService.invoke(bc, new Object[]{ref2});
                    if (svc != null) {
                        debugLog("findTerminalModeService: found AppConnectorTerminalMode via OSGi");
                        return svc;
                    }
                    Method unget = findMethod1(bc, "ungetService");
                    unget.invoke(bc, new Object[]{ref2});
                }
            }
        } catch (Throwable t) {
            StringBuffer sb = new StringBuffer("findTerminalModeService: OSGi lookup threw ");
            sb.append(t);
            debugLog(sb.toString());
        }
        // Fourth: static instance field on CombiModuleAudio / AppConnectorTerminalMode
        try {
            Class<?> cmCls = forName("de.audi.app.combi.bap.app.audio.CombiModuleAudio");
            if (cmCls != null) {
                Object cmStatic = findStaticInstance(cmCls);
                if (cmStatic != null) {
                    try {
                        Object service = cmStatic.getClass().getMethod(
                            "getTerminalModeService", new Class[0]).invoke(cmStatic, new Object[0]);
                        if (service != null) {
                            debugLog("findTerminalModeService: found CombiModuleAudio via static instance.getTerminalModeService()");
                            return service;
                        }
                    } catch (Throwable t) {
                        StringBuffer sb = new StringBuffer("findTerminalModeService: static CombiModuleAudio.getTerminalModeService threw ");
                        sb.append(t);
                        debugLog(sb.toString());
                    }
                }
            }
            Class<?> atcCls = forName("de.audi.app.combi.bap.app.audio.AppConnectorTerminalMode");
            if (atcCls != null) {
                Object atcStatic = findStaticInstance(atcCls);
                if (atcStatic != null) {
                    debugLog("findTerminalModeService: found AppConnectorTerminalMode via static instance");
                    return atcStatic;
                }
            }
        } catch (Throwable t) {
            StringBuffer sb = new StringBuffer("findTerminalModeService: static instance lookup threw ");
            sb.append(t);
            debugLog(sb.toString());
        }
        debugLog("findTerminalModeService: returning null");
        return null;
    }

    private Object findPictureManager() {
        // First: discover all OSGi services via BundleContext.getAllServiceReferences(null,null)
        discoverServicesFromBundleContext();
        Object pm = AAJavaBridge.getPictureManager();
        if (pm != null) {
            debugLog("findPictureManager: found pictureManager via AAJavaBridge");
            return pm;
        }
        Object cm = AAJavaBridge.getCombiModule();
        if (cm != null) {
            try {
                pictureManager = cm.getClass().getMethod(
                    "getPictureManager", new Class[0]).invoke(cm, new Object[0]);
                if (pictureManager != null) {
                    debugLog("findPictureManager: found via CombiModule.getPictureManager()");
                    return pictureManager;
                }
            } catch (Throwable t) {
                StringBuffer sb = new StringBuffer("findPictureManager: CombiModule.getPictureManager threw ");
                sb.append(t);
                debugLog(sb.toString());
            }
        }
        if (mediaConnector != null) {
            try {
                Method m = mediaConnector.getClass().getMethod("getPictureManager", new Class[0]);
                pm = m.invoke(mediaConnector, new Object[0]);
                if (pm != null) {
                    debugLog("findPictureManager: found via mediaConnector.getPictureManager()");
                    return pm;
                }
            } catch (Throwable t) {
                StringBuffer sb = new StringBuffer("findPictureManager: mediaConnector.getPictureManager threw ");
                sb.append(t);
                debugLog(sb.toString());
            }
        }
        try {
            Object bc = getBundleContext();
            if (bc != null) {
                Method getSR = bc.getClass().getMethod("getServiceReference", new Class[]{String.class});
                Object ref = getSR.invoke(bc, new Object[]{"de.audi.app.combi.bap.app.kombipictures.IPictureManager"});
                if (ref != null) {
                    Method getService = findMethod1(bc, "getService");
                    pm = getService.invoke(bc, new Object[]{ref});
                    if (pm != null) {
                        Method unget = findMethod1(bc, "ungetService");
                        unget.invoke(bc, new Object[]{ref});
                        debugLog("findPictureManager: found via OSGi IPictureManager");
                        return pm;
                    }
                    Method unget = findMethod1(bc, "ungetService");
                    unget.invoke(bc, new Object[]{ref});
                }
            }
        } catch (Throwable t) {
            StringBuffer sb = new StringBuffer("findPictureManager: OSGi lookup threw ");
            sb.append(t);
            debugLog(sb.toString());
        }
        // Fifth: static instance field on PictureManagerEvo
        try {
            Class<?> pmCls = forName("de.audi.app.combi.bap.app.kombipictures.evo.PictureManagerEvo");
            if (pmCls != null) {
                Object pmStatic = findStaticInstance(pmCls);
                if (pmStatic != null) {
                    debugLog("findPictureManager: found PictureManagerEvo via static instance");
                    return pmStatic;
                }
            }
        } catch (Throwable t) {
            StringBuffer sb = new StringBuffer("findPictureManager: static instance lookup threw ");
            sb.append(t);
            debugLog(sb.toString());
        }
        debugLog("findPictureManager: returning null");
        return null;
    }

    private void logCall(int level, String msg) {
        if (log != null) {
            try {
                Method m = log.getClass().getMethod("log", new Class[]{int.class, String.class});
                m.invoke(log, new Object[]{new Integer(level), msg});
            } catch (Throwable t) {}
        }
    }

    public void startDSI() {
        debugLog("AATrackProvider.startDSI() entered");
    }

    private void deleteOldCoverFiles(final int keepPicId) {
        // Remove stale aa_cover_*.png files so a track change never leaves
        // old artwork sitting under /var/app/icab/tmp/37/.
        File dir = new File("/var/app/icab/tmp/37");
        if (!dir.exists()) return;
        File[] old = dir.listFiles(new FilenameFilter() {
            public boolean accept(File d, String name) {
                if (!name.startsWith("aa_cover_") || !name.endsWith(".png")) return false;
                if (keepPicId != 0) {
                    StringBuffer keepName = new StringBuffer("aa_cover_");
                    keepName.append(keepPicId);
                    keepName.append(".png");
                    if (name.equals(keepName.toString())) {
                        return false;
                    }
                }
                return true;
            }
        });
        if (old != null) {
            for (int i = 0; i < old.length; i++) {
                old[i].delete();
            }
        }
    }

    private File findNewCompleteArtworkFile() {
        byte[] trailer = new byte[]{
            (byte)0x49, (byte)0x45, (byte)0x4e, (byte)0x44,
            (byte)0xae, (byte)0x42, (byte)0x60, (byte)0x82
        };
        for (int i = 1; i <= 2; i++) {
            StringBuffer path = new StringBuffer("/tmp/gal_albumArt_");
            path.append(i);
            path.append(".png");
            File f = new File(path.toString());
            if (!f.exists() || f.length() <= trailer.length) continue;
            RandomAccessFile raf = null;
            try {
                long length = f.length();
                raf = new RandomAccessFile(f, "r");
                byte[] actual = new byte[trailer.length];
                raf.seek(length - trailer.length);
                raf.readFully(actual);
                if (f.length() != length) continue;
                boolean complete = true;
                for (int j = 0; j < trailer.length; j++) {
                    if (actual[j] != trailer[j]) {
                        complete = false;
                        break;
                    }
                }
                if (!complete) continue;

                CRC32 crc32 = new CRC32();
                FileInputStream fis = null;
                try {
                    fis = new FileInputStream(f);
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = fis.read(buf)) > 0) crc32.update(buf, 0, n);
                } finally {
                    if (fis != null) fis.close();
                }
                if (f.length() != length) continue;
                int picId = (int)(crc32.getValue() & 0x7FFFFFFFL);
                if (picId == 0) picId = 1;
                boolean isNew;
                synchronized (this) {
                    isNew = picId != lastSentArtworkCrc;
                }
                if (isNew) {
                    StringBuffer sb = new StringBuffer("findNewCompleteArtworkFile: found ");
                    sb.append(f.getAbsolutePath()).append(" picId=").append(picId);
                    debugLog(sb.toString());
                    return f;
                }
            } catch (Throwable t) {
                StringBuffer sb = new StringBuffer("findNewCompleteArtworkFile: read failed for ");
                sb.append(f.getAbsolutePath()).append(": ").append(t);
                debugLog(sb.toString());
            } finally {
                if (raf != null) {
                    try {
                        raf.close();
                    } catch (Throwable t) {
                        StringBuffer sb = new StringBuffer("findNewCompleteArtworkFile: close failed for ");
                        sb.append(f.getAbsolutePath()).append(": ").append(t);
                        debugLog(sb.toString());
                    }
                }
            }
        }
        return null;
    }

    private long newListRef() {
        long next = ((System.currentTimeMillis() & 0x7FFFFFFFL) % 65533L) + 1;
        if (next == lastListRef) {
            next = ((next % 65533L) + 1);
        }
        lastListRef = next;
        return lastListRef;
    }

    private Object createCurrentStationInfo(String title, String artist, String album) throws Exception {
        Class<?> infoCls = forName("de.audi.atip.interapp.combi.bap.audio.data.CombiBAPCurrentStationInfo");
        if (infoCls == null) return null;
        Object info = infoCls.getDeclaredConstructor().newInstance();
        int pType = title.length() > 0 ? 6 : 0;
        Method setPrimary = infoCls.getMethod("setPrimaryInformation", new Class[]{String.class, int.class, int.class});
        setPrimary.invoke(info, new Object[]{title, new Integer(pType), new Integer(0)});
        int sType = artist.length() > 0 ? 73 : 0;
        Method setSecondary = infoCls.getMethod("setSecondaryInformation", new Class[]{String.class, int.class});
        setSecondary.invoke(info, new Object[]{artist, new Integer(sType)});
        int tType = album.length() > 0 ? 74 : 0;
        Method setTertiary = infoCls.getMethod("setTertiaryInformation", new Class[]{String.class, int.class});
        setTertiary.invoke(info, new Object[]{album, new Integer(tType)});
        return info;
    }

    private void startArtworkSampling(final String title, final String artist, final String album) {
        final java.util.Timer stationTimer = new java.util.Timer();
        synchronized (this) {
            pendingStationTimer = stationTimer;
            stationTimer.scheduleAtFixedRate(new java.util.TimerTask() {
                private int ticks;

                public void run() {
                    synchronized (AATrackProvider.this) {
                        if (pendingStationTimer != stationTimer) return;
                        ticks++;
                        try {
                            File artwork = findNewCompleteArtworkFile();
                            if (artwork != null) {
                                String coverPath = normalizeCoverArtUrl(artwork.getAbsolutePath());
                                if (currentPicId != 0 && coverPath.length() > 0) {
                                    cancelPendingTimer();
                                    long listRef = newListRef();
                                    registerPictureProviderProxy();
                                    Object info = createCurrentStationInfo(title, artist, album);
                                    if (info == null) {
                                        debugLog("artwork sampling: CombiBAPCurrentStationInfo not found");
                                        return;
                                    }
                                    int picId = effectivePicId(coverPath);
                                    sendCurrentStation(info, picId, coverPath, listRef);
                                    debugLog("artwork sampling: sent sampled artwork");
                                    return;
                                }
                                debugLog("artwork sampling: complete PNG could not be staged; continuing");
                            }
                            if (ticks >= 15) {
                                cancelPendingTimer();
                                debugLog("artwork sampling: timed out after 300ms");
                            }
                        } catch (Throwable t) {
                            StringBuffer sb = new StringBuffer("artwork sampling failed: ");
                            sb.append(t);
                            debugLog(sb.toString());
                            if (ticks >= 15) cancelPendingTimer();
                        }
                    }
                }
            }, 15L, 20L);
        }
    }

    private String normalizeCoverArtUrl(String url) {
        // Use /tmp/gal_albumArt_1.png / _2.png directly (raw filesystem path,
        // already 256x256 written by gal / DSIAndroidAuto2). Strip "file://"
        // prefix if present.
        String chosen = "";
        if (url != null) {
            chosen = url;
            if (chosen.startsWith("file://")) {
                chosen = chosen.substring(7);
            }
        }
        currentCoverPath = chosen;
        currentPicId = 0;
        try {
            File f = new File(chosen);
            if (f.exists() && f.length() > 0) {
                // Compute CRC32 of file content -> non-zero 31-bit pictureId.
                // Audi's PictureManager treats pictureId <= 0 as "no picture".
                CRC32 crc32 = new CRC32();
                FileInputStream fis = new FileInputStream(f);
                byte[] buf = new byte[8192];
                int n;
                while ((n = fis.read(buf)) > 0) {
                    crc32.update(buf, 0, n);
                }
                fis.close();
                long crcVal = crc32.getValue();
                int picId = (int)(crcVal & 0x7FFFFFFFL);
                if (picId == 0) picId = 1;
                currentPicId = picId;
                deleteOldCoverFiles(picId);
                // Audi MHI2's DSIKombiPictureServer reads cover art from
                // /var/app/icab/tmp/37/aa_cover_<picId>.png (not /tmp/). Copy
                // the PNG there atomically when /var/app/icab/tmp exists,
                // otherwise fall back to the /tmp path.
                String destPath = chosen;
                File icabTmp = new File("/var/app/icab/tmp");
                if (icabTmp.exists()) {
                    File destDir = new File(icabTmp, "37");
                    destDir.mkdirs();
                    StringBuffer sbn = new StringBuffer("aa_cover_");
                    sbn.append(picId);
                    sbn.append(".png");
                    String destName = sbn.toString();
                    File destTmp = new File(destDir, "aa_cover.tmp");
                    File dest = new File(destDir, destName);
                    FileOutputStream fos = new FileOutputStream(destTmp);
                    FileInputStream src = new FileInputStream(f);
                    byte[] cbuf = new byte[8192];
                    int cn;
                    while ((cn = src.read(cbuf)) > 0) {
                        fos.write(cbuf, 0, cn);
                    }
                    src.close();
                    fos.close();
                    if (destTmp.renameTo(dest)) {
                        destPath = dest.getAbsolutePath();
                        StringBuffer sbd = new StringBuffer("normalizeCoverArtUrl: copied to ");
                        sbd.append(destPath);
                        sbd.append(" exists=");
                        sbd.append(dest.exists());
                        sbd.append(" size=");
                        sbd.append(dest.length());
                        debugLog(sbd.toString());
                    } else {
                        StringBuffer sbd = new StringBuffer("normalizeCoverArtUrl: renameTo failed, falling back to ");
                        sbd.append(chosen);
                        debugLog(sbd.toString());
                    }
                }
                currentCoverPath = destPath;
                StringBuffer sb = new StringBuffer("normalizeCoverArtUrl: chosen=");
                sb.append(chosen);
                sb.append(" size=");
                sb.append(f.length());
                sb.append(" picId=");
                sb.append(picId);
                sb.append(" coverPath=");
                sb.append(destPath);
                debugLog(sb.toString());
            } else {
                StringBuffer sbnf = new StringBuffer("normalizeCoverArtUrl: file does not exist or empty: ");
                sbnf.append(chosen);
                debugLog(sbnf.toString());
            }
        } catch (Throwable t) {
            StringBuffer sb = new StringBuffer("normalizeCoverArtUrl: threw ");
            sb.append(t);
            debugLog(sb.toString());
        }
        return currentCoverPath;
    }

    private int readSourceType() {
        int sourceType = 21;
        try {
            Object cm = AAJavaBridge.getCombiModule();
            if (cm == null) {
                combiModule = null;
                return sourceType;
            }
            combiModule = cm;
            Object func16 = cm.getClass().getMethod(
                "getBAPFunctionPropertyFSG", new Class[]{int.class}).invoke(cm, new Object[]{new Integer(16)});
            if (func16 != null) {
                Object status = func16.getClass().getMethod("getLastStatus", new Class[0]).invoke(func16, new Object[0]);
                if (status != null) {
                    java.lang.reflect.Field stField = status.getClass().getField("sourceType");
                    sourceType = stField.getInt(status);
                    StringBuffer sbst = new StringBuffer("readSourceType: activeSource.sourceType=");
                    sbst.append(sourceType);
                    debugLog(sbst.toString());
                }
            }
        } catch (Throwable t) {
            StringBuffer sbx = new StringBuffer("readSourceType: threw ");
            sbx.append(t);
            debugLog(sbx.toString());
        }
        currentSourceType = sourceType;
        return sourceType;
    }

    private void sendCurrentStation(Object info, int effectivePicId, String coverPath, long listRef) throws Exception {
        Class<?> infoCls = info.getClass();
        Method setListRef = infoCls.getMethod("setListRef", new Class[]{int.class});
        // Virtual Cockpit rejects non-zero listRef! Must be 0.
        setListRef.invoke(info, new Object[]{new Integer(0)});
        Method setListAbsPos = infoCls.getMethod("setListAbsolutePosition", new Class[]{int.class});
        setListAbsPos.invoke(info, new Object[]{new Integer(0)});
        // Set cover art when we have a non-zero pictureId
        if (coverPath != null && coverPath.length() > 0 && effectivePicId != 0) {
            Method setPicture = infoCls.getMethod("setPicture", new Class[]{int.class, String.class});
            setPicture.invoke(info, new Object[]{new Integer(effectivePicId), coverPath});
            // Non-zero 16-bit listRef triggers VC requestPicture(bapEntryID=listRef, instanceId=0)
            setListRef.invoke(info, new Object[]{new Integer((int) listRef)});
            StringBuffer sb = new StringBuffer("sendCurrentStation: setPicture picId=");
            sb.append(effectivePicId);
            sb.append(" path=");
            sb.append(coverPath);
            sb.append(" listRef=");
            sb.append(listRef);
            debugLog(sb.toString());
        }
        // Proactively push cover art to IPictureManager so the VC's MOST picture
        // request resolves immediately. responseCoverArt(long, int, ResourceLocator, boolean).
        if (coverPath != null && coverPath.length() > 0 && effectivePicId != 0 && pictureManager != null) {
            try {
                Method rc = null;
                java.lang.reflect.Method[] allMethods = pictureManager.getClass().getMethods();
                for (int i = 0; i < allMethods.length; i++) {
                    java.lang.reflect.Method m = allMethods[i];
                    if ("responseCoverArt".equals(m.getName())
                        && m.getParameterTypes().length == 4) {
                        rc = m;
                        break;
                    }
                }
                if (rc != null) {
                    rc.setAccessible(true);
                    Class<?> locatorCls = forName("org.dsi.ifc.global.ResourceLocator");
                    Object locator = locatorCls.getDeclaredConstructor(
                        new Class[]{int.class, String.class}).newInstance(new Object[]{new Integer(effectivePicId), coverPath});
                    // Respond under sourceType (e.g. 39) so PictureManagerEvo caches by source type.
                    // stationArt = false, matching AppConnectorMedia.CoverArtProvider.requestPicture.
                    rc.invoke(pictureManager, new Object[]{new Long(listRef), new Integer(currentSourceType), locator, new Boolean(false)});
                    StringBuffer sbp = new StringBuffer("sendCurrentStation: proactive IPictureManager.responseCoverArt(listRef=");
                    sbp.append(listRef);
                    sbp.append(", sourceType=");
                    sbp.append(currentSourceType);
                    sbp.append(")");
                    debugLog(sbp.toString());
                    // Also respond under instanceId=0 so whichever key PictureManagerEvo
                    // expects matches.
                    rc.invoke(pictureManager, new Object[]{new Long(listRef), new Integer(0), locator, new Boolean(false)});
                    StringBuffer sbp2 = new StringBuffer("sendCurrentStation: proactive IPictureManager.responseCoverArt(listRef=");
                    sbp2.append(listRef);
                    sbp2.append(", instanceId=0)");
                    debugLog(sbp2.toString());
                    // Also push 65535L (PictureManagerEvo's sentinel for "no specific entry")
                    // under both sourceType and instanceId=0, so a pending requestPicture(65535)
                    // is matched even when listRef differs.
                    rc.invoke(pictureManager, new Object[]{new Long(65535L), new Integer(currentSourceType), locator, new Boolean(false)});
                    StringBuffer sbp3 = new StringBuffer("sendCurrentStation: proactive IPictureManager.responseCoverArt(65535L, sourceType=");
                    sbp3.append(currentSourceType);
                    sbp3.append(")");
                    debugLog(sbp3.toString());
                    rc.invoke(pictureManager, new Object[]{new Long(65535L), new Integer(0), locator, new Boolean(false)});
                    StringBuffer sbp4 = new StringBuffer("sendCurrentStation: proactive IPictureManager.responseCoverArt(65535L, instanceId=0)");
                    debugLog(sbp4.toString());
                } else {
                    debugLog("sendCurrentStation: responseCoverArt not found on PictureManager");
                }
            } catch (Throwable t) {
                StringBuffer sbx = new StringBuffer("sendCurrentStation: proactive responseCoverArt threw ");
                sbx.append(t);
                debugLog(sbx.toString());
            }
        }
        // Invoke terminalModeService.updateCurrentStation(info)
        Object tms = terminalModeService;
        if (tms == null) {
            tms = findTerminalModeService();
            terminalModeService = tms;
        }
        if (tms != null) {
            Class<?> tmsCls = tms.getClass();
            Method ucs = null;
            Class<?> scan = tmsCls;
            while (scan != null && ucs == null) {
                try {
                    ucs = scan.getDeclaredMethod("updateCurrentStation", new Class[]{infoCls});
                } catch (NoSuchMethodException e) {
                    scan = scan.getSuperclass();
                }
            }
            if (ucs != null) {
                ucs.setAccessible(true);
                ucs.invoke(tms, new Object[]{info});
                synchronized (this) {
                    if (effectivePicId != 0) {
                        lastSentArtworkCrc = currentPicId;
                    } else {
                        lastZeroSentMs = System.currentTimeMillis();
                    }
                }
                StringBuffer sb = new StringBuffer("sendCurrentStation: terminalModeService.updateCurrentStation(info) called");
                debugLog(sb.toString());
            } else {
                debugLog("sendCurrentStation: updateCurrentStation method not found");
            }
            // Invoke terminalModeService.updateActiveInfoState(0)
            Method uais = null;
            Class<?> scan2 = tmsCls;
            while (scan2 != null && uais == null) {
                try {
                    uais = scan2.getDeclaredMethod("updateActiveInfoState", new Class[]{int.class});
                } catch (NoSuchMethodException e) {
                    scan2 = scan2.getSuperclass();
                }
            }
            if (uais != null) {
                uais.setAccessible(true);
                uais.invoke(tms, new Object[]{new Integer(0)});
                StringBuffer sb2 = new StringBuffer("sendCurrentStation: terminalModeService.updateActiveInfoState(0) called");
                debugLog(sb2.toString());
            } else {
                debugLog("sendCurrentStation: updateActiveInfoState method not found");
            }
        } else {
            debugLog("sendCurrentStation: no terminalModeService");
        }
    }

    private void registerPictureProviderProxy() {
        if (pictureManager == null) return;
        try {
            Class<?> ipcCls = forName("de.audi.app.combi.bap.app.kombipictures.IPictureProvider");
            ClassLoader cl = ipcCls.getClassLoader();
            final Object pmRef = pictureManager;
            if (pictureProviderProxy == null || registeredOnPictureManager != pictureManager) {
                pictureProviderProxy = Proxy.newProxyInstance(cl, new Class[]{ipcCls}, new InvocationHandler() {
                    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                        String mn = method.getName();
                        if ("requestPicture".equals(mn)) {
                            long bapEntryID2 = 0;
                            int instanceId2 = 255;
                            if (args != null && args.length >= 1 && args[0] instanceof Long) {
                                bapEntryID2 = ((Long) args[0]).longValue();
                            }
                            if (args != null && args.length >= 2 && args[1] instanceof Integer) {
                                instanceId2 = ((Integer) args[1]).intValue();
                            }
                            // Read latest instance fields dynamically (not stale finals)
                            Object pm2 = pmRef;
                            int st2 = currentSourceType;
                            String cv2 = currentCoverPath;
                            int pid2 = currentPicId;
                            StringBuffer sbp = new StringBuffer("IPictureProvider.proxy.requestPicture bapEntryID=");
                            sbp.append(bapEntryID2);
                            sbp.append(" instanceId=");
                            sbp.append(instanceId2);
                            sbp.append(" sourceType=");
                            sbp.append(st2);
                            sbp.append(" picId=");
                            sbp.append(pid2);
                            debugLog(sbp.toString());
                            if (pm2 != null) {
                                try {
                                    Class<?> locatorCls3 = forName("org.dsi.ifc.global.ResourceLocator");
                                    Object locator3 = locatorCls3.getDeclaredConstructor(
                                        new Class[]{int.class, String.class}).newInstance(new Object[]{new Integer(pid2), cv2});
                                    Method rc2 = null;
                                    java.lang.reflect.Method[] pmMethods = pm2.getClass().getMethods();
                                    for (int i = 0; i < pmMethods.length; i++) {
                                        java.lang.reflect.Method m = pmMethods[i];
                                        if ("responseCoverArt".equals(m.getName())
                                            && m.getParameterTypes().length == 4) {
                                            rc2 = m;
                                            break;
                                        }
                                    }
                                    if (rc2 != null) {
                                        rc2.setAccessible(true);
                                        // Pass bapEntryID2 verbatim (e.g. 65535) — matching
                                        // AppConnectorMedia.CoverArtProvider.requestPicture,
                                        // so PictureManagerEvo matches the response to its
                                        // pending request. stationArt = false.
                                        rc2.invoke(pm2, new Object[]{new Long(bapEntryID2), new Integer(st2), locator3, new Boolean(false)});
                                        StringBuffer sb2 = new StringBuffer("IPictureProvider.proxy.responseCoverArt called bapEntryID=");
                                        sb2.append(bapEntryID2);
                                        sb2.append(" sourceType=");
                                        sb2.append(st2);
                                        debugLog(sb2.toString());
                                        if (instanceId2 != st2) {
                                            rc2.invoke(pm2, new Object[]{new Long(bapEntryID2), new Integer(instanceId2), locator3, new Boolean(false)});
                                            StringBuffer sb3 = new StringBuffer("IPictureProvider.proxy.responseCoverArt called bapEntryID=");
                                            sb3.append(bapEntryID2);
                                            sb3.append(" instanceId=");
                                            sb3.append(instanceId2);
                                            debugLog(sb3.toString());
                                        }
                                    }
                                } catch (Throwable t) {
                                    StringBuffer sbx = new StringBuffer("IPictureProvider.proxy.responseCoverArt threw ");
                                    sbx.append(t);
                                    debugLog(sbx.toString());
                                }
                            }
                        }
                        return null;
                    }
                });
            }
            registeredOnPictureManager = pictureManager;
            Method reg = pictureManager.getClass().getMethod(
                "registerPictureProvider", new Class[]{int.class, ipcCls});
            reg.setAccessible(true);
            reg.invoke(pictureManager, new Object[]{new Integer(0), pictureProviderProxy});
            reg.invoke(pictureManager, new Object[]{new Integer(currentSourceType), pictureProviderProxy});
            StringBuffer sbReg = new StringBuffer("AATrackProvider: IPictureProvider proxy registered with type=0 and type=");
            sbReg.append(currentSourceType);
            debugLog(sbReg.toString());
        } catch (Throwable t) {
            StringBuffer sbx = new StringBuffer("AATrackProvider: registerPictureProviderProxy threw ");
            sbx.append(t);
            debugLog(sbx.toString());
        }
    }

    public void handleNowPlayingData(TrackData trackData, int instanceId) {
        StringBuffer sb = new StringBuffer("handleNowPlayingData called, trackData=");
        sb.append(trackData != null ? "non-null" : "null");
        debugLog(sb.toString());
        if (trackData == null) {
            debugLog("handleNowPlayingData: returning early (null trackData)");
            return;
        }
        if (pictureManager == null) {
            pictureManager = findPictureManager();
        }
        try {
            java.lang.reflect.Method[] methods = trackData.getClass().getMethods();
            StringBuffer sbm = new StringBuffer("handleNowPlayingData: trackData getters=");
            for (int i = 0; i < methods.length; i++) {
                java.lang.reflect.Method m = methods[i];
                String mn = m.getName();
                if ((mn.startsWith("getCover") || mn.startsWith("getPicture") || mn.startsWith("getArt") || mn.startsWith("getTitle") || mn.startsWith("getArtist") || mn.startsWith("getAlbum"))
                    && m.getParameterTypes().length == 0) {
                    try {
                        Object v = m.invoke(trackData, new Object[0]);
                        sbm.append(mn);
                        sbm.append("=");
                        sbm.append(v != null ? v : "null");
                        sbm.append(";");
                    } catch (Throwable t) {
                        sbm.append(mn);
                        sbm.append("=<invoke threw>;");
                    }
                }
            }
            debugLog(sbm.toString());
        } catch (Throwable t) {
            StringBuffer sbx = new StringBuffer("handleNowPlayingData: trackData getter reflection threw ");
            sbx.append(t);
            debugLog(sbx.toString());
        }
        String title = trackData.getTitle();
        String artist = trackData.getArtist();
        String album = trackData.getAlbum();
        long durationMs = 0;
        try {
            java.lang.reflect.Method getDuration = trackData.getClass().getMethod("getDuration", new Class[0]);
            Object dur = getDuration.invoke(trackData, new Object[0]);
            if (dur instanceof Integer) {
                durationMs = ((Integer) dur).intValue();
            } else if (dur instanceof Long) {
                durationMs = ((Long) dur).longValue();
            }
        } catch (Throwable t) {
            StringBuffer sbx = new StringBuffer("handleNowPlayingData: getDuration threw ");
            sbx.append(t);
            debugLog(sbx.toString());
        }
        lastDurationMs = durationMs;
        if (title == null) title = "";
        if (artist == null) artist = "";
        if (album == null) album = "";
        // Inspect TrackData for embedded cover art ResourceLocator
        Object embeddedCoverLocator = null;
        try {
            java.lang.reflect.Method[] methods = trackData.getClass().getMethods();
            for (int i = 0; i < methods.length; i++) {
                java.lang.reflect.Method m = methods[i];
                String mn = m.getName();
                if ((mn.startsWith("getCover") || mn.startsWith("getPicture") || mn.startsWith("getArt"))
                    && m.getParameterTypes().length == 0) {
                    Object v = m.invoke(trackData, new Object[0]);
                    if (v != null && "org.dsi.ifc.global.ResourceLocator".equals(v.getClass().getName())) {
                        embeddedCoverLocator = v;
                        break;
                    }
                }
            }
        } catch (Throwable t) {
            StringBuffer sbx = new StringBuffer("handleNowPlayingData: TrackData cover art reflection threw ");
            sbx.append(t);
            debugLog(sbx.toString());
        }
        String coverUrl = "";
        if (embeddedCoverLocator != null) {
            try {
                java.lang.reflect.Method getUrl = embeddedCoverLocator.getClass().getMethod("getUrl", new Class[0]);
                String ecUrl = (String) getUrl.invoke(embeddedCoverLocator, new Object[0]);
                if (ecUrl != null && !ecUrl.equals(lastCoverUrl)) {
                    lastCoverUrl = ecUrl;
                }
                StringBuffer sbc = new StringBuffer("handleNowPlayingData: embedded cover art url='");
                sbc.append(ecUrl);
                sbc.append("' picId=");
                sbc.append(currentPicId);
                debugLog(sbc.toString());
            } catch (Throwable t) {
                StringBuffer sbx = new StringBuffer("handleNowPlayingData: embedded cover locator read threw ");
                sbx.append(t);
                debugLog(sbx.toString());
            }
        }
        boolean changed = !title.equals(lastTitle) || !artist.equals(lastArtist) || !album.equals(lastAlbum);
        int prevPicId = currentPicId;
        final boolean deferStationUpdate = changed && embeddedCoverLocator == null;
        if (changed) {
            cancelPendingTimer();
            lastTitle = title;
            lastArtist = artist;
            lastAlbum = album;
            lastListRef = 0;
        }
        if (currentPicId != prevPicId) {
            lastListRef = 0;
        }
        if (deferStationUpdate) {
            lastCoverUrl = "";
            currentCoverPath = "";
            currentPicId = 0;
            lastListRef = 0;
            deleteOldCoverFiles(0);
            readSourceType();
            boolean sentArtworkImmediately = false;
            File artwork = findNewCompleteArtworkFile();
            if (artwork != null) {
                try {
                    String immediateCoverPath = normalizeCoverArtUrl(artwork.getAbsolutePath());
                    if (currentPicId != 0 && immediateCoverPath.length() > 0) {
                        long listRef = newListRef();
                        sentWithoutCover = false;
                        registerPictureProviderProxy();
                        Object info = createCurrentStationInfo(title, artist, album);
                        if (info != null) {
                            sendCurrentStation(info, currentPicId, immediateCoverPath, listRef);
                            sentArtworkImmediately = true;
                            debugLog("handleNowPlayingData: sent complete artwork on immediate sample");
                        } else {
                            debugLog("handleNowPlayingData: CombiBAPCurrentStationInfo not found");
                        }
                    }
                } catch (Throwable t) {
                    StringBuffer sbx = new StringBuffer("handleNowPlayingData: immediate artwork send failed ");
                    sbx.append(t);
                    debugLog(sbx.toString());
                }
            }
            if (!sentArtworkImmediately) {
                sentWithoutCover = true;
                lastZeroSentMs = System.currentTimeMillis();
                try {
                    Object info = createCurrentStationInfo(title, artist, album);
                    if (info != null) {
                        sendCurrentStation(info, 0, "", 0L);
                    } else {
                        debugLog("handleNowPlayingData: CombiBAPCurrentStationInfo not found");
                    }
                } catch (Throwable t) {
                    StringBuffer sbx = new StringBuffer("handleNowPlayingData: immediate no-artwork send failed ");
                    sbx.append(t);
                    debugLog(sbx.toString());
                }
                startArtworkSampling(title, artist, album);
            }
        }
        coverUrl = deferStationUpdate ? "" : normalizeCoverArtUrl(lastCoverUrl);
        // Read live activeSource.sourceType from BAP Function 16
        readSourceType();
        StringBuffer sb3 = new StringBuffer("handleNowPlayingData: title='");
        sb3.append(title);
        sb3.append("' artist='");
        sb3.append(artist);
        sb3.append("' album='");
        sb3.append(album);
        sb3.append("'");
        debugLog(sb3.toString());
        lastTitle = title;
        lastArtist = artist;
        lastAlbum = album;
        try {
            Class<?> infoCls = forName("de.audi.atip.interapp.combi.bap.audio.data.CombiBAPCurrentStationInfo");
            if (infoCls == null) {
                debugLog("CombiBAPCurrentStationInfo not found");
                return;
            }
            Object info = createCurrentStationInfo(title, artist, album);
            if (info == null) {
                debugLog("CombiBAPCurrentStationInfo not found");
                return;
            }
            // Generate non-zero 16-bit listRef when cover art is present.
            long listRef = 0;
            if (coverUrl != null && coverUrl.length() > 0 && currentPicId != 0) {
                if (lastListRef > 0 && lastListRef < 65535) {
                    listRef = lastListRef;
                    StringBuffer sbw = new StringBuffer("handleNowPlayingData: reusing listRef=");
                    sbw.append(listRef);
                    debugLog(sbw.toString());
                } else {
                    listRef = newListRef();
                    StringBuffer sbw = new StringBuffer("handleNowPlayingData: generated listRef=");
                    sbw.append(listRef);
                    debugLog(sbw.toString());
                }
            } else if (coverUrl != null && coverUrl.length() > 0 && currentPicId == 0) {
                sentWithoutCover = true;
            } else if (!deferStationUpdate) {
                sentWithoutCover = false;
            }
            // Register IPictureProvider proxy once before sendCurrentStation triggers
            // the Virtual Cockpit's requestPicture callback.
            registerPictureProviderProxy();
            if (!deferStationUpdate) {
                sendCurrentStation(info, effectivePicId(coverUrl), coverUrl, listRef);
            }
        } catch (Throwable t) {
            StringBuffer sbx = new StringBuffer("handleNowPlayingData: threw ");
            sbx.append(t);
            debugLog(sbx.toString());
        }
        logCall(1000000, "handleNowPlayingData completed");
    }

    private int effectivePicId(String coverUrl) {
        if (coverUrl != null && coverUrl.length() > 0 && currentPicId != 0) {
            sentWithoutCover = false;
            return currentPicId;
        }
        return 0;
    }

    public void handleCoverArtUrl(ResourceLocator resourceLocator, int instanceId) {
        cancelPendingTimer();
        StringBuffer sb = new StringBuffer("handleCoverArtUrl called, resourceLocator=");
        sb.append(resourceLocator != null ? "non-null" : "null");
        debugLog(sb.toString());
        if (resourceLocator == null) {
            debugLog("handleCoverArtUrl: returning early (null resourceLocator)");
            return;
        }
        if (pictureManager == null) {
            pictureManager = findPictureManager();
        }
        String url = resourceLocator.getUrl();
        if (url == null) url = "";
        boolean urlChanged = !url.equals(lastCoverUrl);
        lastCoverUrl = url;
        int prevPicId = currentPicId;
        String coverPath = normalizeCoverArtUrl(lastCoverUrl);
        boolean changed = urlChanged || (currentPicId != 0 && currentPicId != prevPicId);
        if (changed) {
            lastListRef = 0;
        }
        // Read live activeSource.sourceType from BAP Function 16
        readSourceType();
        StringBuffer sb3 = new StringBuffer("handleCoverArtUrl: url='");
        sb3.append(url);
        sb3.append("' picId=");
        sb3.append(currentPicId);
        sb3.append(" sourceType=");
        sb3.append(currentSourceType);
        sb3.append(" changed=");
        sb3.append(changed);
        debugLog(sb3.toString());
        if (!changed && lastTitle.length() == 0 && lastArtist.length() == 0) {
            debugLog("handleCoverArtUrl: no change and no track info, returning");
            return;
        }
        try {
            Class<?> infoCls = forName("de.audi.atip.interapp.combi.bap.audio.data.CombiBAPCurrentStationInfo");
            if (infoCls == null) {
                debugLog("CombiBAPCurrentStationInfo not found");
                return;
            }
            Object info = infoCls.getDeclaredConstructor().newInstance();
            int pType = lastTitle.length() > 0 ? 6 : 0;
            Method setPrimary = infoCls.getMethod("setPrimaryInformation", new Class[]{String.class, int.class, int.class});
            setPrimary.invoke(info, new Object[]{lastTitle, new Integer(pType), new Integer(0)});
            int sType = lastArtist.length() > 0 ? 73 : 0;
            Method setSecondary = infoCls.getMethod("setSecondaryInformation", new Class[]{String.class, int.class});
            setSecondary.invoke(info, new Object[]{lastArtist, new Integer(sType)});
            int tType = lastAlbum.length() > 0 ? 74 : 0;
            Method setTertiary = infoCls.getMethod("setTertiaryInformation", new Class[]{String.class, int.class});
            setTertiary.invoke(info, new Object[]{lastAlbum, new Integer(tType)});
            // Virtual Cockpit rejects non-zero listRef! Must be 0.
            Method setListRef = infoCls.getMethod("setListRef", new Class[]{int.class});
            setListRef.invoke(info, new Object[]{new Integer(0)});
            Method setListAbsPos = infoCls.getMethod("setListAbsolutePosition", new Class[]{int.class});
            setListAbsPos.invoke(info, new Object[]{new Integer(0)});
            // Generate non-zero 16-bit listRef when cover art changed.
            long listRef = 0;
            if (changed && currentPicId != 0) {
                listRef = ((System.currentTimeMillis() & 0x7FFFFFFFL) % 65533L) + 1;
                lastListRef = listRef;
                sentWithoutCover = false;
                StringBuffer sbw = new StringBuffer("handleCoverArtUrl: cover art changed, listRef=");
                sbw.append(listRef);
                debugLog(sbw.toString());
            } else if (!changed && currentPicId != 0) {
                listRef = lastListRef > 0 && lastListRef < 65535 ? lastListRef : 1;
            }
            // Register IPictureProvider proxy once (AbstractPictureManager.requestCoverArt
            // looks up pictureProviders by type 0 hardcoded).
            registerPictureProviderProxy();
            sendCurrentStation(info, effectivePicId(coverPath), coverPath, listRef);
        } catch (Throwable t) {
            StringBuffer sbx = new StringBuffer("handleCoverArtUrl: threw ");
            sbx.append(t);
            debugLog(sbx.toString());
        }
        logCall(1000000, "handleCoverArtUrl completed");
    }

    public void handlePlayPosition(int position, int instanceId) {
        if (terminalModeService == null) {
            Object tms = findTerminalModeService();
            terminalModeService = tms;
        }
        if (terminalModeService != null) {
            try {
                Class<?> playPositionCls = forName("de.audi.atip.interapp.combi.bap.audio.data.PlayPosition");
                if (playPositionCls != null) {
                    Class<?> builderCls = forName("de.audi.atip.interapp.combi.bap.audio.data.PlayPosition$Builder");
                    Object builder = builderCls.getDeclaredConstructor().newInstance();
                    Class<?> timeStampCls = forName("de.audi.atip.interapp.bap.data.TimeStamp");
                    Object elapsed = timeStampCls.getMethod("getInstanceFromSeconds", new Class[]{int.class}).invoke(null, new Object[]{new Integer(position / 1000)});
                    Object totalSecs = timeStampCls.getMethod("getInstanceFromSeconds", new Class[]{int.class}).invoke(null, new Object[]{new Integer((int) (lastDurationMs / 1000))});
                    Method setTimePosition = builderCls.getMethod("setTimePosition", new Class[]{timeStampCls});
                    Method setTotalPlayTime = builderCls.getMethod("setTotalPlayTime", new Class[]{timeStampCls});
                    Method setVariableBitRate = builderCls.getMethod("setVariableBitRate", new Class[]{boolean.class});
                    Method build = builderCls.getMethod("build", new Class[0]);
                    setTimePosition.invoke(builder, new Object[]{elapsed});
                    setTotalPlayTime.invoke(builder, new Object[]{totalSecs});
                    setVariableBitRate.invoke(builder, new Object[]{new Boolean(false)});
                    Object playPos = build.invoke(builder, new Object[0]);
                    Method updatePlayPosition = terminalModeService.getClass().getMethod("updatePlayPosition", new Class[]{playPositionCls});
                    updatePlayPosition.setAccessible(true);
                    updatePlayPosition.invoke(terminalModeService, new Object[]{playPos});
                    StringBuffer sbpp = new StringBuffer("handlePlayPosition: PlayPosition(");
                    sbpp.append(position / 1000);
                    sbpp.append("/");
                    sbpp.append(lastDurationMs / 1000);
                    sbpp.append(") sent to terminalModeService.updatePlayPosition");
                    debugLog(sbpp.toString());
                }
            } catch (Throwable t) {
                StringBuffer sbx = new StringBuffer("handlePlayPosition: terminalModeService.updatePlayPosition threw ");
                sbx.append(t);
                debugLog(sbx.toString());
            }
        }
    }

    private void debugLog(String msg) {
        if (!new File("/tmp/aa_debug").exists()) return;
        try {
            SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss.SSS");
            StringBuffer sb = new StringBuffer();
            sb.append(sdf.format(new Date()));
            sb.append(" AATrackProvider: ");
            sb.append(msg);
            java.io.File capped = new java.io.File("/tmp/aacoverart.log"); // RAM: 64 KB at most
            if (capped.length() > 65536L) capped.delete();
            FileWriter fw = new FileWriter("/tmp/aacoverart.log", true);
            PrintWriter pw = new PrintWriter(fw);
            pw.println(sb.toString());
            pw.close();
        } catch (Throwable t) {}
    }
}
