package local.clustermap;

import de.audi.atip.hmi.event.KeyEvent;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Method;

/**
 * mib-cluster-map: moves the speed badge with the MMI knob, for the green
 * menu's ClusterMap > ClusterMapSpeed (GEM/speed_place.sh).
 *
 * The menu's "move horizontally", "move vertically" or "size" writes "h",
 * "v" or "s" to MOVE. This class's thread sees it within POLL_MS and starts the knob
 * mode: each detent of the MMI knob (key 10403, code 17, from the console)
 * moves the badge STEP_PX right or down for a right turn, left or up for a
 * left one, three times that when the turns come fast. The badge keeps the
 * corner it is measured from: a left gap grows, a right gap shrinks. A
 * badge still at the built-in place gets measured from the left (or top)
 * first. For the size a detent is one pixel of height, larger to the right,
 * SIZE_MIN to SIZE_MAX and at most a third of the window's height (the
 * player's limits); the gaps give way so all of it stays inside. Every move is written to PLACE, which the player reads four times
 * a second, so the badge moves as the knob turns. Pressing the knob or BACK
 * ends it, and so do IDLE_MS without a turn or the menu's script going; then
 * MOVE says "done" and the script saves the gaps and size as the settings.
 *
 * While it runs, the knob's turns and the finishing press (and its release)
 * are kept from the HMI (SpeedPlaceFilter), so the menu's focus stays where
 * it is. Nothing else is touched.
 *
 * Limits come from the player's BADGE_WHERE (WHERE): the window's size and
 * the badge's. Log: SpeedBadge's (/tmp/clustermap-speedbadge.log).
 */
public final class SpeedPlace implements Runnable {
    private static final String MOVE = System.getProperty("clustermap.speedplace.move",
            "/tmp/clustermap-speedbadge.move");
    private static final String PLACE = System.getProperty("clustermap.speedplace.place",
            "/tmp/clustermap-speedbadge.place");
    private static final String WHERE = System.getProperty("clustermap.speedplace.where",
            "/tmp/clustermap-speedbadge.where");
    private static final long POLL_MS = 500L, IDLE_MS = 30000L, FAST_MS = 90L, MAX_MS = 120000L;
    private static final int KEY_PRESSED = 10401, KEY_RELEASED = 10402, KEY_TURNED = 10403;
    private static final int KEY_KNOB = 17, KEY_BACK = 15, KBD_FCC = 1;
    private static final int STEP_PX = 2, FAST = 3, RIGHTTURN = 0;
    private static final int SIZE_MIN = 30, SIZE_MAX = 120;
    private static final int L = 0, R = 1, T = 2, B = 3;

    /* Read by the filter on HMI posting threads. */
    static volatile boolean active;
    /* The finishing press's release is still to be kept back. */
    static volatile boolean holding;
    private static final Object LOCK = new Object(), WAKE = new Object();
    private static Thread worker;
    private static SpeedPlaceFilter filter;

    /* Under WAKE. */
    private static char mode = 'h';     // h, v or s, as in MOVE
    private static boolean dirty, finish;
    private static int[] gap = {-1, -1, -1, -1};
    private static int size;            // 0: the place's own
    private static int winW, winH, x, y, w, h;
    private static long lastTurn, startedAt;
    private static int heldRelease = -1, turns;

    private SpeedPlace() {
    }

    public static void start() {
        try {
            synchronized (LOCK) {
                if (worker != null) {
                    return;
                }
                worker = new Thread(new SpeedPlace(), "ClusterMapSpeedPlace");
                worker.setDaemon(true);
                worker.setPriority(Thread.MIN_PRIORITY);
                worker.start();
            }
        } catch (Throwable t) {
            SpeedBadge.log(cat("place: start failed: ", t));
        }
    }

