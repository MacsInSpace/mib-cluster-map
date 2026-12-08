package local.clustermap;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Method;

/**
 * mib-cluster-map: holding the console CAR key raises or lowers the car (the
 * air suspension's lift mode), on the AU57x K3663 (MU1425).
 *
 * Nothing new is sent to the car: after the key has been down for the hold
 * time, button model 60122 gets a press, exactly as from the Car menu's own
 * button. Its stock listener (de.audi.tghu.car.charisma.AirSuspensionProcessor)
 * acts only while model 60036 (lift mode availability) is 0, and then asks for
 * the opposite of the state in model 60121. This class checks 60036 first as
 * well, so an unavailable function is logged instead of silently ignored. The
 * limits (speed and so on) are the suspension control unit's, as from the menu.
 *
 * In lift mode a CAR press is held back until it is released or held long
 * enough: a shorter press then reaches stock (press and release together, so
 * the Car menu opens as usual); a hold never does, so the screen stays as it
 * was. In log mode and when off, every key reaches stock at once.
 *
 * Settings: the unit's gal_dualscreen.conf, read again when it changes.
 *   CLUSTERMAP_CAR_KEY=lift   hold CAR to raise / lower
 *   CLUSTERMAP_CAR_KEY=log    the same detection, only logged: nothing is
 *       sent; every press, its length and models 60036 / 60121 are noted
 *   0, no line (the default) or no settings file: nothing is installed. Once
 *       installed, the filter stays until the next boot but only passes jobs
 *       on while off.
 *   CLUSTERMAP_CAR_KEY_HOLD_MS=<800..5000>   default 1500
 *   CLUSTERMAP_CAR_KEY_FLASH=0|1   default 1: in lift mode, the CAR key's
 *       light blinks while the car changes height: CAR on and off every
 *       0.5 s through the stock keyboard handler's own key panel
 *       (KbdHandler.dsiKeyPanel), with the on / off values the handler
 *       uses; the console ignored the panel's flashing modes on the car.
 *       The car is moving while the Car menu's lift animation runs (model
 *       60107 = 1, set by AirSuspensionProcessor on each lift-mode change
 *       and cleared when the car is done, 15 / 30 s at most), or while the
 *       level display blinks (model 60508's hints, 0xC0000000). The light
 *       goes back to on or off as the handler has it once that ends; also
 *       after 5 s if the car never showed it moving, and after 60 s.
 *   CLUSTERMAP_CAR_KEY_POPUP=0|1   default 1: in lift mode, a small two-line
 *       banner at the bottom of the MMI says "Raising car" / "Lowering car"
 *       for 3 s, over whatever is on screen. This is the system app's own
 *       partial pop-up 67 (the SiriusXM game alert, which shows system label
 *       models 371 and 372 and is never used in Europe); the labels' earlier
 *       texts are put back when it is removed.
 * touch /tmp/clustermap-carkey-off: CAR as stock until the next boot.
 * Log: /tmp/clustermap-carkey.log, at most 128 KiB.
 *
 * Threads: this class's own thread reads the settings, the key times and
 * model values, and decides. The lift button's press and the banner are done
 * on the HMI's thread (Hmi.post), which owns the models and pop-ups. While
 * the CAR key is off, the thread looks again every 2 s (the settings' own
 * pace), not every 250 ms.
 *
 * Stock classes are reached by reflection, except the three types the filter
 * has to name (IJobFilter, Job, KeyEvent), which are compiled against stubs
 * and never packaged. Java 1.2 class library and language.
 */
public final class CarKey implements Runnable, HmiJob {
    static final int OFF_MODE = 0, LOG_MODE = 1, LIFT_MODE = 2;

