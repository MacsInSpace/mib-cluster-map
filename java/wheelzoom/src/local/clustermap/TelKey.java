package local.clustermap;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Method;

/**
 * mib-cluster-map: the console TEL key opens the smartphone interface
 * (CarPlay or Android Auto) while a phone is projecting, on the AU57x K3663
 * (MU1425). Stock TEL then only shows a note ("iPhone is in CarPlay mode",
 * screen 30361) or the Bluetooth phone app. See research/tel-key-smartphone.md.
 *
 * Car log (run 7): TEL is key 4, hard, source 1; the smartphone screen is
 * 240000; model 1126 stays at 1 while TEL leaves CarPlay, so it is a toggle:
 * the stock ScreenChange flips it (v == 0 ? 1 : 0) whenever the phone takes
 * the screen, and SystemSMMInitMediators turns any change of it into system
 * event 1903 (SWITCH_TO_TERMINAL_MODE), which enters the smartphone state.
 *
 * smartphone mode: a TEL press while 1122 is not 0 and the screen is not
 * already 240000 is held back (press and release), and on its release this
 * thread flips 1126 the same way. TEL on the smartphone screen, TEL with no
 * phone and every other key go to stock. If the smartphone screen is not up
 * 2 s after the flip, that is logged and nothing else is done.
 *
 * Key LEDs: only one console hard key is lit at a time. Each app's state
 * machine lights its own key on entry (KbdService.setHKIlluminationExclusive
 * (terminal, key, on): the old key off, the new one on), but the terminal
 * mode state machine never does, so CarPlay keeps the previous app's LED. When
 * the smartphone screen comes up after our flip, TEL (key 4) is lit the same
 * way, as the phone app does; with CLUSTERMAP_TEL_KEY_LED=any also when it
 * comes up by any other route (MENU, the phone taking the screen).
 *
 * How: one TelKeyFilter is put at the head of the HMI event queue's filter
 * chain, through the stock HMIService.getEventDispatcherAdmin()
 * .addEventFilter (the stock HMIEventQueue chains its own filters the same
 * way). The filter notes each KeyEvent in a small ring buffer and hands
 * every job on, except a held-back TEL press and its release. This thread writes the notes to the log, and also logs
 * every change of the HMI screen id and of the system models 1122
 * (ACTIVE_SMARTPHONE_DEVICE_CHOICE: 0 none, 1 CarPlay, 2 Android Auto) and
 * 1126 (SWITCH_TO_TERMINAL_MODE_CHOICE), so the log shows which screen a key
 * opened.
 *
 * Settings: the unit's gal_dualscreen.conf, read again when it changes.
 *   CLUSTERMAP_TEL_KEY=smartphone   TEL as above, and everything is logged.
 *   CLUSTERMAP_TEL_KEY=log   install the filter and log only; TEL as stock.
 *   0, no line (the default) or anything else: nothing is installed. Once
 *       installed, the filter stays until the next boot but only passes
 *       jobs on while off.
 *   CLUSTERMAP_TEL_KEY_LED=0|1|any   with smartphone: any (also with no
 *       line) lights TEL whenever the smartphone screen comes up, 1 only
 *       after a TEL redirect, 0 leaves the LEDs stock.
 *   CLUSTERMAP_TEL_KEY_PLAY=1   with smartphone and CLUSTERMAP_CALL_LOG=1:
 *       when TEL brings up CarPlay and its music is not playing, CarPlay's
 *       PLAY key is sent (CallLog.play), so the music starts. Off by default.
 * touch /tmp/clustermap-telkey-off: TEL as stock and no log until the next
 * boot.
 * Log: /tmp/clustermap-telkey.log, at most 128 KiB.
 *
 * Threads: this class's own thread reads the settings, the screen and the
 * models, and decides; the flip of 1126 and the TEL light are done on the
 * HMI's thread (Hmi.post), which owns the models. While the TEL key is off,
 * the thread looks again every 2 s (the settings' own pace), not every 250 ms.
 *
 * Stock classes are reached by reflection, except the three types the filter
 * has to name (IJobFilter, Job, KeyEvent), which are compiled against stubs
 * and never packaged. Java 1.2 class library and language.
 */
public final class TelKey implements Runnable, HmiJob {
    static final int OFF_MODE = 0, LOG_MODE = 1, SMARTPHONE_MODE = 2;

    static final int KEY_TEL = 4;
    private static final int SMARTPHONE_SCREEN = 240000;
    private static final long SCREEN_WAIT_MS = 2000L;

