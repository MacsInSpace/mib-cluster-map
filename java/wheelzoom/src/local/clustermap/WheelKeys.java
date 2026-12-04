package local.clustermap;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * mib-cluster-map: steering-wheel buttons as next/previous track for CarPlay
 * on the AU57x (A6/A7 C7.5, MU1425 lsd.jxe 44688282 bytes).
 *
 * The stock smartphone integration already does what a media key should:
 * de.audi.app.terminalmode.HardKeyListener listens on button models 240002
 * (TERMINAL_HK_NEXT_BUTTON) and 240003 (TERMINAL_HK_PREV_BUTTON) and hands
 * them to HardKeyDSIListener, where a press shorter than 500 ms is a track
 * skip and a longer one seeks until the key is released (only while the
 * phone has the audio). So nothing new is sent to the phone: a button chosen
 * here is passed on as a press and release of 240002 or 240003, through the
 * stock ButtonModel, exactly as the car's own next/previous keys arrive.
 *
 * Threads: the button listeners are called by the HMI on its own thread, so
 * the remapped presses are sent from there; putting our listener in front of
 * the stock one is done there too (Hmi.post). This class's own thread only
 * reads the settings, every 2 s.
 *
 * Settings: the unit's own copy of gal_dualscreen.conf, read again whenever
 * it changes (checked every 2 s), so the green menu's switches
 * (ClusterMapWheelKeys, scripts/menu_switch.sh) count at once:
 *   CLUSTERMAP_WHEEL_KEYS=0|log|remap   remap: as log, and the two
 *       buttons below become next/previous track; log: watched keys are
 *       logged and passed on; 0, or no line (the default): every key as
 *       stock.
 *   CLUSTERMAP_WHEEL_KEYS_NEXT=<model>  default 140001 (the SDS PTT_BUTTON,
 *       the voice key; it reports press and release, so holding it seeks);
 *       0 leaves it stock. While the voice key is remapped its long, double
 *       and off models (140002-140004) are held back too, so Siri and the
 *       car's speech dialog do not start.
 *   CLUSTERMAP_WHEEL_KEYS_PREV=<model>  default 40961, the "i" nav-info key
 *       on the wheel (NaviModelBank.MFL_VOLUME_BUTTON; its stock listener,
 *       LastAnnouncementHandler, repeats the last announcement on keyTyped;
 *       found on an A7's log, 40605 is the screen's repeat button and never
 *       saw the wheel key); 0 leaves that key stock.
 *   CLUSTERMAP_WHEEL_KEYS_DOUBLE_NEXT=1|0, CLUSTERMAP_WHEEL_KEYS_DOUBLE_PREV=1|0
 *       on (1, also with no line): a double tap of that key does its stock
 *       job (voice key: Siri / speech dialog; nav-info key: repeat the last
 *       announcement) and the first tap's skip is cancelled (KeyTap).
 *
 * How: a daemon thread wraps the listener of each watched button model
 * (de.audi.atip.hmi.model.ButtonModel.buttonListener) in a KeyTap, through
 * the stock setButtonListener, and wraps it again if the stock code sets a
 * new one. A KeyTap passes everything on while the settings say so, so
 * switching off needs no unwrapping. Stock classes are reached by reflection
 * only, as in WheelZoom and GfxKeep. Java 1.2 class library and language.
 *
 * Log: /tmp/clustermap-wheelkeys.log. touch /tmp/clustermap-wheelkeys-off
 * passes every key on unchanged until the next boot.
 */
public final class WheelKeys implements Runnable, HmiJob {
    static final int NEXT = 240002;
    static final int PREV = 240003;
    /* The stock CarPlay phone button (MFLPhoneButtonsListener): on this car
     * it sends CarPlay's one call key, FLASH_CALL, which answers a ringing
     * call and hangs up a running one. */
    static final int PHONE = 240020;
    /* CarPlay's call state as CallLog last heard it: 0 none, 1 active,
     * 2 held, 3 ringing / dialing (org.dsi.ifc.carplay.CallState.status). */
    static volatile int callStatus;
    /* Not a model: send() hands it to CallLog.end (refuse a ringing call). */
    static final int END_CALL = -14;
    private static final int PTT = 140001;
    private static final int[] PTT_OTHERS = {140002, 140003, 140004};
    private static final int DEFAULT_NEXT = PTT;
    private static final int DEFAULT_PREV = 40961;

