package local.clustermap;

import de.audi.atip.hmi.event.KeyEvent;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/**
 * mib-cluster-map: sets the Android Auto touchpad cursor's speed with the MMI
 * knob, for the green menu's ClusterMap > ClusterMapTouchpad 3
 * (GEM/aa_touch_speed.sh).
 *
 * The menu writes "c <percent>" to MOVE. This class's thread sees it within
 * POLL_MS and starts the knob mode: each detent of the MMI knob (key 10403,
 * code 17, from the console) changes the speed by STEP percent, up for a
 * right turn, from MIN to MAX; MOVE answers "busy <percent>" as it turns.
 * Pressing the knob or BACK ends it, and so do IDLE_MS without a turn or
 * the menu's script going; then MOVE says "done <percent>" and the script
 * saves it as CLUSTERMAP_AA_TOUCH_SPEED, which AaTouch reads.
 *
 * While it runs, the knob's turns and the finishing press (and its release)
 * are kept from the HMI (AaTouchKnobFilter), so the menu's focus stays where
 * it is. Nothing else is touched. Log: AaTouch's.
 */
public final class AaTouchKnob implements Runnable {
    private static final String MOVE = System.getProperty("clustermap.aatouch.move",
            "/tmp/clustermap-aatouch.move");
    private static final long POLL_MS = 500L, IDLE_MS = 30000L, MAX_MS = 120000L;
    private static final int KEY_PRESSED = 10401, KEY_RELEASED = 10402, KEY_TURNED = 10403;
    private static final int KEY_KNOB = 17, KEY_BACK = 15, KBD_FCC = 1, RIGHTTURN = 0;
    private static final int MIN = 40, MAX = 200, STEP = 5;

    /* Read by the filter on HMI posting threads. */
    static volatile boolean active;
    /* The finishing press's release is still to be kept back. */
    static volatile boolean holding;
    private static final Object LOCK = new Object(), WAKE = new Object();
    private static Thread worker;
    private static AaTouchKnobFilter filter;

    /* Under WAKE. */
    private static int percent;
    private static boolean dirty, finish;
    private static long lastTurn, startedAt;
    private static int heldRelease = -1, turns;

    private AaTouchKnob() {
    }

    /** From ClusterMapStart.jar, once per start; only the first call counts. */
    public static void start() {
        try {
            synchronized (LOCK) {
                if (worker != null) {
                    return;
                }
                worker = new Thread(new AaTouchKnob(), "ClusterMapAaTouchKnob");
                worker.setDaemon(true);
                worker.setPriority(Thread.MIN_PRIORITY);
                worker.start();
            }
        } catch (Throwable t) {
            AaTouch.log(cat("knob: start failed: ", t));
        }
    }