    private static final int ACTIVE_SMARTPHONE = 1122;
    private static final int SWITCH_TO_TERMINAL_MODE = 1126;

    /* The properties are for tests only. */
    private static final String CONF = System.getProperty("clustermap.telkey.conf",
            "/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf");
    static final String OFF = "/tmp/clustermap-telkey-off";
    private static final String LOG = System.getProperty("clustermap.telkey.log",
            "/tmp/clustermap-telkey.log");
    private static final int LOG_MAX = 131072;
    private static final String KEY = "CLUSTERMAP_TEL_KEY=";
    private static final String LED_KEY = "CLUSTERMAP_TEL_KEY_LED=";
    static final int LED_OFF = 0, LED_REDIRECT = 1, LED_ANY = 2;
    static volatile int ledMode = LED_ANY;
    private static final String PLAY_KEY = "CLUSTERMAP_TEL_KEY_PLAY=";
    static volatile boolean playOnTel;

    private static final Object LOCK = new Object();
    private static Thread worker;

    /* Read by the filter on the HMI's posting threads. */
    static volatile boolean recording;
    /* smartphone mode on and the filter installed: TEL may be held back. */
    static volatile boolean redirect;
    /* A held-back TEL was released: flip 1126 (set by the filter). */
    private static volatile boolean flipWanted;
    private static final Object WAKE = new Object();
    private static volatile long flippedAt;
    /* Jobs for the HMI thread (hmiRun), and the light's reason for the log. */
    private static final int JOB_FLIP = 1, JOB_LIGHT = 2;
    private static volatile String nextWhy;
    private static boolean fallbackNoted;
    /* While off: how often the thread looks again. */
    private static final long IDLE_MS = 2000L, RELOAD_MS = 2000L;
    static volatile int mode = OFF_MODE;

    /* Ring buffer of key notes, filled by the filter, emptied by run(). */
    private static final int RING = 64;
    private static final String[] ring = new String[RING];
    private static int head, count, dropped;

    private static long confStamp = -1;
    private static TelKeyFilter filter;
    private static Object hmiApp, hmiService;
    /* Read by the filter too: as of the last round (at most 250 ms old). */
    private static volatile int lastScreen = Integer.MIN_VALUE;
    private static volatile int lastPhone = Integer.MIN_VALUE;
    private static int lastSwitch = Integer.MIN_VALUE;

    private TelKey() {
    }

