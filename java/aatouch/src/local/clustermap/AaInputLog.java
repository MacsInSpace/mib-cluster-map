package local.clustermap;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.Enumeration;
import java.util.Hashtable;
import de.audi.atip.hmi.event.KeyEvent;
import org.dsi.ifc.generalvehiclestates.AirbagData;
import org.dsi.ifc.generalvehiclestates.TLOViewOptions;
import org.dsi.ifc.generalvehiclestates.TankInfo;
import org.dsi.ifc.global.CarViewOption;

/**
 * mib-cluster-map: log-only test for an Android Auto touchpad cursor and the
 * soft keys as a D-pad on the AU57x K3663 (upstream PR #334 is K3341-shaped:
 * its replacement TMVirtualButtonListener and DSIAndroidAuto2Proxy do not fit
 * this unit's lsd.jxe). It answers, without replacing any stock class:
 *
 *  1. which HMI events the four soft keys around the knob and the touchpad
 *     produce: a link of our own in the HMI event queue's filter chain (as
 *     CarKey's), which hands every job on unchanged. Key events are logged
 *     one by one; any other event kind is logged the first SAMPLE times
 *     (enough for a touchpad press, its moves and the release), then
 *     counted in a summary a minute;
 *  2. whether the Android Auto DSI service, and the terminal-mode context or
 *     day/night handler, can be found in the OSGi registry, so taps could go
 *     to the phone without the proxy replacement;
 *  3. the car's day/night design and standstill, from a listener of our own
 *     on the stock DSIGeneralVehicleStates (attributes 16 and 22; the same
 *     source stock NightDayModeHandler uses). All 26 methods are implemented;
 *  4. the touchpad's positions: touch events with their x, y and zone,
 *     finger moves (touch event 10912, only sent while the keypanel is in
 *     map panning, which the touchpad cursor AaTouch sets) one by one, the
 *     first MOVE_LINES, and a total per press; the touchpad's encoder steps
 *     (key 10403, codes 64/65) and the joystick event of a press with their
 *     direction.
 *
 * Nothing is sent and nothing on screen changes. The filter, once added,
 * stays until the next boot but notes nothing while the setting is off.
 *
 * Log: /tmp/clustermap-aainput.log, at most LOG_MAX; times in ms since the
 * log was switched on, a summary line a minute with the unit's clock.
 *
 * Settings: CLUSTERMAP_AA_INPUT_LOG=1 in gal_dualscreen.conf (off without
 * it), checked every 10 s.
 */