    static final int OFF_MODE = 0, LOG_MODE = 1, REMAP_MODE = 2;

    /* Watched in log mode: the voice key's four models, the nav-info and
     * joker candidates, and the car's own next/previous keys for comparison. */
    private static final int[] LOG_IDS = {
        140001, 140002, 140003, 140004,   // SDS: PTT, PTT long, PTT double, PTT off
        40961, 40605, 40902,              // navi: MFL nav-info key, repeat button, info notifier
        20209, 60229,                     // joker key (media, car)
        240002, 240003, 240026, 240027,   // smartphone: next/prev, arrow next/prev
        240019, 240020,                   // smartphone: MFL hang up, hook
        20462, 20463, 10080, 10081        // media and tuner next/prev
    };

    /* The properties are for tests/wheelkeys_logic_test.sh only. */
    private static final String CONF = System.getProperty("clustermap.wheelkeys.conf",
            "/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf");
    static final String OFF = "/tmp/clustermap-wheelkeys-off";
    private static final String LOG = System.getProperty("clustermap.wheelkeys.log",
            "/tmp/clustermap-wheelkeys.log");
    private static final int LOG_MAX = 65536;

    private static final Object LOCK = new Object();
    private static Thread worker;
    private static Object hmi;

    static volatile int mode = OFF_MODE;
    static volatile int nextSrc = DEFAULT_NEXT;
    static volatile int prevSrc = DEFAULT_PREV;
    static volatile boolean doubleNext = true;
    static volatile boolean doublePrev = true;
    /* The voice key's KeyTap, for the separate double-click model 140003. */
    private static volatile KeyTap voiceTap;
    private static long confStamp = -1;

    /* Jobs for the HMI thread (hmiRun): put our listener in front, logging
     * each model's state or only what changed. */
    private static final int JOB_WRAP = 1, JOB_WRAP_REPORT = 2;
    private static boolean fallbackNoted;

    private WheelKeys() {
    }

    /** On the HMI thread (Hmi): our listener in front of each watched model.
     * The listeners themselves are called on that thread by the HMI. */
    public void hmiRun(int job) {
        try {
            int[] ids = watched();
            for (int i = 0; i < ids.length; i++) {
                wrap(ids[i], job == JOB_WRAP_REPORT);
            }
        } catch (Throwable t) {
            note("wrap failed: ", t);
        }
    }

    /** From the wheel-zoom timer's constructor; only the first call counts. */
    public static void start() {
        try {
            synchronized (LOCK) {
                if (worker != null) {
                    return;
                }
                worker = new Thread(new WheelKeys(), "ClusterMapWheelKeys");
                worker.setDaemon(true);
                worker.setPriority(Thread.MIN_PRIORITY);
                worker.start();
            }
        } catch (Throwable t) {
            note("start failed: ", t);
        }
    }