    /* The firmware has two CAR codes (KeyEvent.KEY_CAR, KEY_CAR_TRAFFIC); no log
     * shows yet which one this console sends, so both count and the log says which. */
    static final int KEY_CAR = 7, KEY_CAR_TRAFFIC = 27;
    private static final int LIFT_AVAILABLE = 60036; // 0: available
    private static final int LIFT_STATE = 60121;     // 1: raised
    private static final int LIFT_BUTTON = 60122;
    /* The system app's two-line partial pop-up, its labels, the terminal. */
    private static final int TOAST = 67, TOAST_LINE1 = 371, TOAST_LINE2 = 372, TERMINAL = 0;
    private static final long POPUP_MS = 3000L;
    static final long DEFAULT_HOLD_MS = 1500L, MIN_HOLD_MS = 800L, MAX_HOLD_MS = 5000L;
    /* The state is logged again this long after a hold, to show the answer. */
    private static final long AFTER_MS = 3000L;

    /* The properties are for tests only. */
    private static final String CONF = System.getProperty("clustermap.carkey.conf",
            "/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf");
    static final String OFF = "/tmp/clustermap-carkey-off";
    private static final String LOG = System.getProperty("clustermap.carkey.log",
            "/tmp/clustermap-carkey.log");
    private static final int LOG_MAX = 131072;
    private static final String KEY = "CLUSTERMAP_CAR_KEY=";
    private static final String HOLD_KEY = "CLUSTERMAP_CAR_KEY_HOLD_MS=";
    private static final String POPUP_KEY = "CLUSTERMAP_CAR_KEY_POPUP=";
    private static final String FLASH_KEY = "CLUSTERMAP_CAR_KEY_FLASH=";

    private static final Object LOCK = new Object();
    private static Thread worker;

    /* Read by the filter on the HMI's posting threads. */
    static volatile boolean recording;
    static volatile int mode = OFF_MODE;
    static volatile long holdMs = DEFAULT_HOLD_MS;
    static volatile boolean popupOn = true;
    static volatile boolean flashOn = true;

    /* The key, guarded by WAKE: down since downAt (0: up); handled once the
     * hold has fired; releasedMs is a finished press waiting to be logged. */
    private static final Object WAKE = new Object();
    private static long downAt;
    private static boolean handled;
    private static long releasedMs = -1;
    private static int downCode;
    private static boolean changed;

    private static long confStamp = -1;
    private static CarKeyFilter filter;
    private static Object hmiApp, hmiService;
    private static long afterAt;
    /* The banner we put up: removed at popupUntil (0: none up), then the
     * labels get their old texts back. Worker thread only. */
    private static volatile long popupUntil;
    private static String oldLine1, oldLine2;      // HMI thread only
    /* The banner's lines for the next job (set before it is posted). */
    private static volatile String nextLine1, nextLine2;
    private static boolean fallbackNoted;

    /* Jobs for the HMI thread (hmiRun). */
    private static final int JOB_LIFT = 1, JOB_BANNER = 2, JOB_BANNER_DOWN = 3, JOB_FLASH = 4,
            JOB_FLASH_END = 5, JOB_FLASH_DARK = 6;

    /* The CAR light: flashing since flashSince (0: not flashing); moving is
     * whether the car has shown it is changing height since then. */
    private static final int LEVEL_DISPLAY = 60508, BLINK_HINTS = 0xC0000000, LIFT_ANIMATION = 60107;
    /* The console ignores the panel's own flashing modes (car-tested): we
     * switch CAR on and off ourselves, every BLINK_MS. */
    private static final long BLINK_MS = 500L;
    private static long flashToggleAt;
    private static boolean flashLit;
    private static final long NO_MOVE_MS = 5000L, FLASH_MAX_MS = 60000L;
    /* The key panel's modes (org.dsi.ifc.keypanel Constants), its keyboard. */
    private static final int PANEL_OFF = 0, PANEL_ON = 1, PANEL_KBD = 1;
    private static long flashSince;
    private static boolean flashSawMoving, flashLastMoving;
    /* While off: how often the thread looks again (the settings are re-read
     * every 2 s anyway). */
    private static final long IDLE_MS = 2000L;

