package local.clustermap;

import de.audi.atip.hmi.event.KeyEvent;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Method;

/**
 * mib-cluster-map: a mouse-like cursor for Android Auto on the MMI touchpad
 * of the A6/A7 C7.5 (MHI2_ER_AU57x_K3663), after upstream PR #334 (written
 * for K3341), without replacing stock classes:
 *
 *  - while the Android Auto screen shows (screen 240000, model 1122 = 2) the
 *    keypanel is switched to map panning (KbdService mode 6), which sends
 *    finger moves (touch event 10912) instead of the encoder steps that move
 *    Android Auto's focus. It is asked for as soon
 *    as the screen is up, as the pad sends moves only from the first gesture
 *    after the switch. The stock screens set their own modes, so it is asked
 *    again every PAN_MS while no finger is down, and when one presses;
 *  - finger moves move a cursor (AaTouchView) over the picture, both axes the
 *    other way round from the pad (as #334). Slow moves count SLOW percent
 *    in pixels, fast ones FAST, in between in between, so it is fine on a
 *    button and quick across the screen. The pad reports only about every
 *    50 to 60 ms, so the cursor glides to each new place in GLIDE_MS, a frame
 *    every FRAME_MS, by the clock: a slow redraw makes fewer, larger steps;
 *  - the phone is told of a touchscreen when the HMI starts Android Auto
 *    (AaTouchConfig); without that it ignores the taps;
 *  - a tap (the release of a press that moved at most TAP_SLOP pad steps,
 *    or the pad's own TAPPED) puts the cursor at the end of its glide and is
 *    sent to the phone as a touchscreen
 *    press and release at the cursor, through the stock
 *    DSIAndroidAuto2.postTouchEvent (from the OSGi registry);
 *  - if the pad still sends encoder steps (mode 6 not taken), each step moves
 *    the cursor STEP_PX the way its direction says, so it still moves.
 *
 * On the Android Auto screen the touchpad's own events, its encoder steps and
 * the joystick event that follows a press are kept from the HMI (AaTouchFilter);
 * the knob, BACK and the soft keys stay stock. Anywhere else nothing is kept.
 * The cursor hides after HIDE_MS without use.
 *
 * Threads: the filter decides on the HMI's posting threads and only notes
 * what is wanted; this class's own thread hands it to the HMI's thread
 * (AaHmi.post), where the mode, the cursor and the taps are done.
 *
 * Log: /tmp/clustermap-aatouch.log, at most LOG_MAX.
 * Settings: CLUSTERMAP_AA_TOUCH_CURSOR=1 in gal_dualscreen.conf (off
 * without it), checked every 2 s; off puts the mode back.
 * CLUSTERMAP_AA_TOUCH_SLOW and _FAST: percent, default 150 and 350;
 * CLUSTERMAP_AA_TOUCH_SPEED, percent of both, 40 to 200, default 100 (green
 * menu).
 */
public final class AaTouch implements Runnable, AaHmiJob {
    private static final String CONF = System.getProperty("clustermap.aatouch.conf",
            "/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf");
    private static final String LOG = System.getProperty("clustermap.aatouch.log",
            "/tmp/clustermap-aatouch.log");
    private static final long LOG_MAX = 262144L;
    private static final long ROUND_MS = 2000L, SCREEN_CHECK_MS = 300L, HIDE_MS = 5000L, JOYSTICK_AFTER_MS = 150L;

    private static final int SMARTPHONE_SCREEN = 240000, ACTIVE_SMARTPHONE = 1122, PHONE_AA = 2;
    private static final int MODE_PAN = 6, TERMINAL = 0;
    private static final int TOUCH_PRESSED = 10904, TOUCH_RELEASED = 10905, TOUCH_TAPPED = 10906;
    private static final int TOUCH_APPROACHED = 10909, TOUCH_MOVED_REL = 10912;
    private static final int KEY_TURNED = 10403, KEY_MOVED = 10404;
    private static final int KBD_TOUCHPAD = 9, KEY_TP_ENCODER_X = 64, KEY_TP_ENCODER_Y = 65;
    private static final int STEP_PX = 24, TAP_SLOP = 5;
    /* Pad steps in one report up to which a move is slow, from which it is fast. */
    private static final int SLOW_STEPS = 2, FAST_STEPS = 10;
    private static final long FRAME_MS = 25L, GLIDE_MS = 50L;
    /* org.dsi.ifc.androidauto2: touchscreen source, finger down and up (as #334) */
    private static final int SOURCE_TOUCHSCREEN = 1, ACTION_DOWN = 0, ACTION_UP = 1;
    private static final int JOB_APPLY = 1, JOB_HIDE = 2, JOB_RESTORE = 3, JOB_PAN = 4;
    private static final long PAN_MS = 1000L;