    public void run() {
        try {
            Thread.sleep(Long.parseLong(System.getProperty("clustermap.wheelkeys.delay", "15000")));
        } catch (Throwable ignored) {
        }
        int rounds = 0;
        while (true) {
            try {
                boolean changed = reload();
                if (mode != OFF_MODE) {
                    // On the HMI thread, which owns the button models (Hmi).
                    if (!Hmi.post(new WheelKeys(), changed || rounds % 30 == 0 ? JOB_WRAP_REPORT : JOB_WRAP)
                            && !fallbackNoted) {
                        fallbackNoted = true;
                        log("HMI thread not reached: listeners set on this thread instead");
                    }
                }
                rounds++;
                Thread.sleep(2000L);
            } catch (Throwable t) {
                note("round failed: ", t);
                try {
                    Thread.sleep(10000L);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static int[] watched() {
        int next = nextSrc, prev = prevSrc;
        boolean addNext = next != 0 && !contains(LOG_IDS, next);
        boolean addPrev = prev != 0 && prev != next && !contains(LOG_IDS, prev);
        int[] ids = new int[LOG_IDS.length + (addNext ? 1 : 0) + (addPrev ? 1 : 0)];
        System.arraycopy(LOG_IDS, 0, ids, 0, LOG_IDS.length);
        int n = LOG_IDS.length;
        if (addNext) ids[n++] = next;
        if (addPrev) ids[n] = prev;
        return ids;
    }

    private static boolean contains(int[] a, int v) {
        for (int i = 0; i < a.length; i++) {
            if (a[i] == v) return true;
        }
        return false;
    }

    /* ---- what a key does ------------------------------------------------ */

    private static boolean remapping() {
        return mode == REMAP_MODE && !new File(OFF).exists();
    }

    /** The model a press of `id` goes to instead, or 0 to pass it on. */
    static int target(int id) {
        if (id == 0 || !remapping()) {
            return 0;
        }
        if (callStatus != 0) {
            // In a call: next = answer / hang up; previous = refuse while
            // ringing, else hang up.
            if (id == nextSrc) return PHONE;
            if (id == prevSrc) return callStatus == 3 ? END_CALL : PHONE;
            return 0;
        }
        if (id == nextSrc) return NEXT;
        if (id == prevSrc) return PREV;
        return 0;
    }

    /** True when a double tap of this remapped key gives its stock job. */
    static boolean doubleTap(int id) {
        if (id == 0 || callStatus != 0) return false;
        if (id == nextSrc) return doubleNext;
        if (id == prevSrc) return doublePrev;
        return false;
    }

    /** True when the voice key is remapped and its double tap is on. */
    static boolean voiceDoubleTap() {
        return target(PTT) != 0 && doubleTap(PTT);
    }

    static KeyTap voiceTap() {
        return voiceTap;
    }

    /** True for a model held back altogether (the voice key's other models). */
    static boolean swallowed(int id) {
        if (prevSrc != PTT && nextSrc != PTT || !remapping()) {
            return false;
        }
        return contains(PTT_OTHERS, id);
    }

    /** A press (down) or release of the stock next/previous key. */
    static void send(int model, boolean down) {
        try {
            if (model == END_CALL) {
                CallLog.end(down);
                return;
            }
            Object m = buttonModel(model);
            if (m == null) {
                log(new StringBuffer("  no button model ").append(model).toString());
                return;
            }
            Method k = m.getClass().getMethod(down ? "keyPressed" : "keyReleased",
                    new Class[] {Integer.TYPE, Integer.TYPE});
            k.invoke(m, new Object[] {new Integer(0), new Integer(0)});
        } catch (Throwable t) {
            note("send failed: ", t);
        }
    }

    /* ---- wrapping ------------------------------------------------------- */

    private static void wrap(int id, boolean report) {
        try {
            Object m = buttonModel(id);
            if (m == null) {
                if (report) log(new StringBuffer("model ").append(id).append(": none").toString());
                return;
            }
            // A BufferedButtonModel keeps the listener in the ButtonModel it
            // wraps (field buttonModel); its setButtonListener passes it there.
            Object holder = m;
            Field f = field(holder.getClass(), "buttonListener");
            if (f == null) {
                Field inner = field(m.getClass(), "buttonModel");
                holder = inner == null ? null : inner.get(m);
                f = holder == null ? null : field(holder.getClass(), "buttonListener");
            }
            if (f == null) {
                if (report) log(new StringBuffer("model ").append(id).append(": no buttonListener field in ")
                        .append(m.getClass().getName()).toString());
                return;
            }
            Object current = f.get(holder);
            if (current instanceof KeyTap) {
                if (id == PTT) voiceTap = (KeyTap) current;
                return;
            }
            KeyTap tap = new KeyTap(id, current);
            if (id == PTT) voiceTap = tap;
            Method set = m.getClass().getMethod("setButtonListener",
                    new Class[] {Class.forName("de.audi.atip.hmi.model.ButtonListener")});
            set.invoke(m, new Object[] {tap});
            log(new StringBuffer(96).append("model ").append(id).append(": listening (stock listener ")
                    .append(current == null ? "none" : current.getClass().getName()).append(')').toString());
        } catch (Throwable t) {
            if (report) note(new StringBuffer("model ").append(id).append(": ").toString(), t);
        }
    }

    private static Field field(Class c, String name) {
        for (; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException e) {
                // try the superclass
            }
        }
        return null;
    }

    private static Object buttonModel(int id) throws Exception {
        Object h = hmi();
        if (h == null) {
            return null;
        }
        return Class.forName("de.audi.atip.hmi.IHMIServiceApp")
                .getMethod("getButtonModel", new Class[] {Integer.TYPE})
                .invoke(h, new Object[] {new Integer(id)});
    }

    private static Object hmi() throws Exception {
        if (hmi == null) {
            Object fw = Class.forName("de.audi.tghu.navi.app.Navigation")
                    .getMethod("getFramework", new Class[0]).invoke(null, new Object[0]);
            if (fw == null) {
                return null;
            }
            hmi = Class.forName("de.audi.atip.base.IFrameworkAccess")
                    .getMethod("getHmiServiceApp", new Class[0]).invoke(fw, new Object[0]);
        }
        return hmi;
    }

    /* ---- settings ------------------------------------------------------- */

    /* Reads the settings when the file changed. True when something did. */
    private static boolean reload() {
        File f = new File(CONF);
        long stamp = f.exists() ? f.lastModified() ^ f.length() : 0;
        if (stamp == confStamp) {
            return false;
        }
        confStamp = stamp;
        // Off by default (opt-in until a second car of the train confirms
        // it): only CLUSTERMAP_WHEEL_KEYS=remap or log turns it on.
        int newMode = OFF_MODE, next = DEFAULT_NEXT, prev = DEFAULT_PREV;
        boolean haveMode = false, haveNext = false, havePrev = false;
        boolean dNext = true, dPrev = true, haveDNext = false, haveDPrev = false;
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
                    // The first active line of each key counts, as for the hook.
                    if (!haveMode && line.startsWith("CLUSTERMAP_WHEEL_KEYS=")) {
                        haveMode = true;
                        String v = line.substring(22).trim();
                        newMode = v.equals("remap") ? REMAP_MODE : v.equals("log") ? LOG_MODE : OFF_MODE;
                    } else if (!haveNext && line.startsWith("CLUSTERMAP_WHEEL_KEYS_NEXT=")) {
                        haveNext = true;
                        next = number(line.substring(27), DEFAULT_NEXT);
                    } else if (!havePrev && line.startsWith("CLUSTERMAP_WHEEL_KEYS_PREV=")) {
                        havePrev = true;
                        prev = number(line.substring(27), DEFAULT_PREV);
                    } else if (!haveDNext && line.startsWith("CLUSTERMAP_WHEEL_KEYS_DOUBLE_NEXT=")) {
                        haveDNext = true;
                        dNext = !line.substring(34).trim().equals("0");
                    } else if (!haveDPrev && line.startsWith("CLUSTERMAP_WHEEL_KEYS_DOUBLE_PREV=")) {
                        haveDPrev = true;
                        dPrev = !line.substring(34).trim().equals("0");
                    }
                }
            }
        } catch (Throwable t) {
            note("settings unreadable, keys as stock: ", t);
            newMode = OFF_MODE;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
        boolean changed = newMode != mode || next != nextSrc || prev != prevSrc
                || dNext != doubleNext || dPrev != doublePrev;
        nextSrc = next;
        prevSrc = prev;
        doubleNext = dNext;
        doublePrev = dPrev;
        mode = newMode;
        if (changed) {
            log(new StringBuffer(96).append("wheel keys (mib-cluster-map): ")
                    .append(newMode == REMAP_MODE ? "remap" : newMode == LOG_MODE ? "log only" : "off")
                    .append(", next=").append(next == 0 ? "stock" : String.valueOf(next))
                    .append(" prev=").append(prev == 0 ? "stock" : String.valueOf(prev))
                    .append(", double tap stock: next ").append(dNext ? "on" : "off")
                    .append(", prev ").append(dPrev ? "on" : "off").toString());
        }
        return changed;
    }

    private static int number(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable t) {
            return fallback;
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
            out = new FileOutputStream(LOG, f.length() < LOG_MAX);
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
