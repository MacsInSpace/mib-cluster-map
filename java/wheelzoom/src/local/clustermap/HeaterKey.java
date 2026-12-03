package local.clustermap;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Method;

/**
 * mib-cluster-map: holding the console RADIO key switches the auxiliary
 * heater on or off, through the stock function the joker key would call.
 *
 * Nothing new is sent to the car. The stock joker key processor
 * (de.audi.tghu.car.comfort.JokerKeyProcessor, listener of button model
 * 60229) calls AuxHeaterCoolerProcessor.toggleOnOffByJokerKey() when the
 * joker key's function is "auxiliary heating on / off". This class reaches
 * the same method itself: the processor is the listener of its own button
 * model 60050; failing that, button model 60229 -> its listener (the
 * JokerKeyProcessor) -> its field app -> the processor array -> entry 20.
 * The method checks the heater's faults and the view option, sends the DSI
 * request and shows the stock messages, so this class adds no banner.
 *
 * In toggle mode a RADIO press is held back until it is released or held
 * long enough: a shorter press then reaches stock (press and release
 * together, so the radio opens as usual); a hold never does. In log mode and
 * when off, every key reaches stock at once.
 *
 * Settings: the unit's gal_dualscreen.conf, read again when it changes.
 *   CLUSTERMAP_HEATER_KEY=toggle   hold RADIO to switch the heater on / off
 *   CLUSTERMAP_HEATER_KEY=log      the same detection, only logged: nothing
 *       is sent; every press, its length, whether the stock processor can
 *       be reached and the heater's models are noted
 *   0, no line (the default) or no settings file: nothing is installed.
 *   CLUSTERMAP_HEATER_KEY_HOLD_MS=<800..5000>   default 1500
 * touch /tmp/clustermap-heater-off: RADIO as stock until the next boot.
 * Log: /tmp/clustermap-heater.log, at most 128 KiB.
 *
 * Threads: this class's own thread reads the settings and the key times and
 * decides; the toggle itself runs on the HMI's thread (Hmi.post), which owns
 * the models. Stock classes are reached by reflection, except the three
 * types the filter has to name. Java 1.2 class library and language.
 */
public final class HeaterKey implements Runnable, HmiJob {
    static final int OFF_MODE = 0, LOG_MODE = 1, TOGGLE_MODE = 2;

    /* KeyEvent.KEY_TUN: the console RADIO key. */
    static final int KEY_RADIO = 1;
    private static final int JOKER_BUTTON = 60229, OFF_BUTTON = 60050;
    private static final int PROCESSOR_AUXHEATCOOL = 20;
    /* Aux heater models: error hint, running time, mode. */
    private static final int[] MODELS = {60041, 60047, 60048, 60049, 60052, 60014, 60015, 60016, 60050};
    static final long DEFAULT_HOLD_MS = 1500L, MIN_HOLD_MS = 800L, MAX_HOLD_MS = 5000L;
    private static final long AFTER_MS = 3000L;
    private static final int JOB_TOGGLE = 1;

    /* The properties are for tests only. */
    private static final String CONF = System.getProperty("clustermap.heaterkey.conf",
            "/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf");
    static final String OFF = "/tmp/clustermap-heater-off";
    private static final String LOG = System.getProperty("clustermap.heaterkey.log",
            "/tmp/clustermap-heater.log");
    private static final int LOG_MAX = 131072;
    private static final String KEY = "CLUSTERMAP_HEATER_KEY=";
    private static final String HOLD_KEY = "CLUSTERMAP_HEATER_KEY_HOLD_MS=";

    private static final Object LOCK = new Object();
    private static Thread worker;

    /* Read by the filter on the HMI's posting threads. */
    static volatile boolean recording;
    static volatile int mode = OFF_MODE;
    static volatile long holdMs = DEFAULT_HOLD_MS;

    /* The key, guarded by WAKE: down since downAt (0: up); handled once the
     * hold has fired; releasedMs is a finished press waiting to be logged. */
    private static final Object WAKE = new Object();
    private static long downAt;
    private static boolean handled;
    private static long releasedMs = -1;
    private static boolean changed;

    private static long confStamp = -1;
    private static HeaterKeyFilter filter;
    private static Object hmiApp, hmiService;
    private static long afterAt;
    private static boolean fallbackNoted;
    private static final long IDLE_MS = 2000L;

    private HeaterKey() {
    }

    /** From the wheel-zoom timer's constructor; only the first call counts. */
    public static void start() {
        try {
            synchronized (LOCK) {
                if (worker != null) {
                    return;
                }
                worker = new Thread(new HeaterKey(), "ClusterMapHeaterKey");
                worker.setDaemon(true);
                worker.start();
            }
        } catch (Throwable t) {
            note("start failed: ", t);
        }
    }