    public void run() {
        while (true) {
            try {
                if (!active) {
                    String m = read(MOVE);
                    if (m != null && m.startsWith("c ")) {
                        begin(m);
                    }
                    Thread.sleep(POLL_MS);
                    continue;
                }
                round();
            } catch (Throwable t) {
                AaTouch.log(cat("knob: round failed: ", t));
                active = false;
                try {
                    Thread.sleep(POLL_MS);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /* "c <percent>". */
    private static void begin(String m) {
        if (filter == null) {
            install();
        }
        int v = -1;
        try {
            v = Integer.parseInt(m.substring(2).trim());
        } catch (Throwable t) {
            // not a number
        }
        if (filter == null || v < 0) {
            write(MOVE, "failed");
            return;
        }
        synchronized (WAKE) {
            percent = Math.max(MIN, Math.min(MAX, (v + 2) / STEP * STEP));
            dirty = finish = false;
            turns = 0;
            heldRelease = -1;
            holding = false;
            lastTurn = startedAt = System.currentTimeMillis();
        }
        write(MOVE, state("busy"));
        active = true;
        AaTouch.log(cat("knob: the cursor's speed with the knob, from ", new Integer(v)));
    }

    /* The answer in MOVE, with the speed. */
    private static String state(String s) {
        synchronized (WAKE) {
            return new StringBuffer(16).append(s).append(' ').append(percent).toString();
        }
    }

    private static void round() throws InterruptedException {
        boolean write, end;
        long now = System.currentTimeMillis();
        String why = null;
        synchronized (WAKE) {
            if (!dirty && !finish) {
                WAKE.wait(200L);
            }
            write = dirty;
            dirty = false;
            end = finish;
            if (end) {
                why = "finished with the knob or BACK";
            } else if (now - lastTurn >= IDLE_MS) {
                end = true;
                why = "no turn for 30 s";
            } else if (now - startedAt >= MAX_MS) {
                end = true;
                why = "two minutes";
            }
        }
        String m = read(MOVE);
        if (!end && (m == null || !m.startsWith("busy"))) {
            end = true;
            why = "the menu stopped waiting";
        } else if (write && !end) {
            write(MOVE, state("busy"));
        }
        if (end) {
            int n;
            synchronized (WAKE) {
                active = false;
                n = turns;
            }
            if (m != null) { // gone: the menu's script has ended, leave nothing behind
                write(MOVE, state("done"));
            }
            AaTouch.log(new StringBuffer(96).append("knob: done (").append(why).append("), ").append(n)
                    .append(" turns, ").append(state("cursor speed")).toString());
        }
    }

    /** True when the event goes on to the HMI. On the HMI's posting threads. */
    static boolean decide(Object p) {
        if (!(p instanceof KeyEvent)) {
            return true;
        }
        KeyEvent e = (KeyEvent) p;
        int id = e.getID(), code = e.getKeyCode();
        if (AaTouch.keySource(e, KBD_FCC) != KBD_FCC) { // none on newer builds: only the console sends these
            return true;
        }
        synchronized (WAKE) {
            if (id == KEY_RELEASED && code == heldRelease) {
                heldRelease = -1;
                holding = false;
                return false;
            }
            if (!active || finish) {
                return true;
            }
            if (id == KEY_TURNED && code == KEY_KNOB) {
                int dir = direction(e) == RIGHTTURN ? 1 : -1;
                percent = Math.max(MIN, Math.min(MAX, percent + dir * STEP * clicks(e)));
                lastTurn = System.currentTimeMillis();
                turns++;
                dirty = true;
                WAKE.notifyAll();
                return false;
            }
            if (id == KEY_PRESSED && (code == KEY_KNOB || code == KEY_BACK)) {
                heldRelease = code;
                holding = true;
                finish = true;
                WAKE.notifyAll();
                return false;
            }
        }
        return true;
    }

    private static int clicks(Object e) {
        try {
            int c = ((Integer) e.getClass().getMethod("getClickCount", new Class[0]).invoke(e, new Object[0]))
                    .intValue();
            return c < 1 ? 1 : c > 10 ? 10 : c;
        } catch (Throwable t) {
            return 1;
        }
    }

    private static int direction(Object e) {
        try {
            return ((Integer) e.getClass().getMethod("getDirection", new Class[0]).invoke(e, new Object[0]))
                    .intValue();
        } catch (Throwable t) {
            return RIGHTTURN;
        }
    }

    /* Adds the filter to the HMI event queue, as the other keys' filters. */
    private static void install() {
        try {
            Object fw = Class.forName("de.audi.tghu.navi.app.Navigation")
                    .getMethod("getFramework", new Class[0]).invoke(null, new Object[0]);
            Object s = fw == null ? null : Class.forName("de.audi.atip.base.IFrameworkAccess")
                    .getMethod("getHMIService", new Class[0]).invoke(fw, new Object[0]);
            Object admin = s == null ? null : Class.forName("de.audi.atip.hmi.HMIService")
                    .getMethod("getEventDispatcherAdmin", new Class[0]).invoke(s, new Object[0]);
            if (admin == null) {
                AaTouch.log("knob: the HMI is not up yet");
                return;
            }
            AaTouchKnobFilter f = new AaTouchKnobFilter();
            Class.forName("de.audi.atip.hmi.event.EventDispatcherAdmin")
                    .getMethod("addEventFilter",
                            new Class[] {Class.forName("de.esolutions.fw.util.commons.job.IJobFilter")})
                    .invoke(admin, new Object[] {f});
            filter = f;
            AaTouch.log("knob: filter installed");
        } catch (Throwable t) {
            AaTouch.log(cat("knob: filter not installed: ", t));
        }
    }

    /* The first line of a small file, trimmed; null when there is none. */
    private static String read(String path) {
        File f = new File(path);
        if (!f.exists()) {
            return null;
        }
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            byte[] b = new byte[256];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) {
                n += r;
            }
            String s = new String(b, 0, n);
            int nl = s.indexOf('\n');
            return (nl >= 0 ? s.substring(0, nl) : s).trim();
        } catch (Throwable t) {
            return null;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /* Written in place: /tmp cannot rename on the units (docs/Unit-shell.md). */
    private static void write(String path, String line) {
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(path);
            out.write(new StringBuffer(line.length() + 1).append(line).append('\n').toString().getBytes());
        } catch (Throwable t) {
            AaTouch.log(new StringBuffer(96).append("knob: ").append(path).append(" not written: ").append(t)
                    .toString());
        } finally {
            try {
                if (out != null) out.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String cat(String a, Object b) {
        return new StringBuffer(a).append(b).toString();
    }
}