    /** From the wheel-zoom timer's constructor; only the first call counts. */
    public static void start() {
        try {
            synchronized (LOCK) {
                if (worker != null) {
                    return;
                }
                worker = new Thread(new TelKey(), "ClusterMapTelKey");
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
            Thread.sleep(Long.parseLong(System.getProperty("clustermap.telkey.delay", "20000")));
        } catch (Throwable ignored) {
        }
        long reloadAt = 0;
        while (true) {
            try {
                long now = System.currentTimeMillis();
                if (now >= reloadAt || now < reloadAt - RELOAD_MS) {
                    reload();
                    reloadAt = now + RELOAD_MS;
                }
                boolean on = mode != OFF_MODE && !new File(OFF).exists();
                if (on && filter == null) {
                    install();
                }
                recording = on && filter != null;
                redirect = recording && mode == SMARTPHONE_MODE;
                if (flipWanted) {
                    flipWanted = false;
                    if (redirect) {
                        flippedAt = System.currentTimeMillis();
                        onHmi(JOB_FLIP);
                    }
                }
                if (recording) {
                    watch();
                    flush();
                }
                synchronized (WAKE) {
                    if (!flipWanted) {
                        WAKE.wait(recording ? 250L : IDLE_MS);
                    }
                }
            } catch (Throwable t) {
                note("round failed: ", t);
                try {
                    Thread.sleep(10000L);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /* ---- from the filter ------------------------------------------------- */

    /** A key event went past; called on the posting thread, must not throw. */
    static void record(String line) {
        synchronized (ring) {
            if (count == RING) {
                dropped++;
                return;
            }
            ring[(head + count) % RING] = line;
            count++;
        }
    }

    /** True when a TEL press now goes to the smartphone screen instead. */
    static boolean takesTel() {
        int screen = lastScreen;
        return redirect && lastPhone > 0 && screen != Integer.MIN_VALUE && screen != SMARTPHONE_SCREEN;
    }

    /** A held-back TEL was released; wakes this thread to flip 1126. */
    static void wantFlip() {
        synchronized (WAKE) {
            flipWanted = true;
            WAKE.notifyAll();
        }
    }

    /* Flips 1126 as the stock ScreenChange does; the mediator turns the
     * change into event 1903 and the HMI enters the smartphone state. */
    private static void flip() {
        try {
            Object m = model(SWITCH_TO_TERMINAL_MODE);
            if (m == null) {
                log("TEL: no model 1126, nothing done");
                flippedAt = 0;
                return;
            }
            Class mc = Class.forName("de.audi.atip.hmi.modelaccess.ChoiceModelApp");
            int v = ((Integer) mc.getMethod("getValue", new Class[0]).invoke(m, new Object[0])).intValue();
            int to = v == 0 ? 1 : 0;
            mc.getMethod("setValue", new Class[] {Integer.TYPE}).invoke(m, new Object[] {new Integer(to)});
            log(new StringBuffer(64).append("TEL -> smartphone: 1126 ").append(v).append(" -> ").append(to)
                    .append(", screen was ").append(lastScreen).toString());
        } catch (Throwable t) {
            note("TEL: flipping 1126 failed: ", t);
            flippedAt = 0;
        }
    }

    /* Hands a job to the HMI thread; says once if that was not possible. */
    private static void onHmi(int job) {
        if (!Hmi.post(new TelKey(), job) && !fallbackNoted) {
            fallbackNoted = true;
            log("HMI thread not reached: changes made on this thread instead");
        }
    }

    /** On the HMI thread (Hmi): the flip and the light. Never throws. */
    public void hmiRun(int job) {
        try {
            if (job == JOB_FLIP) {
                flip();
            } else if (job == JOB_LIGHT) {
                lightTel(nextWhy);
            }
        } catch (Throwable t) {
            note("HMI job failed: ", t);
        }
    }

    /* Lights the TEL LED and switches the lit one off, as the phone app's
     * entry does (the terminal argument is not used by the stock handler). */
    private static void lightTel(String why) {
        try {
            Object fw = framework();
            if (fw == null) {
                return;
            }
            Object kbd = Class.forName("de.audi.atip.base.IFrameworkAccess")
                    .getMethod("getKbdService", new Class[0]).invoke(fw, new Object[0]);
            if (kbd == null) {
                log("TEL LED: no keyboard service");
                return;
            }
            Class kc = Class.forName("de.audi.atip.hmi.KbdService");
            int before = ((Integer) kc.getMethod("getActiveHK", new Class[0])
                    .invoke(kbd, new Object[0])).intValue();
            kc.getMethod("setHKIlluminationExclusive",
                    new Class[] {Integer.TYPE, Integer.TYPE, Boolean.TYPE})
                    .invoke(kbd, new Object[] {new Integer(0), new Integer(KEY_TEL), Boolean.TRUE});
            int after = ((Integer) kc.getMethod("getActiveHK", new Class[0])
                    .invoke(kbd, new Object[0])).intValue();
            log(new StringBuffer(80).append(after == KEY_TEL ? "TEL LED on (" : "TEL LED call made but not taken (")
                    .append(why).append("), lit key was ").append(before).append(", now ").append(after)
                    .toString());
        } catch (Throwable t) {
            note("TEL LED failed: ", t);
        }
    }

    private static void flush() {
        while (true) {
            String line;
            int lost;
            synchronized (ring) {
                if (count == 0) {
                    return;
                }
                line = ring[head];
                ring[head] = null;
                head = (head + 1) % RING;
                count--;
                lost = dropped;
                dropped = 0;
            }
            if (lost > 0) {
                log(new StringBuffer(40).append(lost).append(" key notes dropped (buffer full)").toString());
            }
            log(new StringBuffer(line.length() + 48).append(line)
                    .append(" | now: screen ").append(lastScreen)
                    .append(", 1122 = ").append(lastPhone).toString());
        }
    }

    /* ---- what the screen and models do ------------------------------------ */

    private static void watch() {
        try {
            Object s = service();
            if (s != null) {
                int id = ((Integer) Class.forName("de.audi.atip.hmi.HMIService")
                        .getMethod("getCurrentScreenID", new Class[0])
                        .invoke(s, new Object[0])).intValue();
                boolean cameUp = id == SMARTPHONE_SCREEN && lastScreen != SMARTPHONE_SCREEN;
                if (id != lastScreen) {
                    log(new StringBuffer(48).append("screen ").append(lastScreen == Integer.MIN_VALUE
                            ? "?" : String.valueOf(lastScreen)).append(" -> ").append(id).toString());
                    lastScreen = id;
                }
                if (cameUp && flippedAt == 0 && redirect && ledMode == LED_ANY) {
                    nextWhy = "smartphone screen up by another route";
                    onHmi(JOB_LIGHT);
                }
                if (flippedAt != 0) {
                    long waited = System.currentTimeMillis() - flippedAt;
                    if (id == SMARTPHONE_SCREEN) {
                        log(new StringBuffer(48).append("TEL: smartphone screen up after ")
                                .append(waited).append(" ms").toString());
                        flippedAt = 0;
                        if (playOnTel && choice(ACTIVE_SMARTPHONE) == 1) {
                            try {
                                CallLog.play("TEL");
                            } catch (Throwable t) { // the light below still comes
                                note("TEL play failed: ", t);
                            }
                        }
                        if (ledMode != LED_OFF) {
                            nextWhy = "after the TEL redirect";
                            onHmi(JOB_LIGHT);
                        }
                    } else if (waited > SCREEN_WAIT_MS) {
                        log(new StringBuffer(64).append("TEL: no smartphone screen ").append(waited)
                                .append(" ms after the flip (screen ").append(id).append("), nothing more done")
                                .toString());
                        flippedAt = 0;
                    }
                }
            }
            int p = choice(ACTIVE_SMARTPHONE);
            if (p != lastPhone) {
                log(new StringBuffer(48).append("model 1122 (active smartphone: 1 CarPlay, 2 AA) -> ")
                        .append(p).toString());
                lastPhone = p;
            }
            int w = choice(SWITCH_TO_TERMINAL_MODE);
            if (w != lastSwitch) {
                log(new StringBuffer(48).append("model 1126 (switch to terminal mode) -> ").append(w).toString());
                lastSwitch = w;
            }
        } catch (Throwable t) {
            note("watch failed: ", t);
        }
    }

    /* The value of a system choice model, or -1 when there is none. */
    private static Object model(int id) throws Exception {
        Object h = app();
        if (h == null) {
            return null;
        }
        return Class.forName("de.audi.atip.hmi.IHMIServiceApp")
                .getMethod("getChoiceModel", new Class[] {Integer.TYPE})
                .invoke(h, new Object[] {new Integer(id)});
    }

    private static int choice(int id) throws Exception {
        Object m = model(id);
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
            TelKeyFilter f = new TelKeyFilter();
            Method add = Class.forName("de.audi.atip.hmi.event.EventDispatcherAdmin")
                    .getMethod("addEventFilter",
                            new Class[] {Class.forName("de.esolutions.fw.util.commons.job.IJobFilter")});
            add.invoke(admin, new Object[] {f});
            filter = f;
            log(new StringBuffer(96).append("TEL key (mib-cluster-map): filter installed in ")
                    .append(admin.getClass().getName()).append(", next filter ")
                    .append(f.getNext() == null ? "none" : f.getNext().getClass().getName()).toString());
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
        // With no line: off (opt-in until a second car of the train confirms
        // it); once on, TEL is lit whenever the phone's screen shows.
        int newMode = OFF_MODE, newLed = LED_ANY;
        boolean haveMode = false, haveLed = false, havePlay = false, newPlay = false;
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
                        newMode = v.equals("smartphone") ? SMARTPHONE_MODE : v.equals("log") ? LOG_MODE : OFF_MODE;
                    } else if (!haveLed && line.startsWith(LED_KEY)) {
                        haveLed = true;
                        String v = line.substring(LED_KEY.length()).trim();
                        newLed = v.equals("any") ? LED_ANY : v.equals("0") ? LED_OFF : LED_REDIRECT;
                    } else if (!havePlay && line.startsWith(PLAY_KEY)) {
                        havePlay = true;
                        newPlay = line.substring(PLAY_KEY.length()).trim().equals("1");
                    }
                }
            }
        } catch (Throwable t) {
            note("settings unreadable, TEL probe off: ", t);
            newMode = OFF_MODE;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
        if (newLed != ledMode) {
            ledMode = newLed;
            log(newLed == LED_ANY ? "TEL LED: lit whenever the smartphone screen comes up"
                    : newLed == LED_OFF ? "TEL LED: stock" : "TEL LED: lit after a TEL redirect");
        }
        if (newPlay != playOnTel) {
            playOnTel = newPlay;
            log(newPlay ? "TEL play: CarPlay's music started after a TEL switch" : "TEL play: off");
        }
        if (newMode != mode) {
            mode = newMode;
            log(newMode == SMARTPHONE_MODE ? "TEL key: smartphone (TEL opens CarPlay / Android Auto)"
                    : newMode == LOG_MODE ? "TEL key: log only" : "TEL key: off");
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