public final class AaInputLog implements Runnable,
        org.dsi.ifc.generalvehiclestates.DSIGeneralVehicleStatesListener {
    private static final String CONF = System.getProperty("clustermap.aainput.conf",
            "/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf");
    private static final String LOG = System.getProperty("clustermap.aainput.log",
            "/tmp/clustermap-aainput.log");
    private static final long LOG_MAX = 262144L;
    private static final long ROUND_MS = 10000L, SUMMARY_MS = 60000L, SUBSCRIBE_MS = 30000L;
    private static final int KEY_PRESSED = 10401, KEY_RELEASED = 10402, SAMPLE = 40, LINE_MAX = 300;
    private static final int ATTR_DAYNIGHT = 16, ATTR_STANDSTILL = 22;
    private static final int[] STATE_ATTRS = {ATTR_DAYNIGHT, ATTR_STANDSTILL};
    private static final String[] LOOKUPS = {
        "org.dsi.ifc.androidauto2.DSIAndroidAuto2",
        "de.audi.app.terminalmode.IContext",
        "de.audi.app.terminalmode.INightDayModeHandler",
    };
    private static final int MOVE_LINES = 1500;
    private static final int TOUCH_PRESSED = 10904, TOUCH_RELEASED = 10905, TOUCH_MOVED_REL = 10912;
    private static final int TOUCH_MOVED_ABS = 10911; // newer units: the finger's position
    private static final Object LOCK = new Object(), FILE = new Object(), WATCH = new Object();
    private static Thread worker;
    private static long t0;

    /* Read by the filter on HMI posting threads. */
    static volatile boolean recording;
    private static AaInputFilter filter;
    /* "class id" -> int[] {seen, since the last summary} */
    private static final Hashtable kinds = new Hashtable();
    private static int keysSinceSummary;
    private static volatile Object lastNoted;

    /* Finger moves: lines written, and the current press's totals (under WATCH). */
    private static int moveLines, pressMoves, pressX, pressY;

    private final String[] found = new String[LOOKUPS.length];
    private Object statesDsi;
    private long subscribedAt, summaryAt;
    private String lastNight;

    private AaInputLog() {
    }

    /** From the wheel-zoom timer's constructor; only the first call counts. */
    public static void start() {
        try {
            synchronized (LOCK) {
                if (worker != null) {
                    return;
                }
                worker = new Thread(new AaInputLog(), "ClusterMapAaInputLog");
                worker.setDaemon(true);
                worker.setPriority(Thread.MIN_PRIORITY);
                worker.start();
            }
        } catch (Throwable t) {
            log(cat("start failed: ", t));
        }
    }

    public void run() {
        try {
            Thread.sleep(Long.parseLong(System.getProperty("clustermap.aainput.delay", "20000")));
        } catch (Throwable ignored) {
        }
        while (true) {
            try {
                boolean on = on("CLUSTERMAP_AA_INPUT_LOG=1");
                if (on != recording) {
                    if (on && t0 == 0) {
                        t0 = System.currentTimeMillis();
                    }
                    recording = on;
                    log(on ? cat("android auto input log (mib-cluster-map): on, clock ", new java.util.Date())
                            : "android auto input log (mib-cluster-map): off");
                    summaryAt = System.currentTimeMillis();
                    if (!on) {
                        unsubscribe();
                    }
                }
                if (on) {
                    round();
                }
            } catch (Throwable t) {
                log(cat("round failed: ", t));
            }
            try {
                Thread.sleep(ROUND_MS);
            } catch (Throwable ignored) {
            }
        }
    }

    private void round() {
        long now = System.currentTimeMillis();
        if (filter == null) {
            install();
        }
        for (int i = 0; i < LOOKUPS.length; i++) {
            String s;
            try {
                Object o = service(LOOKUPS[i]);
                s = o == null ? "not registered" : cat("found, ", o.getClass().getName());
            } catch (Throwable t) {
                s = cat("lookup failed: ", t);
            }
            if (!s.equals(found[i])) {
                found[i] = s;
                log(new StringBuffer(128).append("osgi ").append(LOOKUPS[i]).append(": ").append(s).toString());
            }
        }
        String night = nightFromHandler();
        if (night != null && !night.equals(lastNight)) {
            lastNight = night;
            log(night);
        }
        if (now - subscribedAt >= SUBSCRIBE_MS) {
            subscribedAt = now;
            try {
                subscribe();
            } catch (Throwable t) {
                log(cat("vehicle states: subscribe failed: ", t));
            }
        }
        if (now - summaryAt >= SUMMARY_MS) {
            summaryAt = now;
            summary();
        }
    }

    /* The terminal-mode handler's own value, if the registry has it. */
    private static String nightFromHandler() {
        try {
            Object h = service("de.audi.app.terminalmode.INightDayModeHandler");
            if (h == null) {
                Object c = service("de.audi.app.terminalmode.IContext");
                if (c != null) {
                    h = Class.forName("de.audi.app.terminalmode.IContext")
                            .getMethod("getNightDayModeHandler", new Class[0]).invoke(c, new Object[0]);
                }
            }
            if (h == null) {
                return null;
            }
            Object v = Class.forName("de.audi.app.terminalmode.INightDayModeHandler")
                    .getMethod("getRequestedNightMode", new Class[0]).invoke(h, new Object[0]);
            return cat("night mode (terminal-mode handler): ", v);
        } catch (Throwable t) {
            return cat("night mode (terminal-mode handler) not read: ", t);
        }
    }

    // ------------------------------------------------------------ events

    /** From the filter, on the HMI's posting threads. */
    static void note(Object p) {
        if (p == null || p == lastNoted) {
            return; // AaTouch hands over what it keeps; the filter may have had it first
        }
        lastNoted = p;
        if (p instanceof KeyEvent) {
            KeyEvent e = (KeyEvent) p;
            int id = e.getID();
            String what = id == KEY_PRESSED ? "pressed" : id == KEY_RELEASED ? "released" : null;
            StringBuffer b = new StringBuffer(96).append("key ");
            if (what != null) {
                b.append(what);
            } else {
                b.append("event ").append(id);
            }
            b.append(" code ").append(e.getKeyCode()).append(" source ").append(AaTouch.keySource(e, -1))
                    .append(" terminal ").append(e.getTerminalID())
                    .append(KeyEvent.isHardKey(e) ? " hard" : " soft");
            extra(b, p, "getDirection", " direction ");
            extra(b, p, "getClickCount", " clicks ");
            synchronized (kinds) {
                keysSinceSummary++;
            }
            log(b.toString());
            return;
        }
        String kind;
        int id = -1;
        try {
            id = ((de.audi.atip.hmi.event.ATIPEvent) p).getID();
        } catch (Throwable ignored) {
            // not an ATIPEvent: id stays -1
        }
        if ("de.audi.atip.hmi.event.TouchEvent".equals(p.getClass().getName())) {
            touch(p, id);
        }
        kind = new StringBuffer(64).append(p.getClass().getName()).append(' ').append(id).toString();
        int seen;
        synchronized (kinds) {
            int[] c = (int[]) kinds.get(kind);
            if (c == null) {
                c = new int[2];
                kinds.put(kind, c);
            }
            seen = ++c[0];
            c[1]++;
        }
        if (seen <= SAMPLE) {
            String s;
            try {
                s = String.valueOf(p);
            } catch (Throwable t) {
                s = cat("toString failed: ", t);
            }
            s = s.replace('\n', ' ').replace('\r', ' ');
            if (s.length() > LINE_MAX) {
                s = s.substring(0, LINE_MAX);
            }
            log(new StringBuffer(s.length() + 64).append("event ").append(kind).append(" #").append(seen)
                    .append(": ").append(s).toString());
        }
    }

    /* " <label><value>" from a getter the event's class may have (encoder
       steps are WheelButtonEvents, a press's joystick event a JoystickEvent). */
    private static void extra(StringBuffer b, Object p, String getter, String label) {
        try {
            Object v = p.getClass().getMethod(getter, new Class[0]).invoke(p, new Object[0]);
            b.append(label).append(v);
        } catch (Throwable ignored) {
            // this kind has no such value
        }
    }

    /* A touchpad event: its position and zone; finger moves one by one (the
       first MOVE_LINES) and as a total per press. */
    private static void touch(Object p, int id) {
        int x = 0, y = 0, code = 0;
        try {
            Class c = p.getClass();
            x = ((Integer) c.getMethod("getX", new Class[0]).invoke(p, new Object[0])).intValue();
            y = ((Integer) c.getMethod("getY", new Class[0]).invoke(p, new Object[0])).intValue();
            code = ((Integer) c.getMethod("getCode", new Class[0]).invoke(p, new Object[0])).intValue();
        } catch (Throwable t) {
            log(cat("touch: not read: ", t));
            return;
        }
        String line = null, total = null;
        synchronized (WATCH) {
            if (id == TOUCH_MOVED_REL) {
                int sx = x > 127 ? x - 256 : x, sy = y > 127 ? y - 256 : y;
                pressMoves++;
                pressX += sx;
                pressY += sy;
                if (moveLines < MOVE_LINES) {
                    moveLines++;
                    line = new StringBuffer(48).append("move x ").append(sx).append(" y ").append(sy)
                            .append(" (raw ").append(x).append(' ').append(y).append(')').toString();
                }
            } else if (id == TOUCH_MOVED_ABS) {
                pressMoves++;
                if (moveLines < MOVE_LINES) {
                    moveLines++;
                    line = new StringBuffer(48).append("at x ").append(x).append(" y ").append(y).toString();
                }
            } else {
                if (id == TOUCH_PRESSED) {
                    pressMoves = pressX = pressY = 0;
                } else if (id == TOUCH_RELEASED) {
                    total = new StringBuffer(64).append("press total: ").append(pressMoves)
                            .append(" moves, x ").append(pressX).append(" y ").append(pressY).toString();
                }
                line = new StringBuffer(48).append("touch ").append(id).append(" x ").append(x)
                        .append(" y ").append(y).append(" zone ").append(code).toString();
            }
        }
        if (line != null) log(line);
        if (total != null) log(total);
    }

    private static void summary() {
        StringBuffer b = new StringBuffer(256).append("s ").append(new java.util.Date()).append(": ");
        synchronized (kinds) {
            b.append(keysSinceSummary).append(" key events");
            keysSinceSummary = 0;
            for (Enumeration en = kinds.keys(); en.hasMoreElements();) {
                Object k = en.nextElement();
                int[] c = (int[]) kinds.get(k);
                if (c[1] > 0) {
                    b.append(", ").append(k).append(" x").append(c[1]);
                    c[1] = 0;
                }
            }
        }
        log(b.toString());
    }

    /* Adds the filter to the HMI event queue, as CarKey does. */
    private static void install() {
        try {
            Object fw = AaUnit.framework();
            if (fw == null) {
                return; // the framework is not up yet; next round
            }
            Object s = Class.forName("de.audi.atip.base.IFrameworkAccess")
                    .getMethod("getHMIService", new Class[0]).invoke(fw, new Object[0]);
            Object admin = s == null ? null : Class.forName("de.audi.atip.hmi.HMIService")
                    .getMethod("getEventDispatcherAdmin", new Class[0]).invoke(s, new Object[0]);
            if (admin == null) {
                return;
            }
            AaInputFilter f = new AaInputFilter();
            Method add = Class.forName("de.audi.atip.hmi.event.EventDispatcherAdmin")
                    .getMethod("addEventFilter",
                            new Class[] {Class.forName("de.esolutions.fw.util.commons.job.IJobFilter")});
            add.invoke(admin, new Object[] {f});
            filter = f;
            log("events: filter installed");
        } catch (Throwable t) {
            log(cat("events: filter not installed: ", t));
        }
    }

    // ------------------------------------------------------------ vehicle states

    private void subscribe() throws Exception {
        Object dsi = service("org.dsi.ifc.generalvehiclestates.DSIGeneralVehicleStates");
        if (dsi == null) {
            if (statesDsi == null) log("vehicle states: no DSIGeneralVehicleStates service yet");
            return;
        }
        Class base = Class.forName("org.dsi.ifc.base.DSIBase");
        Class[] sig = new Class[] {Integer.TYPE, Class.forName("org.dsi.ifc.base.DSIListener")};
        for (int i = 0; i < STATE_ATTRS.length; i++) {
            Object[] args = new Object[] {new Integer(STATE_ATTRS[i]), this};
            if (dsi == statesDsi) {
                base.getMethod("clearNotification", sig).invoke(dsi, args); // no second copy of us
            }
            base.getMethod("setNotification", sig).invoke(dsi, args);
        }
        if (dsi != statesDsi) {
            log(cat("vehicle states: subscribed on ", dsi.getClass().getName()));
        }
        statesDsi = dsi;
    }

    private void unsubscribe() {
        Object dsi = statesDsi;
        statesDsi = null;
        subscribedAt = 0;
        if (dsi == null) {
            return;
        }
        try {
            Class base = Class.forName("org.dsi.ifc.base.DSIBase");
            Class[] sig = new Class[] {Integer.TYPE, Class.forName("org.dsi.ifc.base.DSIListener")};
            for (int i = 0; i < STATE_ATTRS.length; i++) {
                base.getMethod("clearNotification", sig).invoke(dsi, new Object[] {new Integer(STATE_ATTRS[i]), this});
            }
        } catch (Throwable t) {
            log(cat("vehicle states: unsubscribe failed: ", t));
        }
    }

    private static String flag(String what, boolean b, int valid) {
        return new StringBuffer(64).append(what).append(' ').append(b).append(" (valid ").append(valid)
                .append(')').toString();
    }

    public void updateDisplayDayNightDesign(boolean night, int valid) {
        log(flag("night design (vehicle states):", night, valid));
    }

    public void updateVehicleStandstill(boolean still, int valid) {
        log(flag("standstill (vehicle states):", still, valid));
    }

    public void asyncException(int code, String message, int requestType) {
        log(new StringBuffer(64).append("vehicle states: DSI exception ").append(code).append(' ')
                .append(message).append(" request ").append(requestType).toString());
    }

    /* The rest of the interface: not asked for, so not expected; nothing to do. */
    public void updateAirbagData(AirbagData a, int valid) { }
    public void updateTankInfo(TankInfo t, int valid) { }
    public void updateDimmedHeadlight(boolean b, int valid) { }
    public void updateAcousticParkingSystem(boolean b, int valid) { }
    public void updateReverseGear(boolean b, int valid) { }
    public void updateCarVelocityThreshold(boolean b, int valid) { }
    public void updateTVVelocityThreshold(boolean b, int valid) { }
    public void updateHDDVelocityThreshold(boolean b, int valid) { }
    public void updateBrowserSlideShowVelocityThreshold(boolean b, int valid) { }
    public void updateBrowserBordBookVelocityThreshold(boolean b, int valid) { }
    public void updateBrowserTravelAgentVelocityThreshold(boolean b, int valid) { }
    public void updateBrowserWebVelocityThreshold(boolean b, int valid) { }
    public void updateBWSVelocityThreshold(boolean b, int valid) { }
    public void updateRadiotextVelocityThreshold(boolean b, int valid) { }
    public void updateBTBondingVelocityThreshold(boolean b, int valid) { }
    public void updateMessagingVelocityThreshold(boolean b, int valid) { }
    public void updateDestinationInputVelocityThreshold(boolean b, int valid) { }
    public void updateDSSSViewOption(CarViewOption o, int valid) { }
    public void updateServiceKeyData(byte[] d, int valid) { }
    public void updateServiceKeyViewOption(CarViewOption o, int valid) { }
    public void updatePersonalizationStatus(boolean b, int i, int valid) { }
    public void updateTLOViewOptions(TLOViewOptions o, int valid) { }
    public void updateEmergencyAssistVolLowering(int i, int valid) { }
    public void updateParkingBrake(boolean b, int valid) { }

    // ------------------------------------------------------------ common

    /* A stock OSGi service by interface name, through the framework's own BundleContext. */
    private static Object service(String name) throws Exception {
        Object fw = AaUnit.framework();
        Object bc = fw == null ? null : Class.forName("de.audi.atip.base.IFrameworkAccess")
                .getMethod("getBundleCxt", new Class[0]).invoke(fw, new Object[0]);
        Class bcc = Class.forName("org.osgi.framework.BundleContext");
        Object ref = bc == null ? null : bcc.getMethod("getServiceReference",
                new Class[] {Class.forName("java.lang.String")}).invoke(bc, new Object[] {name});
        return ref == null ? null : bcc.getMethod("getService",
                new Class[] {Class.forName("org.osgi.framework.ServiceReference")}).invoke(bc, new Object[] {ref});
    }

    private static boolean on(String line) {
        File f = new File(CONF);
        if (!f.exists()) {
            return false;
        }
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            byte[] b = new byte[(int) Math.min(f.length(), 262144L)];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) {
                n += r;
            }
            String text = new String(b, 0, n);
            return text.startsWith(line) || text.indexOf(cat("\n", line)) >= 0;
        } catch (Throwable t) {
            return false;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String cat(String a, Object b) {
        return new StringBuffer(a).append(b).toString();
    }

    /* One line, after its time in ms since the log was switched on. */
    static void log(String what) {
        synchronized (FILE) { // HMI threads, the DSI thread and the worker all log
            FileOutputStream out = null;
            try {
                if (new File(LOG).length() >= LOG_MAX) {
                    return;
                }
                out = new FileOutputStream(LOG, true);
                out.write(new StringBuffer(what.length() + 16).append(t0 == 0 ? 0 : System.currentTimeMillis() - t0)
                        .append(' ').append(what).append('\n').toString().getBytes());
            } catch (Throwable ignored) {
            } finally {
                try {
                    if (out != null) out.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