    private CarKey() {
    }

    /** From the wheel-zoom timer's constructor; only the first call counts. */
    public static void start() {
        try {
            synchronized (LOCK) {
                if (worker != null) {
                    return;
                }
                worker = new Thread(new CarKey(), "ClusterMapCarKey");
                worker.setDaemon(true);
                worker.start();
            }
        } catch (Throwable t) {
            note("start failed: ", t);
        }
    }

    public void run() {
        try {
            Thread.sleep(Long.parseLong(System.getProperty("clustermap.carkey.delay", "20000")));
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
                int code;
                boolean held = false;
                synchronized (WAKE) {
                    if (!recording) {
                        downAt = 0;
                        releasedMs = -1;
                        afterAt = 0;
                    }
                    released = releasedMs;
                    code = downCode;
                    releasedMs = -1;
                    if (downAt != 0 && !handled && System.currentTimeMillis() - downAt >= holdMs) {
                        handled = true;
                        held = true;
                    }
                    changed = false;
                }
                if (released >= 0) {
                    log(new StringBuffer(48).append("CAR (key ").append(code).append(") released after ").append(released)
                            .append(" ms").toString());
                }
                if (held) {
                    hold();
                }
                if (afterAt != 0 && System.currentTimeMillis() >= afterAt) {
                    afterAt = 0;
                    log(new StringBuffer("3 s later: ").append(state()).toString());
                }
                if (popupUntil != 0 && System.currentTimeMillis() >= popupUntil) {
                    popupUntil = 0;
                    onHmi(JOB_BANNER_DOWN);
                }
                if (flashSince != 0) {
                    watchFlash();
                }
                synchronized (WAKE) {
                    if (!changed) {
                        long wait = recording || popupUntil != 0 || flashSince != 0 ? 250L : IDLE_MS;
                        if (downAt != 0 && !handled) {
                            wait = Math.max(10L, Math.min(wait, downAt + holdMs - System.currentTimeMillis()));
                        }
                        if (popupUntil != 0) {
                            wait = Math.max(10L, Math.min(wait, popupUntil - System.currentTimeMillis()));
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

    /** From the filter: CAR went down or up. Must not throw or block. On a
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
                downCode = code;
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

    /** For the filter: hold back CAR presses (lift mode only). */
    static boolean holdingBack() {
        return recording && mode == LIFT_MODE;
    }

    /* CAR has been down for the hold time. */
    private static void hold() {
        try {
            int available = choice(LIFT_AVAILABLE);
            log(new StringBuffer(160).append("CAR (key ").append(downCode).append(") held ").append(holdMs).append(" ms: ").append(state())
                    .toString());
            if (mode != LIFT_MODE) {
                log("log only: nothing sent");
            } else if (available != 0) {
                log(new StringBuffer(64).append("lift mode not available (60036 = ").append(available)
                        .append("): nothing sent").toString());
                nextLine1 = "Car lift not available";
                nextLine2 = "";
                onHmi(JOB_BANNER);
            } else if (stillWanted()) {
                int raised = choice(LIFT_STATE);
                // Line 2 is a short row that clips descenders (g, p, y): none here.
                nextLine1 = raised == 1 ? "Lowering car" : "Raising car";
                nextLine2 = raised == 1 ? "Hold CAR to raise" : "Hold CAR to lower";
                onHmi(JOB_LIFT);
                if (flashOn) {
                    flashSince = System.currentTimeMillis();
                    flashSawMoving = flashLastMoving = false;
                    flashLit = true;
                    flashToggleAt = flashSince + BLINK_MS;
                    log("CAR light: blinking");
                    onHmi(JOB_FLASH);
                }
            }
            afterAt = System.currentTimeMillis() + AFTER_MS;
        } catch (Throwable t) {
            note("hold failed: ", t);
        }
    }

    /* The kill file may have appeared since the last round. */
    private static boolean stillWanted() {
        return !new File(OFF).exists();
    }

    private static String state() {
        try {
            return new StringBuffer(96).append("screen ").append(screen())
                    .append(", 60036 (lift available: 0) = ").append(choice(LIFT_AVAILABLE))
                    .append(", 60121 (raised: 1) = ").append(choice(LIFT_STATE)).toString();
        } catch (Throwable t) {
            return "state unreadable: ".concat(String.valueOf(t));
        }
    }

    /* Hands a job to the HMI thread; says once if that was not possible. */
    private static void onHmi(int job) {
        if (!Hmi.post(new CarKey(), job) && !fallbackNoted) {
            fallbackNoted = true;
            log("HMI thread not reached: changes made on this thread instead");
        }
    }

    /** On the HMI thread (Hmi): the press and the banner. Never throws. */
    public void hmiRun(int job) {
        try {
            if (job == JOB_LIFT) {
                if (press()) {
                    popup(nextLine1, nextLine2);
                }
            } else if (job == JOB_BANNER) {
                popup(nextLine1, nextLine2);
            } else if (job == JOB_BANNER_DOWN) {
                popupDown();
            } else if (job == JOB_FLASH) {
                light(PANEL_ON, null);
            } else if (job == JOB_FLASH_DARK) {
                light(PANEL_OFF, null);
            } else if (job == JOB_FLASH_END) {
                light(-1, "back to stock");
            }
        } catch (Throwable t) {
            note("HMI job failed: ", t);
        }
    }

    /* ---- the CAR light ---------------------------------------------------- */

    /* Worker thread: ends the flashing once the car has stopped moving (or
     * never started), at the latest after FLASH_MAX_MS, or when switched off. */
    private static void watchFlash() {
        long now = System.currentTimeMillis(), since = now - flashSince;
        boolean moving = false;
        try {
            // The Car menu's own lift animation (1 from the lift-mode change
            // until the car is done, 15 / 30 s at most), or its level display.
            moving = choice(LIFT_ANIMATION) == 1 || (hints(LEVEL_DISPLAY) & BLINK_HINTS) != 0;
        } catch (Throwable t) {
            // unreadable: the time limits below still end it
        }
        if (moving != flashLastMoving) {
            flashLastMoving = moving;
            log(new StringBuffer(64).append(moving ? "car moving" : "car stopped").append(" after ")
                    .append(since).append(" ms (60107 / 60508)").toString());
        }
        if (moving) {
            flashSawMoving = true;
        }
        String why = !recording || !flashOn || mode != LIFT_MODE ? "switched off"
                : flashSawMoving && !moving ? "car stopped"
                : !flashSawMoving && since > NO_MOVE_MS ? "no movement shown in 5 s"
                : since > FLASH_MAX_MS ? "60 s limit" : null;
        if (why != null) {
            flashSince = 0;
            log(new StringBuffer(64).append("CAR light: flashing ends (").append(why).append(") after ")
                    .append(since).append(" ms").toString());
            onHmi(JOB_FLASH_END);
        } else if (now >= flashToggleAt) {
            flashLit = !flashLit;
            flashToggleAt = now + BLINK_MS;
            onHmi(flashLit ? JOB_FLASH : JOB_FLASH_DARK);
        }
    }

    /* HMI thread: CAR on or off (one blink step), or with m < 0 back to the
     * handler's own on / off, logged with why. */
    private static void light(int m, String why) {
        try {
            Object fw = framework();
            Object kbd = fw == null ? null : Class.forName("de.audi.atip.base.IFrameworkAccess")
                    .getMethod("getKbdService", new Class[0]).invoke(fw, new Object[0]);
            java.lang.reflect.Field f = kbd == null ? null : field(kbd.getClass(), "dsiKeyPanel");
            Object panel = f == null ? null : f.get(kbd);
            if (panel == null) {
                log("CAR light: no key panel, left as it is");
                return;
            }
            int dsi = ((Integer) Class.forName("de.audi.tghu.fwkbd.KeyMap")
                    .getMethod("hkCode2DSIEvent", new Class[] {Integer.TYPE})
                    .invoke(null, new Object[] {new Integer(KEY_CAR)})).intValue();
            int active = ((Integer) Class.forName("de.audi.atip.hmi.KbdService")
                    .getMethod("getActiveHK", new Class[0]).invoke(kbd, new Object[0])).intValue();
            if (m < 0) {
                m = active == KEY_CAR ? PANEL_ON : PANEL_OFF;
            }
            Class.forName("org.dsi.ifc.keypanel.DSIKeyPanel")
                    .getMethod("setIllumination", new Class[] {Integer.TYPE, Integer.TYPE, Integer.TYPE})
                    .invoke(panel, new Object[] {new Integer(PANEL_KBD), new Integer(dsi), new Integer(m)});
            if (why != null) {
                log(new StringBuffer(64).append("CAR light ").append(m == PANEL_ON ? "on" : "off").append(", ")
                        .append(why).append(" (panel key ").append(dsi).append(", lit key ").append(active)
                        .append(')').toString());
            }
        } catch (Throwable t) {
            note("CAR light failed: ", t);
        }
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

    private static int hints(int id) throws Exception {
        Object m = model(id);
        if (m == null) {
            return 0;
        }
        return ((Integer) Class.forName("de.audi.atip.hmi.modelaccess.ChoiceModelApp")
                .getMethod("getHints", new Class[0]).invoke(m, new Object[0])).intValue();
    }

    /* The Car menu button's press, through the stock ButtonModel. */
    private static boolean press() throws Exception {
        Object h = app();
        Object m = h == null ? null : Class.forName("de.audi.atip.hmi.IHMIServiceApp")
                .getMethod("getButtonModel", new Class[] {Integer.TYPE})
                .invoke(h, new Object[] {new Integer(LIFT_BUTTON)});
        if (m == null) {
            log("no button model 60122: nothing sent");
            return false;
        }
        // keyPressed is the model class's, not ButtonModelApp's (as WheelKeys).
        Method k = m.getClass().getMethod("keyPressed", new Class[] {Integer.TYPE, Integer.TYPE});
        k.invoke(m, new Object[] {new Integer(0), new Integer(0)});
        log("lift button 60122 pressed");
        return true;
    }

    /* ---- the pop-up ------------------------------------------------------ */

    /* Shows the two lines in the banner for POPUP_MS. Never throws. */
    private static void popup(String line1, String line2) {
        if (!popupOn) {
            return;
        }
        try {
            Object s = service();
            Object a = sysModel(TOAST_LINE1), b = sysModel(TOAST_LINE2);
            Class lc = Class.forName("de.audi.atip.hmi.modelaccess.LabelModelApp");
            if (s == null || a == null || b == null || !lc.isInstance(a) || !lc.isInstance(b)) {
                log("pop-up: no label models 371 / 372, none shown");
                return;
            }
            if (popupUntil == 0) {
                oldLine1 = text(lc, a);
                oldLine2 = text(lc, b);
            }
            setText(lc, a, line1);
            setText(lc, b, line2);
            Class.forName("de.audi.atip.hmi.HMIService")
                    .getMethod("showPartialPopup", new Class[] {Integer.TYPE, Integer.TYPE})
                    .invoke(s, new Object[] {new Integer(TERMINAL), new Integer(TOAST)});
            popupUntil = System.currentTimeMillis() + POPUP_MS;
            log(new StringBuffer(64).append("pop-up shown: \"").append(line1).append("\" / \"").append(line2)
                    .append('"').toString());
        } catch (Throwable t) {
            note("pop-up failed: ", t);
        }
    }

    /* Removes the banner and puts the labels' texts back. */
    private static void popupDown() {
        try {
            Object s = service();
            if (s != null) {
                Class.forName("de.audi.atip.hmi.HMIService")
                        .getMethod("removePartialPopup", new Class[] {Integer.TYPE, Integer.TYPE})
                        .invoke(s, new Object[] {new Integer(TERMINAL), new Integer(TOAST)});
            }
            Class lc = Class.forName("de.audi.atip.hmi.modelaccess.LabelModelApp");
            Object a = sysModel(TOAST_LINE1), b = sysModel(TOAST_LINE2);
            if (a != null && lc.isInstance(a)) {
                setText(lc, a, oldLine1 == null ? "" : oldLine1);
            }
            if (b != null && lc.isInstance(b)) {
                setText(lc, b, oldLine2 == null ? "" : oldLine2);
            }
            log("pop-up removed");
        } catch (Throwable t) {
            note("pop-up removal failed: ", t);
        } finally {
            oldLine1 = oldLine2 = null;
        }
    }

    /* A system model, as the tuner reaches the banner's labels. */
    private static Object sysModel(int id) throws Exception {
        Object fw = framework();
        Object sys = fw == null ? null : Class.forName("de.audi.atip.base.IFrameworkAccess")
                .getMethod("getSysApp", new Class[0]).invoke(fw, new Object[0]);
        return sys == null ? null : Class.forName("de.audi.atip.sysapp.ISysApp")
                .getMethod("getSystemModel", new Class[] {Integer.TYPE})
                .invoke(sys, new Object[] {new Integer(id)});
    }

    private static String text(Class lc, Object label) throws Exception {
        return (String) lc.getMethod("getText", new Class[0]).invoke(label, new Object[0]);
    }

    private static void setText(Class lc, Object label, String t) throws Exception {
        lc.getMethod("setText", new Class[] {Class.forName("java.lang.String")}).invoke(label, new Object[] {t});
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

    /* A system choice model, and its value (-1 when there is none). */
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
            CarKeyFilter f = new CarKeyFilter();
            Method add = Class.forName("de.audi.atip.hmi.event.EventDispatcherAdmin")
                    .getMethod("addEventFilter",
                            new Class[] {Class.forName("de.esolutions.fw.util.commons.job.IJobFilter")});
            add.invoke(admin, new Object[] {f});
            filter = f;
            log(new StringBuffer("CAR key (mib-cluster-map): filter installed, ").append(state()).toString());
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
        // Off unless a line asks for it: this one moves the car.
        int newMode = OFF_MODE;
        long newHold = DEFAULT_HOLD_MS;
        boolean haveMode = false, haveHold = false, havePopup = false, newPopup = true;
        boolean haveFlash = false, newFlash = true;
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
                        newMode = v.equals("lift") ? LIFT_MODE : v.equals("log") ? LOG_MODE : OFF_MODE;
                    } else if (!haveFlash && line.startsWith(FLASH_KEY)) {
                        haveFlash = true;
                        newFlash = !line.substring(FLASH_KEY.length()).trim().equals("0");
                    } else if (!havePopup && line.startsWith(POPUP_KEY)) {
                        havePopup = true;
                        newPopup = !line.substring(POPUP_KEY.length()).trim().equals("0");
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
            note("settings unreadable, CAR key off: ", t);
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
        if (newFlash != flashOn) {
            flashOn = newFlash;
            log(newFlash ? "CAR light flashing: on" : "CAR light flashing: off");
        }
        if (newPopup != popupOn) {
            popupOn = newPopup;
            log(newPopup ? "CAR key pop-up: on" : "CAR key pop-up: off");
        }
        if (newMode != mode) {
            mode = newMode;
            log(newMode == OFF_MODE ? "CAR key: off" : new StringBuffer(64)
                    .append(newMode == LIFT_MODE ? "CAR key: raise / lower after holding "
                            : "CAR key: log only, hold ").append(newHold).append(" ms").toString());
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