    /* Read by the filter on HMI posting threads. */
    static volatile boolean on;
    /* What the phone was told at the HMI's start of Android Auto (AaTouchConfig):
       -1 nothing yet, 0 stock inputs, 1 a touchscreen. */
    static volatile int announced = -1;
    private static AaTouchFilter filter;
    private static Thread worker;
    private static final Object LOCK = new Object(), FILE = new Object(), WAKE = new Object();

    /* Under WAKE: the screen as last seen, and what the HMI thread should do. */
    private static boolean onAA;
    private static long screenCheckedAt, lastPress, lastUse;
    private static boolean wantPan, wantApply, pressActive, tapSent;
    private static int moveX, moveY;        // hundredths of a pixel
    private static int pressMoved, taps;    // pad steps; taps to send
    private static int slow = 150, fast = 350;
    /* The frame posted to the HMI thread (0 none), and whether it must go on. */
    private static long framePosted, frameAt, panAt;
    private static boolean gliding;
    private static Object receiver;
    /* Log counters, under WAKE. */
    private static int moves, steps, pressNo;
    private static boolean firstMoveLogged, firstStepLogged;

    /* HMI thread only. */
    private static int cursorX = AaTouchView.SCREEN_W * 50, cursorY = AaTouchView.SCREEN_H * 50; // 1/100 px
    private static int drawnX = cursorX, drawnY = cursorY;
    private static long arriveAt, drawnAt;
    private static int frames, drawMs, drawMax, drawReports;
    private static boolean panSet, tapFailed;
    private static int prevMode = -1;
    private static Object aa;
    private static Method postTouch;
    private static long t0;

    private AaTouch() {
    }

    public static void start() {
        try {
            synchronized (LOCK) {
                if (worker != null) {
                    return;
                }
                worker = new Thread(new AaTouch(), "ClusterMapAaTouch");
                worker.setDaemon(true);
                worker.start();
            }
        } catch (Throwable t) {
            log(cat("start failed: ", t));
        }
    }