    public void run() {
        try {
            Thread.sleep(Long.parseLong(System.getProperty("clustermap.heaterkey.delay", "20000")));
        } catch (Throwable ignored) {
        }
        long reloadAt = 0;
        while (true) {
            try {
                long now = System.currentTimeMillis();
                if (now >= reloadAt || now < reloadAt - 2000L) {
                    reload();
                    reloadAt = now + 2000L;
                }
                boolean on = mode != OFF_MODE && !new File(OFF).exists();
                if (on && filter == null) {
                    install();
                }
                recording = on && filter != null;
                long released;
                boolean held = false;
                synchronized (WAKE) {
                    if (!recording) {
                        downAt = 0;
                        releasedMs = -1;
                        afterAt = 0;
                    }
                    released = releasedMs;
                    releasedMs = -1;
                    if (downAt != 0 && !handled && System.currentTimeMillis() - downAt >= holdMs) {
                        handled = true;
                        held = true;
                    }
                    changed = false;
                }
                if (released >= 0) {
                    log(new StringBuffer(48).append("RADIO released after ").append(released).append(" ms")
                            .toString());
                }
                if (held) {
                    hold();
                }
                if (afterAt != 0 && System.currentTimeMillis() >= afterAt) {
                    afterAt = 0;
                    log(new StringBuffer("3 s later: ").append(state()).toString());
                }
                synchronized (WAKE) {
                    if (!changed) {
                        long wait = recording ? 250L : IDLE_MS;
                        if (downAt != 0 && !handled) {
                            wait = Math.max(10L, Math.min(wait, downAt + holdMs - System.currentTimeMillis()));
                        }
                        WAKE.wait(wait);
                    }
                }
            } catch (Throwable t) {
                note("round failed: ", t);
                synchronized (WAKE) {
                    downAt = 0; // never act on an old press
                }
                try {
                    Thread.sleep(10000L);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** From the filter: RADIO went down or up. Must not throw or block. On a
     * release, true when this press's hold has fired (then the press is ours). */
    static boolean key(int code, boolean down) {
        long now = System.currentTimeMillis();
        synchronized (WAKE) {
            boolean fired = false;
            if (down) {
                if (downAt != 0) {
                    return false; // a repeated press: the first one counts
                }
                downAt = now;
                handled = false;
            } else {
                if (downAt == 0) {
                    return false;
                }
                fired = handled;
                releasedMs = now - downAt;
                downAt = 0;
            }
            changed = true;
            WAKE.notifyAll();
            return fired;
        }
    }

    /** For the filter: hold back RADIO presses (toggle mode only). */
    static boolean holdingBack() {
        return recording && mode == TOGGLE_MODE;
    }

    /* RADIO has been down for the hold time. */
    private static void hold() {
        try {
            log(new StringBuffer(200).append("RADIO held ").append(holdMs).append(" ms: ").append(state()).toString());
            if (mode != TOGGLE_MODE) {
                log("log only: nothing sent");
            } else if (!new File(OFF).exists()) {
                if (!Hmi.post(new HeaterKey(), JOB_TOGGLE) && !fallbackNoted) {
                    fallbackNoted = true;
                    log("HMI thread not reached: changes made on this thread instead");
                }
            }
            afterAt = System.currentTimeMillis() + AFTER_MS;
        } catch (Throwable t) {
            note("hold failed: ", t);
        }
    }

    /** On the HMI thread (Hmi): the toggle. Never throws. */
    public void hmiRun(int job) {
        try {
            if (job == JOB_TOGGLE) {
                Object p = processor();
                if (p == null) {
                    log("aux heater processor not reached: nothing sent");
                    return;
                }
                p.getClass().getMethod("toggleOnOffByJokerKey", new Class[0]).invoke(p, new Object[0]);
                log("toggleOnOffByJokerKey() called");
            }
        } catch (Throwable t) {
            note("toggle failed: ", t);
        }
    }

    /* The stock AuxHeaterCoolerProcessor: first as the listener of its own
     * "off" button model 60050 (the processor itself), else through the
     * joker key's button model 60229 -> its listener -> field app -> the
     * processor array, entry 20. Null when neither leads to it; why is
     * kept in why (worker thread only). */
    private static String why = "";

    private static Object processor() throws Exception {
        StringBuffer w = new StringBuffer(80);
        Class pc = Class.forName("de.audi.tghu.car.aircon.AuxHeaterCoolerProcessor");
        Object l = listener(OFF_BUTTON, w);
        if (l != null && pc.isInstance(l)) {
            why = "";
            return l;
        }
        if (l != null) {
            w.append(OFF_BUTTON).append(" listener is ").append(l.getClass().getName()).append("; ");
        }
        l = listener(JOKER_BUTTON, w);
        if (l != null) {
            java.lang.reflect.Field af = field(l.getClass(), "app");
            Object appObj = af == null ? null : af.get(l);
            java.lang.reflect.Field pf = appObj == null ? null : field(appObj.getClass(), "processor");
            Object arr = pf == null ? null : pf.get(appObj);
            if (arr == null || !arr.getClass().isArray()
                    || java.lang.reflect.Array.getLength(arr) <= PROCESSOR_AUXHEATCOOL) {
                w.append(JOKER_BUTTON).append(" listener ").append(l.getClass().getName()).append(" has no processor list");
            } else {
                Object p = java.lang.reflect.Array.get(arr, PROCESSOR_AUXHEATCOOL);
                if (p != null && pc.isInstance(p)) {
                    why = "";
                    return p;
                }
                w.append("processor list entry 20 is ").append(p == null ? "null" : p.getClass().getName());
            }
        }
        why = w.toString();
        return null;
    }

    /* A button model's listener object (null, and a reason, when it has none). */
    private static Object listener(int id, StringBuffer w) throws Exception {
        Object h = app();
        Object m = h == null ? null : Class.forName("de.audi.atip.hmi.IHMIServiceApp")
                .getMethod("getButtonModel", new Class[] {Integer.TYPE})
                .invoke(h, new Object[] {new Integer(id)});
        if (m == null) {
            w.append("no button model ").append(id).append("; ");
            return null;
        }
        // A BufferedButtonModel keeps the listener in the ButtonModel it wraps.
        Object holder = m;
        java.lang.reflect.Field f = field(holder.getClass(), "buttonListener");
        if (f == null) {
            java.lang.reflect.Field inner = field(m.getClass(), "buttonModel");
            holder = inner == null ? null : inner.get(m);
            f = holder == null ? null : field(holder.getClass(), "buttonListener");
        }
        Object l = f == null ? null : f.get(holder);
        if (l == null) {
            w.append("button model ").append(id).append(" (").append(m.getClass().getName())
                    .append(") has no listener; ");
        }
        return l;
    }

    private static java.lang.reflect.Field field(Class c, String name) {
        for (; c != null; c = c.getSuperclass()) {
            try {
                java.lang.reflect.Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (Throwable ignored) {
                // the superclass
            }
        }
        return null;
    }

    /* For the log: can the stock processor be reached (read only), and the
     * heater's models. */
    private static String state() {
        StringBuffer b = new StringBuffer(160);
        try {
            b.append("screen ").append(screen()).append(", processor ")
                    .append(processor() != null ? "reachable" : new StringBuffer("NOT reachable (").append(why).append(')').toString());
            for (int i = 0; i < MODELS.length; i++) {
                int v;
                try {
                    v = choice(MODELS[i]);
                } catch (Throwable t) {
                    v = -2; // not a choice model
                }
                b.append(i == 0 ? "; models " : ", ").append(MODELS[i]).append('=').append(v);
            }
        } catch (Throwable t) {
            b.append(" state unreadable: ").append(String.valueOf(t));
        }
        return b.toString();
    }

    private static int screen() throws Exception {
        Object s = service();
        if (s == null) {
            return -1;
        }
        return ((Integer) Class.forName("de.audi.atip.hmi.HMIService")
                .getMethod("getCurrentScreenID", new Class[0])
                .invoke(s, new Object[0])).intValue();
    }

    /* A choice model's value (-1: none, -2: not a choice model, e.g. a range). */
    private static int choice(int id) throws Exception {
        Object h = app();
        Object m = h == null ? null : Class.forName("de.audi.atip.hmi.IHMIServiceApp")
                .getMethod("getChoiceModel", new Class[] {Integer.TYPE})
                .invoke(h, new Object[] {new Integer(id)});
        if (m == null) {
            return -1;
        }
        return ((Integer) Class.forName("de.audi.atip.hmi.modelaccess.ChoiceModelApp")
                .getMethod("getValue", new Class[0]).invoke(m, new Object[0])).intValue();
    }

    /* ---- installing the filter ------------------------------------------- */

    private static void install() {
        try {
            Object s = service();
            if (s == null) {
                return; // the framework is not up yet; next round
            }
            Object admin = Class.forName("de.audi.atip.hmi.HMIService")
                    .getMethod("getEventDispatcherAdmin", new Class[0]).invoke(s, new Object[0]);
            if (admin == null) {
                return;
            }
            HeaterKeyFilter f = new HeaterKeyFilter();
            Method add = Class.forName("de.audi.atip.hmi.event.EventDispatcherAdmin")
                    .getMethod("addEventFilter",
                            new Class[] {Class.forName("de.esolutions.fw.util.commons.job.IJobFilter")});
            add.invoke(admin, new Object[] {f});
            filter = f;
            log(new StringBuffer("RADIO key (mib-cluster-map): filter installed, ").append(state()).toString());
        } catch (Throwable t) {
            note("filter not installed, keys as stock: ", t);
            mode = OFF_MODE; // do not try again until the settings change
        }
    }

    private static Object framework() throws Exception {
        return Class.forName("de.audi.tghu.navi.app.Navigation")
                .getMethod("getFramework", new Class[0]).invoke(null, new Object[0]);
    }

    private static Object service() throws Exception {
        if (hmiService == null) {
            Object fw = framework();
            if (fw == null) {
                return null;
            }
            hmiService = Class.forName("de.audi.atip.base.IFrameworkAccess")
                    .getMethod("getHMIService", new Class[0]).invoke(fw, new Object[0]);
        }
        return hmiService;
    }

    private static Object app() throws Exception {
        if (hmiApp == null) {
            Object fw = framework();
            if (fw == null) {
                return null;
            }
            hmiApp = Class.forName("de.audi.atip.base.IFrameworkAccess")
                    .getMethod("getHmiServiceApp", new Class[0]).invoke(fw, new Object[0]);
        }
        return hmiApp;
    }

    /* ---- settings ------------------------------------------------------- */

    private static void reload() {
        File f = new File(CONF);
        long stamp = f.exists() ? f.lastModified() ^ f.length() : 0;
        if (stamp == confStamp) {
            return;
        }
        confStamp = stamp;
        // Off unless a line asks for it: this one switches a heater.
        int newMode = OFF_MODE;
        long newHold = DEFAULT_HOLD_MS;
        boolean haveMode = false, haveHold = false;
        FileInputStream in = null;
        try {
            if (f.exists()) {
                in = new FileInputStream(f);
                byte[] b = new byte[(int) Math.min(f.length(), 262144L)];
                int n = 0;
                while (n < b.length) {
                    int r = in.read(b, n, b.length - n);
                    if (r <= 0) break;
                    n += r;
                }
                String text = new String(b, 0, n);
                int pos = 0;
                while (pos < text.length()) {
                    int end = pos;
                    while (end < text.length() && text.charAt(end) != '\n') end++;
                    String line = text.substring(pos, end).trim();
                    pos = end + 1;
                    // The first active line counts, as for the other settings.
                    if (!haveMode && line.startsWith(KEY)) {
                        haveMode = true;
                        String v = line.substring(KEY.length()).trim();
                        newMode = v.equals("toggle") ? TOGGLE_MODE : v.equals("log") ? LOG_MODE : OFF_MODE;
                    } else if (!haveHold && line.startsWith(HOLD_KEY)) {
                        haveHold = true;
                        try {
                            long v = Long.parseLong(line.substring(HOLD_KEY.length()).trim());
                            newHold = Math.max(MIN_HOLD_MS, Math.min(MAX_HOLD_MS, v));
                        } catch (NumberFormatException e) {
                            // the default
                        }
                    }
                }
            }
        } catch (Throwable t) {
            note("settings unreadable, RADIO key off: ", t);
            newMode = OFF_MODE;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
        holdMs = newHold;
        if (newMode != mode) {
            mode = newMode;
            log(newMode == OFF_MODE ? "RADIO key: off" : new StringBuffer(64)
                    .append(newMode == TOGGLE_MODE ? "RADIO key: heater on / off after holding "
                            : "RADIO key: log only, hold ").append(newHold).append(" ms").toString());
        }
    }

    /* ---- log ------------------------------------------------------------ */

    static void log(String what) {
        logText(new StringBuffer(what.length() + 16).append(System.currentTimeMillis()).append(' ')
                .append(what).toString());
    }

    static void note(String what, Throwable t) {
        Throwable c = t;
        if (t instanceof java.lang.reflect.InvocationTargetException) {
            Throwable x = ((java.lang.reflect.InvocationTargetException) t).getTargetException();
            if (x != null) {
                c = x;
            }
        }
        log(new StringBuffer(what).append(String.valueOf(c)).toString());
    }

    private static void logText(String line) {
        FileOutputStream out = null;
        try {
            File f = new File(LOG);
            if (f.length() >= LOG_MAX) {
                return; // full: keep the first part, which has the setup lines
            }
            out = new FileOutputStream(LOG, true);
            out.write(new StringBuffer(line).append('\n').toString().getBytes());
        } catch (Throwable ignored) {
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