    public void run() {
        while (true) {
            try {
                if (!active) {
                    String m = read(MOVE);
                    if ("h".equals(m) || "v".equals(m) || "s".equals(m)) {
                        begin(m.charAt(0));
                    }
                    Thread.sleep(POLL_MS);
                    continue;
                }
                round();
            } catch (Throwable t) {
                SpeedBadge.log(cat("place: round failed: ", t));
                active = false;
                try {
                    Thread.sleep(POLL_MS);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void begin(char m) {
        if (filter == null) {
            install();
            if (filter == null) {
                write(MOVE, "failed");
                return;
            }
        }
        int[] g = ints(read(PLACE), 5);
        int[] where = ints(read(WHERE), 6);
        if (where == null || where[0] <= 0 || where[1] <= 0) {
            // without the window's size the badge could be sent off the screen
            SpeedBadge.log("place: the player has not said where the badge is; not started");
            write(MOVE, "failed");
            return;
        }
        synchronized (WAKE) {
            if (g != null) {
                gap = new int[] {g[L], g[R], g[T], g[B]};
                size = g[4];
            } else {
                gap = new int[] {-1, -1, -1, -1};
                size = 0;
            }
            winW = where[0];
            winH = where[1];
            x = where[2];
            y = where[3];
            w = where[4];
            h = where[5];
            mode = m;
            dirty = finish = false;
            turns = 0;
            heldRelease = -1;
            holding = false;
            lastTurn = startedAt = System.currentTimeMillis();
            active = true;
        }
        write(MOVE, "busy");
        SpeedBadge.log(new StringBuffer(96).append("place: ")
                .append(m == 'h' ? "moving horizontally" : m == 'v' ? "moving vertically" : "changing the size")
                .append(" with the knob, from ").append(gaps()).toString());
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
        if (write) {
            write(PLACE, gaps());
        }
        if (!end && !"busy".equals(read(MOVE))) {
            end = true;
            why = "the menu stopped waiting";
        }
        if (end) {
            int n;
            synchronized (WAKE) {
                active = false;
                n = turns;
            }
            write(PLACE, gaps());
            write(MOVE, "done");
            SpeedBadge.log(new StringBuffer(96).append("place: done (").append(why).append("), ").append(n)
                    .append(" turns, gaps and size ").append(gaps()).toString());
        }
    }

    /** True when the event goes on to the HMI. On the HMI's posting threads. */
    static boolean decide(Object p) {
        if (!(p instanceof KeyEvent)) {
            return true;
        }
        KeyEvent e = (KeyEvent) p;
        int id = e.getID(), code = e.getKeyCode();
        if (keySource(e) != KBD_FCC) {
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
                int clicks = clicks(e);
                int dir = direction(e) == RIGHTTURN ? 1 : -1;
                long now = System.currentTimeMillis();
                int d = dir * (mode == 's' ? 1 : STEP_PX) * clicks * (now - lastTurn < FAST_MS ? FAST : 1);
                lastTurn = now;
                turns++;
                move(d);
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

    /* d > 0: right, down or larger. Keeps the corner; under WAKE. */
    private static void move(int d) {
        if (mode == 's') {
            int most = Math.min(SIZE_MAX, Math.min(winH / 3, winW * 2 / 3));
            h = Math.max(SIZE_MIN, Math.min(most, h + d));
            w = h * 3 / 2; // the player's BADGE_WIDTH
            size = h;
            for (int i = 0; i < 4; i++) {
                if (gap[i] >= 0) {
                    gap[i] = clamp(gap[i], Math.max(0, i == L || i == R ? winW - w : winH - h));
                }
            }
        } else if (mode == 'h') {
            int max = Math.max(0, winW - w);
            if (gap[L] >= 0) {
                gap[L] = clamp(gap[L] + d, max);
            } else if (gap[R] >= 0) {
                gap[R] = clamp(gap[R] - d, max);
            } else {
                gap[L] = clamp(x + d, max); // from the built-in place: measured from the left
            }
        } else {
            int max = Math.max(0, winH - h);
            if (gap[T] >= 0) {
                gap[T] = clamp(gap[T] + d, max);
            } else if (gap[B] >= 0) {
                gap[B] = clamp(gap[B] - d, max);
            } else {
                gap[T] = clamp(y + d, max);
            }
        }
    }

    private static int clamp(int v, int max) {
        return v < 0 ? 0 : v > max ? max : v;
    }

    /* The key's source (getKeySource), looked up by name: newer builds (AU37x,
     * AUG22, AU43x, AU62x, AU276: K3331, K3346, P5088, P5089, P5098) have no
     * source on their KeyEvent, only the console sends these codes there, so
     * the answer is the console's. */
    private static volatile Method sourceOf;
    private static volatile boolean sourceLooked;

    static int keySource(Object e) {
        try {
            if (!sourceLooked) {
                try {
                    sourceOf = Class.forName("de.audi.atip.hmi.event.KeyEvent").getMethod("getKeySource",
                            new Class[0]);
                } catch (Throwable t) {
                    sourceOf = null;
                }
                sourceLooked = true;
            }
            Method m = sourceOf;
            return m == null ? KBD_FCC : ((Integer) m.invoke(e, new Object[0])).intValue();
        } catch (Throwable t) {
            return KBD_FCC;
        }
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

    private static String gaps() {
        synchronized (WAKE) {
            return new StringBuffer(32).append(gap[L]).append(' ').append(gap[R]).append(' ').append(gap[T])
                    .append(' ').append(gap[B]).append(' ').append(size).toString();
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
                SpeedBadge.log("place: the HMI is not up yet");
                return;
            }
            SpeedPlaceFilter f = new SpeedPlaceFilter();
            Class.forName("de.audi.atip.hmi.event.EventDispatcherAdmin")
                    .getMethod("addEventFilter",
                            new Class[] {Class.forName("de.esolutions.fw.util.commons.job.IJobFilter")})
                    .invoke(admin, new Object[] {f});
            filter = f;
            SpeedBadge.log("place: knob filter installed");
        } catch (Throwable t) {
            SpeedBadge.log(cat("place: knob filter not installed: ", t));
        }
    }

    /* n whole numbers from a line, or null. */
    private static int[] ints(String line, int n) {
        if (line == null) {
            return null;
        }
        try {
            java.util.StringTokenizer st = new java.util.StringTokenizer(line);
            int[] v = new int[n];
            for (int i = 0; i < n; i++) {
                v[i] = Integer.parseInt(st.nextToken());
            }
            return v;
        } catch (Throwable t) {
            return null;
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
            SpeedBadge.log(new StringBuffer(96).append("place: ").append(path).append(" not written: ").append(t)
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