    public void run() {
        long confCheckedAt = 0;
        while (true) {
            try {
                long now = System.currentTimeMillis();
                if (now - confCheckedAt >= ROUND_MS || now < confCheckedAt) {
                    confCheckedAt = now;
                    setting();
                }
                if (on) {
                    aaScreen(); // also without an event: the pad must be switched before the first touch
                }
                int job = 0;
                synchronized (WAKE) {
                    if (framePosted != 0 && now - framePosted > 1000L) {
                        framePosted = 0; // lost, or the HMI is stuck: do not wait for it for ever
                    }
                    if ((wantApply || gliding) && framePosted == 0
                            && (now - frameAt >= FRAME_MS || now < frameAt)) {
                        wantApply = false;
                        framePosted = frameAt = now;
                        job = JOB_APPLY;
                    } else if (on && lastUse != 0 && now - lastUse >= HIDE_MS) {
                        lastUse = 0;
                        job = JOB_HIDE;
                    } else if (on && onAA && !pressActive && (now - panAt >= PAN_MS || now < panAt)) {
                        panAt = now;
                        job = JOB_PAN;
                    }
                }
                if (job != 0) {
                    AaHmi.post(new AaTouch(), job);
                }
                synchronized (WAKE) {
                    if (wantApply || gliding) {
                        long left = framePosted != 0 ? 200L : FRAME_MS - (System.currentTimeMillis() - frameAt);
                        if (left > 0) {
                            WAKE.wait(left > 200L ? 200L : left);
                        }
                    } else {
                        WAKE.wait(on ? 500L : ROUND_MS);
                    }
                }
            } catch (Throwable t) {
                log(cat("round failed: ", t));
                try {
                    Thread.sleep(ROUND_MS);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void setting() {
        String conf = conf();
        boolean want = has(conf, "CLUSTERMAP_AA_TOUCH_CURSOR=1");
        AaDayNight.keep(want);
        int s = percent(conf, "CLUSTERMAP_AA_TOUCH_SLOW=", 150), f = percent(conf, "CLUSTERMAP_AA_TOUCH_FAST=", 350);
        int v = percent(conf, "CLUSTERMAP_AA_TOUCH_SPEED=", 100);
        v = v < 40 ? 40 : v > 200 ? 200 : v;
        s = s * v / 100;
        f = f * v / 100;
        boolean other;
        synchronized (WAKE) {
            other = s != slow || f != fast;
            slow = s;
            fast = f;
        }
        if (other && want) {
            log(new StringBuffer(64).append("speed ").append(v).append("%: slow ").append(s).append(", fast ")
                    .append(f).toString());
        }
        if (want == on) {
            if (want && filter == null) {
                install();
            }
            return;
        }
        if (want) {
            if (t0 == 0) {
                t0 = System.currentTimeMillis();
            }
            log(cat("android auto touchpad cursor (mib-cluster-map): on, clock ", new java.util.Date()));
            if (announced == 0) {
                log("WARNING: the phone was told of no touchscreen at this start: taps are ignored until a reboot");
            }
            install();
            on = true;
        } else {
            on = false;
            synchronized (WAKE) {
                onAA = false;
                wantPan = wantApply = gliding = false;
                framePosted = 0;
                lastUse = 0;
            }
            log("android auto touchpad cursor: off");
            AaHmi.post(new AaTouch(), JOB_RESTORE);
        }
    }

    /* Adds the filter to the HMI event queue, as AaInputLog and CarKey do. */
    private static void install() {
        if (filter != null) {
            return;
        }
        try {
            Object s = hmiService();
            Object admin = s == null ? null : Class.forName("de.audi.atip.hmi.HMIService")
                    .getMethod("getEventDispatcherAdmin", new Class[0]).invoke(s, new Object[0]);
            if (admin == null) {
                return; // the framework is not up yet; next round
            }
            AaTouchFilter f = new AaTouchFilter();
            Class.forName("de.audi.atip.hmi.event.EventDispatcherAdmin")
                    .getMethod("addEventFilter",
                            new Class[] {Class.forName("de.esolutions.fw.util.commons.job.IJobFilter")})
                    .invoke(admin, new Object[] {f});
            filter = f;
            log("events: filter installed");
        } catch (Throwable t) {
            log(cat("events: filter not installed: ", t));
        }
    }

    // ------------------------------------------------------------ the filter's side

    /** True when the event goes on to the HMI. On the HMI's posting threads. */
    static boolean decide(Object p) {
        boolean pass = take(p);
        if (!pass && AaInputLog.recording) {
            AaInputLog.note(p); // kept from the HMI, so the test log's filter would not see it
        }
        return pass;
    }

    private static boolean take(Object p) {
        if (p == null || !aaScreen()) {
            return true;
        }
        if (p instanceof KeyEvent) {
            return key((KeyEvent) p);
        }
        if (!"de.audi.atip.hmi.event.TouchEvent".equals(p.getClass().getName())) {
            return true;
        }
        int id, x = 0, y = 0;
        Object r = null;
        try {
            Class c = p.getClass();
            id = ((Integer) c.getMethod("getID", new Class[0]).invoke(p, new Object[0])).intValue();
            if (id == TOUCH_MOVED_REL) {
                x = ((Integer) c.getMethod("getX", new Class[0]).invoke(p, new Object[0])).intValue();
                y = ((Integer) c.getMethod("getY", new Class[0]).invoke(p, new Object[0])).intValue();
            }
            r = c.getMethod("getReceiver", new Class[0]).invoke(p, new Object[0]);
        } catch (Throwable t) {
            return true;
        }
        String line = null;
        long now = System.currentTimeMillis();
        synchronized (WAKE) {
            if (r != null) {
                receiver = r;
            }
            if (id == TOUCH_APPROACHED) {
                wantPan = true;
            } else if (id == TOUCH_PRESSED) {
                wantPan = true;
                pressActive = true;
                tapSent = false;
                pressMoved = 0;
                lastPress = now;
                pressNo++;
            } else if (id == TOUCH_MOVED_REL) {
                int sx = steps(x), sy = steps(y), g = gain(Math.max(abs(sx), abs(sy)));
                int dx = sx * g, dy = sy * g;
                moveX += dx;
                moveY += dy;
                if (pressActive) {
                    pressMoved += abs(sx) + abs(sy);
                }
                moves++;
                if (!firstMoveLogged) {
                    firstMoveLogged = true;
                    line = new StringBuffer(64).append("first finger move: raw ").append(x).append(' ').append(y)
                            .append(", cursor ").append(dx / 100).append(' ').append(dy / 100).append(" px").toString();
                }
            } else if (id == TOUCH_RELEASED) {
                boolean tap = pressActive && !tapSent && pressMoved <= TAP_SLOP;
                line = new StringBuffer(80).append("press ").append(pressNo).append(": moved ").append(pressMoved)
                        .append(" pad steps, ").append(tap ? "tap" : "no tap").append(", finger moves so far ")
                        .append(moves).append(", encoder steps so far ").append(steps).toString();
                pressActive = false;
                if (tap) {
                    tapSent = true;
                    taps++;
                }
            } else if (id == TOUCH_TAPPED) {
                if (!tapSent) {
                    tapSent = true;
                    taps++;
                    line = cat("tap from the pad's TAPPED, press ", new Integer(pressNo));
                }
            }
            lastUse = now;
            wantApply = true;
            WAKE.notifyAll();
        }
        if (line != null) {
            log(line);
        }
        return false;
    }

    /* The touchpad's keys: kept, and encoder steps move the cursor. */
    private static boolean key(KeyEvent e) {
        int id = e.getID(), code = e.getKeyCode();
        boolean encoder = id == KEY_TURNED && (code == KEY_TP_ENCODER_X || code == KEY_TP_ENCODER_Y);
        long now = System.currentTimeMillis();
        boolean pressJoystick;
        synchronized (WAKE) {
            pressJoystick = id == KEY_MOVED && now - lastPress >= 0 && now - lastPress < JOYSTICK_AFTER_MS;
        }
        if (!encoder && !pressJoystick && keySource(e, -1) != KBD_TOUCHPAD) {
            return true;
        }
        if (encoder) {
            int dir = intOf(e, "getDirection", 0), clicks = intOf(e, "getClickCount", 1);
            if (clicks < 1) {
                clicks = 1;
            }
            // WheelButtonEvent: 0 RIGHTTURN, 1 LEFTTURN. Which way is which on the pad is a guess.
            int d = (dir == 0 ? STEP_PX : -STEP_PX) * clicks;
            String line = null;
            synchronized (WAKE) {
                if (code == KEY_TP_ENCODER_X) {
                    moveX += d * 100;
                } else {
                    moveY += d * 100;
                }
                if (pressActive) {
                    pressMoved += abs(d);
                }
                steps++;
                wantPan = true; // the pad is not in map panning: ask again
                if (!firstStepLogged) {
                    firstStepLogged = true;
                    line = new StringBuffer(80).append("encoder steps instead of finger moves (fallback): first ")
                            .append(code == KEY_TP_ENCODER_X ? "x" : "y").append(" direction ").append(dir)
                            .append(" clicks ").append(clicks).toString();
                }
                lastUse = now;
                wantApply = true;
                WAKE.notifyAll();
            }
            if (line != null) {
                log(line);
            }
        }
        return false;
    }

    /* Whether the Android Auto screen shows, read at most every SCREEN_CHECK_MS. */
    private static boolean aaScreen() {
        long now = System.currentTimeMillis();
        synchronized (WAKE) {
            if (now - screenCheckedAt < SCREEN_CHECK_MS && now >= screenCheckedAt) {
                return onAA;
            }
            screenCheckedAt = now;
        }
        int screen = -1, phone = -1;
        try {
            screen = screen();
            phone = choice(ACTIVE_SMARTPHONE);
        } catch (Throwable ignored) {
            // as not shown
        }
        boolean aaNow = screen == SMARTPHONE_SCREEN && phone == PHONE_AA;
        boolean changed;
        synchronized (WAKE) {
            changed = aaNow != onAA;
            onAA = aaNow;
            if (changed) {
                if (aaNow) {
                    panAt = 0;
                    pressActive = false;
                } else {
                    lastUse = System.currentTimeMillis() - HIDE_MS; // hide at once
                }
                WAKE.notifyAll();
            }
        }
        if (changed) {
            log(new StringBuffer(80).append("android auto screen: ").append(aaNow ? "up" : "left").append(" (screen ")
                    .append(screen).append(", 1122 = ").append(phone).append(')').toString());
        }
        return aaNow;
    }

    // ------------------------------------------------------------ the HMI thread's side

    public void hmiRun(int job) {
        if (job == JOB_RESTORE) {
            AaTouchView.hide(null);
            restore();
            return;
        }
        if (job == JOB_PAN) {
            boolean up;
            synchronized (WAKE) {
                up = onAA;
            }
            if (on && up) {
                pan();
            }
            return;
        }
        if (job == JOB_HIDE) {
            Object r;
            synchronized (WAKE) {
                r = receiver;
            }
            AaTouchView.hide(r);
            return;
        }
        apply();
        synchronized (WAKE) {
            framePosted = 0;
            WAKE.notifyAll();
        }
    }

    /* One frame: what the pad sent since the last, a step of the glide, taps. */
    private static void apply() {
        boolean pan;
        int dx, dy, n;
        Object r;
        synchronized (WAKE) {
            pan = wantPan && onAA;
            wantPan = false;
            dx = moveX;
            dy = moveY;
            n = taps;
            moveX = moveY = taps = 0;
            r = receiver;
        }
        if (!on) {
            synchronized (WAKE) {
                gliding = false;
            }
            return;
        }
        if (pan) {
            pan();
        }
        long now = System.currentTimeMillis();
        boolean stood = drawnX == cursorX && drawnY == cursorY;
        cursorX = clamp(cursorX + dx, AaTouchView.SCREEN_W * 100);
        cursorY = clamp(cursorY + dy, AaTouchView.SCREEN_H * 100);
        if (dx != 0 || dy != 0) {
            if (stood) {
                drawnAt = now - FRAME_MS; // the glide starts now
            }
            arriveAt = now + GLIDE_MS;
        }
        long whole = arriveAt - drawnAt, part = now - drawnAt;
        if (n > 0 || now >= arriveAt || whole <= 0 || part < 0) {
            drawnX = cursorX;
            drawnY = cursorY;
        } else {
            drawnX += (int) ((cursorX - drawnX) * part / whole);
            drawnY += (int) ((cursorY - drawnY) * part / whole);
        }
        drawnAt = now;
        AaTouchView.show(drawnX / 100, drawnY / 100, AaDayNight.night() != 0, r); // not known yet: white
        int ms = (int) (System.currentTimeMillis() - now);
        frames++;
        drawMs += ms;
        if (ms > drawMax) {
            drawMax = ms;
        }
        for (int i = 0; i < n; i++) {
            tap(cursorX / 100, cursorY / 100);
        }
        boolean more = drawnX != cursorX || drawnY != cursorY;
        synchronized (WAKE) {
            gliding = more;
        }
        if (!more && frames >= 100) {
            if (drawReports++ < 50) {
                log(new StringBuffer(80).append("cursor: ").append(frames).append(" frames, redraw ")
                        .append(drawMs / frames).append(" ms on average, ").append(drawMax).append(" at most")
                        .toString());
            }
            frames = drawMs = drawMax = 0;
        }
    }

    private static void pan() {
        try {
            Object kbd = kbd();
            if (kbd == null) {
                log("keypanel: no KbdService");
                return;
            }
            Class kc = Class.forName("de.audi.atip.hmi.KbdService");
            int before = ((Integer) kc.getMethod("getRecognizerMode", new Class[0])
                    .invoke(kbd, new Object[0])).intValue();
            if (before == MODE_PAN) {
                return;
            }
            if (!panSet) {
                prevMode = before;
            }
            Object ok = kc.getMethod("setRecognizerMode",
                    new Class[] {Integer.TYPE, Class.forName("de.audi.atip.hmi.KbdGenericSettings")})
                    .invoke(kbd, new Object[] {new Integer(MODE_PAN), null});
            panSet = true;
            log(new StringBuffer(64).append("keypanel mode ").append(before).append(" -> 6 (map panning): ")
                    .append(ok).toString());
        } catch (Throwable t) {
            log(cat("keypanel: ", t));
        }
    }

    /* Off: map panning back to the mode before ours, if it is still ours. */
    private static void restore() {
        if (!panSet) {
            return;
        }
        panSet = false;
        try {
            Object kbd = kbd();
            if (kbd == null) {
                return;
            }
            Class kc = Class.forName("de.audi.atip.hmi.KbdService");
            int now = ((Integer) kc.getMethod("getRecognizerMode", new Class[0])
                    .invoke(kbd, new Object[0])).intValue();
            if (now == MODE_PAN && prevMode >= 0) {
                Object ok = kc.getMethod("setRecognizerMode",
                        new Class[] {Integer.TYPE, Class.forName("de.audi.atip.hmi.KbdGenericSettings")})
                        .invoke(kbd, new Object[] {new Integer(prevMode), null});
                log(new StringBuffer(64).append("keypanel mode 6 -> ").append(prevMode).append(" (put back): ")
                        .append(ok).toString());
            } else {
                log(cat("keypanel mode left as it is: ", new Integer(now)));
            }
        } catch (Throwable t) {
            log(cat("keypanel: ", t));
        }
    }

    /* A touchscreen press and release at x, y of the 800x480 picture. */
    private static void tap(int x, int y) {
        if (tapFailed) {
            return;
        }
        try {
            post(ACTION_DOWN, x, y);
            post(ACTION_UP, x, y);
            log(new StringBuffer(48).append("tap sent at ").append(x).append(' ').append(y).toString());
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException
                    ? ((java.lang.reflect.InvocationTargetException) t).getTargetException() : t;
            tapFailed = true;
            log(cat("tap failed, no more taps until the next start: ", c));
        }
    }

    private static void post(int action, int x, int y) throws Exception {
        Class tc = Class.forName("org.dsi.ifc.androidauto2.TouchEvent");
        if (aa == null) {
            aa = service("org.dsi.ifc.androidauto2.DSIAndroidAuto2");
            if (aa == null) {
                throw new IllegalStateException("no DSIAndroidAuto2 service");
            }
            postTouch = Class.forName("org.dsi.ifc.androidauto2.DSIAndroidAuto2").getMethod("postTouchEvent",
                    new Class[] {Integer.TYPE, Array.newInstance(tc, 0).getClass(), Integer.TYPE, Integer.TYPE});
            log(cat("android auto service: ", aa.getClass().getName()));
        }
        Object ev = tc.getConstructor(new Class[] {Integer.TYPE, Integer.TYPE, Integer.TYPE})
                .newInstance(new Object[] {new Integer(x), new Integer(y), new Integer(0)});
        Object arr = Array.newInstance(tc, 1);
        Array.set(arr, 0, ev);
        postTouch.invoke(aa, new Object[] {new Integer(SOURCE_TOUCHSCREEN), arr, new Integer(action), new Integer(0)});
    }

    // ------------------------------------------------------------ common

    /* Pad steps in one finger move value, a signed byte (255 is -1); the pad
       counts the other way round from the screen on both axes. */
    private static int steps(int v) {
        return v > 127 ? 256 - v : -v;
    }

    /* Hundredths of a pixel a pad step, by how many came in one report; under WAKE. */
    private static int gain(int steps) {
        if (steps <= SLOW_STEPS) {
            return slow;
        }
        if (steps >= FAST_STEPS) {
            return fast;
        }
        return slow + (fast - slow) * (steps - SLOW_STEPS) / (FAST_STEPS - SLOW_STEPS);
    }

    private static int abs(int v) {
        return v < 0 ? -v : v;
    }

    private static int clamp(int v, int size) {
        return v < 0 ? 0 : v >= size ? size - 1 : v;
    }

    /* The key's source, by name: the newer builds' KeyEvent (AU37x, AUG22,
     * AU43x, AU62x, AU276) has none, and then dflt. */
    static int keySource(Object e, int dflt) {
        return intOf(e, "getKeySource", dflt);
    }

    private static int intOf(Object o, String getter, int dflt) {
        try {
            return ((Integer) o.getClass().getMethod(getter, new Class[0]).invoke(o, new Object[0])).intValue();
        } catch (Throwable t) {
            return dflt;
        }
    }

    private static Object kbd() throws Exception {
        Object s = hmiService();
        Object term = s == null ? null : Class.forName("de.audi.atip.hmi.HMIService")
                .getMethod("getHMITerminal", new Class[] {Integer.TYPE}).invoke(s, new Object[] {new Integer(TERMINAL)});
        return term == null ? null : Class.forName("de.audi.atip.hmi.HMITerminal")
                .getMethod("getKbdService", new Class[0]).invoke(term, new Object[0]);
    }

    private static Object framework() throws Exception {
        return Class.forName("de.audi.tghu.navi.app.Navigation")
                .getMethod("getFramework", new Class[0]).invoke(null, new Object[0]);
    }

    private static Object hmiService() throws Exception {
        Object fw = framework();
        return fw == null ? null : Class.forName("de.audi.atip.base.IFrameworkAccess")
                .getMethod("getHMIService", new Class[0]).invoke(fw, new Object[0]);
    }

    private static int screen() throws Exception {
        Object s = hmiService();
        return s == null ? -1 : ((Integer) Class.forName("de.audi.atip.hmi.HMIService")
                .getMethod("getCurrentScreenID", new Class[0]).invoke(s, new Object[0])).intValue();
    }

    /* A system choice model's value, -1 when there is none. */
    private static int choice(int id) throws Exception {
        Object fw = framework();
        Object h = fw == null ? null : Class.forName("de.audi.atip.base.IFrameworkAccess")
                .getMethod("getHmiServiceApp", new Class[0]).invoke(fw, new Object[0]);
        Object m = h == null ? null : Class.forName("de.audi.atip.hmi.IHMIServiceApp")
                .getMethod("getChoiceModel", new Class[] {Integer.TYPE}).invoke(h, new Object[] {new Integer(id)});
        return m == null ? -1 : ((Integer) Class.forName("de.audi.atip.hmi.modelaccess.ChoiceModelApp")
                .getMethod("getValue", new Class[0]).invoke(m, new Object[0])).intValue();
    }

    /* A stock OSGi service by interface name, through the framework's own BundleContext. */
    private static Object service(String name) throws Exception {
        Object fw = framework();
        Object bc = fw == null ? null : Class.forName("de.audi.atip.base.IFrameworkAccess")
                .getMethod("getBundleCxt", new Class[0]).invoke(fw, new Object[0]);
        Class bcc = Class.forName("org.osgi.framework.BundleContext");
        Object ref = bc == null ? null : bcc.getMethod("getServiceReference",
                new Class[] {Class.forName("java.lang.String")}).invoke(bc, new Object[] {name});
        return ref == null ? null : bcc.getMethod("getService",
                new Class[] {Class.forName("org.osgi.framework.ServiceReference")}).invoke(bc, new Object[] {ref});
    }

    /** Whether the setting is on now, read afresh: Android Auto's start may
     * come before this class's thread has looked. */
    static boolean enabled() {
        return has(conf(), "CLUSTERMAP_AA_TOUCH_CURSOR=1");
    }

    private static boolean has(String conf, String line) {
        return conf.startsWith(line) || conf.indexOf(cat("\n", line)) >= 0;
    }

    /* A percentage from its line, 25 to 600, else dflt. */
    private static int percent(String conf, String key, int dflt) {
        int i = conf.startsWith(key) ? 0 : conf.indexOf(cat("\n", key));
        if (i < 0) {
            return dflt;
        }
        i = conf.indexOf('=', i) + 1;
        int v = 0, n = 0;
        while (i < conf.length() && n < 4 && conf.charAt(i) >= '0' && conf.charAt(i) <= '9') {
            v = v * 10 + conf.charAt(i++) - '0';
            n++;
        }
        return n == 0 || v < 25 || v > 600 ? dflt : v;
    }

    private static String conf() {
        File f = new File(CONF);
        if (!f.exists()) {
            return "";
        }
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            byte[] b = new byte[(int) Math.min(f.length(), 262144L)];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) {
                n += r;
            }
            return new String(b, 0, n);
        } catch (Throwable t) {
            return "";
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    static String cat(String a, Object b) {
        return new StringBuffer(a).append(b).toString();
    }

    /* One line, after its time in ms since the cursor was switched on. */
    /** From AaDayNight: the car's design changed; a cursor on screen is drawn again. */
    static void dayNightChanged() {
        synchronized (WAKE) {
            if (lastUse != 0) {
                wantApply = true;
                WAKE.notifyAll();
            }
        }
    }

    static void log(String what) {
        synchronized (FILE) {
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
