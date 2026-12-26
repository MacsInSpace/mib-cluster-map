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
 *  - drag, CLUSTERMAP_AA_TOUCH_DRAG: 1 (default) a press in the middle held
 *    still for HOLD_MS (HOLD_NEW_MS on the newer pads, which say "pressed" at
 *    every touch, and there only with the cursor showing) puts a finger down on the phone at the
 *    cursor, which then moves with the cursor and lifts at the release (held
 *    without moving it is a long press); clicks go at once. 2 as a laptop's
 *    touchpad: a click waits DRAG_WAIT_MS, and a press in the middle right
 *    after a tap that then moves is a drag; one that does not move is a
 *    second click, so a double tap stays one. 0 no drag, clicks at once;
 *  - feedback: after a click the dot grows to DOT_TAP for TAP_POP_MS, and
 *    while a drag (or long press) holds a finger down on the phone it stays
 *    DOT_GRAB (AaTouchView), so a tap and a grab can be told apart;
 *  - a tap at the pad's edge is an arrow for Android Auto's focus, as stock
 *    sends it, and hides the cursor at once (CLUSTERMAP_AA_TOUCH_EDGE: 2
 *    always, the default; 1 only while the cursor is hidden; 0 never, the
 *    edge clicks like the middle); a tap in the middle clicks, or
 *    shows the cursor when it is hidden. The edge is the pad's own, as stock
 *    has it: the joystick event right after a press says which (about the
 *    outer quarter). It is decided at the release, so a swipe that starts at
 *    the edge still moves the cursor. A corner has no arrow: it clicks while
 *    the cursor shows. The knob hides the cursor, so arrows and knob work
 *    together. Newer units send their joystick themselves;
 *  - the newer Audi interface (AUG22, AU37x, AU43x, AU62x, AU276) has other
 *    ids, modes and graphics (AaUnit, AaTouchViewEal), and most of its pads
 *    send the finger's position (10911), from touch to lift: position();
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
 * CLUSTERMAP_AA_TOUCH_EDGE, 0 to 2, default 2 (green menu);
 * CLUSTERMAP_AA_TOUCH_SPEED, percent of both, 40 to 200, default 115 (green
 * menu; 120 felt more natural than 100 in an A6 C7.5, 115 best in an A3 8V).
 */
public final class AaTouch implements Runnable, AaHmiJob {
    private static final String CONF = System.getProperty("clustermap.aatouch.conf",
            "/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf");
    private static final String LOG = System.getProperty("clustermap.aatouch.log",
            "/tmp/clustermap-aatouch.log");
    private static final long LOG_MAX = 262144L;
    private static final long ROUND_MS = 2000L, SCREEN_CHECK_MS = 300L, HIDE_MS = 5000L, JOYSTICK_AFTER_MS = 150L;

    private static final int PHONE_AA = 2, TERMINAL = 0;
    private static final int TOUCH_PRESSED = 10904, TOUCH_RELEASED = 10905, TOUCH_TAPPED = 10906;
    private static final int TOUCH_APPROACHED = 10909, TOUCH_MOVED_ABS = 10911, TOUCH_MOVED_REL = 10912;
    private static final int KEY_PRESSED = 10401, KEY_TURNED = 10403, KEY_MOVED = 10404, KEY_KNOB = 17;
    private static final int KBD_TOUCHPAD = 9, KEY_TP_ENCODER_X = 64, KEY_TP_ENCODER_Y = 65;
    private static final int STEP_PX = 24, TAP_SLOP = 5;
    /* How long a click waits for a press that would make it a drag. */
    private static final long DRAG_WAIT_MS = 300L;
    /* How long a press in the middle stays still before it grabs (drag mode 1). */
    private static final long HOLD_MS = 300L;
    /* The same on the newer pads: longer than a tap (TAP_MS) and than a finger
       rests before a slide (up to 0.23 s in an A3 8V's logs). */
    private static final long HOLD_NEW_MS = 500L;
    private static final int DRAG_OFF = 0, DRAG_HOLD = 1, DRAG_TAP_TAP = 2;
    /* How long the dot shows a click by growing (AaTouchView.DOT_TAP). */
    private static final long TAP_POP_MS = 200L;
    /* Pads that send positions: a new touch after ABS_GAP_MS without one; no
       moves for KNOB_MS after the knob, which the pad may sit on; a tap is a
       touch of at most TAP_MS that stayed within ABS_SLOP steps (2 mm). */
    private static final long ABS_GAP_MS = 250L, KNOB_MS = 300L, TAP_MS = 400L, TAPPED_AGAIN_MS = 500L;
    private static final int ABS_SLOP = 10, REPORT_MS = 50;
    /* Pad steps in one report up to which a move is slow, from which it is fast. */
    private static final int SLOW_STEPS = 2, FAST_STEPS = 10;
    private static final long FRAME_MS = 25L, GLIDE_MS = 50L;
    /* org.dsi.ifc.androidauto2: touchscreen source, finger down and up (as #334) */
    private static final int SOURCE_TOUCHSCREEN = 1, ACTION_DOWN = 0, ACTION_UP = 1, ACTION_MOVE = 2;
    private static final int JOB_APPLY = 1, JOB_HIDE = 2, JOB_RESTORE = 3, JOB_PAN = 4;
    private static final long PAN_MS = 1000L;

    /* Read by the filter on HMI posting threads. */
    static volatile boolean on;
    /* What the phone was told at the HMI's start of Android Auto (AaTouchConfig):
       -1 nothing yet, 0 stock inputs, 1 a touchscreen. */
    static volatile int announced = -1;
    private static AaTouchFilter filter;
    private static boolean noneLogged;
    private static Thread worker;
    private static final Object LOCK = new Object(), FILE = new Object(), WAKE = new Object();

    /* Under WAKE: the screen as last seen, and what the HMI thread should do. */
    private static boolean onAA;
    private static long screenCheckedAt, lastPress, lastUse;
    private static boolean wantPan, wantApply, pressActive, tapSent;
    private static int moveX, moveY;        // hundredths of a pixel
    private static int pressMoved, taps;    // pad steps; taps to send
    private static int slow = 150, fast = 350;
    /* CLUSTERMAP_AA_TOUCH_EDGE: 2 arrows always, 1 only while hidden, 0 none. */
    private static int edgeMode = 2;
    /* CLUSTERMAP_AA_TOUCH_DRAG: 0 off, 1 hold and move, 2 tap then press and move. */
    private static int dragMode = DRAG_HOLD;
    private static long pictureAt;
    private static boolean pressDotUp; // whether the cursor showed when the press began
    /* The last position of a pad that sends them, and where the touch began. */
    private static boolean absValid, absMulti;
    /* Whether the cursor is on screen (or about to be), the current press's
       edge (JoystickEvent's directions: 2 N, 4 E, 6 S, 8 W, odd a corner, 0
       the middle) and where it began, and the arrow to send (an Android key
       code, 0 none). */
    private static boolean cursorUp;
    private static int edge, arrow, pressX, pressY;
    /* Drag: clicks held since heldAt; whether the current press
       may become a drag, and its moves held until it does; a drag running;
       its finger down and up for the HMI thread to send. */
    private static int heldClicks, heldMoveX, heldMoveY;
    private static long heldAt;
    private static boolean dragMaybe, dragging, dragDown, dragUp;
    private static int absX, absY, absFrom, absFromY, touchX, touchY;
    private static long absAt, knobAt, tapAt;
    /* The frame posted to the HMI thread (0 none), and whether it must go on. */
    private static long framePosted, frameAt, panAt;
    private static boolean gliding;
    private static Object receiver;
    /* Log counters, under WAKE. */
    private static int moves, steps, pressNo;
    private static boolean firstMoveLogged, firstStepLogged;

    /* HMI thread only. */
    private static int cursorX, cursorY, drawnX, drawnY; // 1/100 px
    private static int placedW; // the display width the cursor was centred for
    private static long arriveAt, drawnAt;
    private static int frames, drawMs, drawMax, drawReports;
    private static boolean panSet, tapFailed, padLogged;
    private static boolean dragOn, dragFailed;
    private static int dragLastX, dragLastY, dragMoves;
    private static long tapPopAt; // when the last click's pop began, 0 none
    private static int prevMode = -1;
    private static Object aa;
    private static Method postTouch, postButton;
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
                    if (now - pictureAt >= 500L || now < pictureAt) {
                        pictureAt = now;
                        if (AaDayNight.readPicture()) {
                            dayNightChanged();
                        }
                    }
                }
                int job = 0;
                synchronized (WAKE) {
                    if (on && mayGrab() && now - lastPress >= holdMs()) {
                        dragging = dragDown = true; // held still: the finger goes down where the cursor is
                        cursorUp = true;
                        lastUse = now;
                        wantApply = true;
                    }
                    if (heldClicks > 0 && !pressActive && (now - heldAt >= DRAG_WAIT_MS || now < heldAt)) {
                        taps += heldClicks; // no drag came: the click goes now
                        heldClicks = 0;
                        wantApply = true;
                    }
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
                        cursorUp = false;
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
                    } else if (on && mayGrab()) {
                        long hold = holdMs(), left = hold - (System.currentTimeMillis() - lastPress);
                        WAKE.wait(left < 1L ? 1L : left > hold ? hold : left);
                    } else if (heldClicks > 0 && !pressActive) {
                        long left = DRAG_WAIT_MS - (System.currentTimeMillis() - heldAt);
                        WAKE.wait(left < 1L ? 1L : left > DRAG_WAIT_MS ? DRAG_WAIT_MS : left);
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
        if (want && AaUnit.kind() == AaUnit.NONE) {
            want = false;
            if (!noneLogged) {
                noneLogged = true;
                log("cursor: not on this unit, its interface has no drawing manager we know (not an Audi one?)");
            }
        }
        AaDayNight.keep(want);
        int s = percent(conf, "CLUSTERMAP_AA_TOUCH_SLOW=", 150), f = percent(conf, "CLUSTERMAP_AA_TOUCH_FAST=", 350);
        int v = percent(conf, "CLUSTERMAP_AA_TOUCH_SPEED=", 115);
        int em = digit(conf, "CLUSTERMAP_AA_TOUCH_EDGE=", 2);
        em = em > 2 ? 2 : em;
        int dm = digit(conf, "CLUSTERMAP_AA_TOUCH_DRAG=", DRAG_HOLD);
        dm = dm > 2 ? DRAG_HOLD : dm;
        int lm = digit(conf, "CLUSTERMAP_AA_TOUCH_LOOK=", 0);
        lm = lm > 3 ? 0 : lm;
        v = v < 40 ? 40 : v > 200 ? 200 : v;
        s = s * v / 100;
        f = f * v / 100;
        boolean other, otherEdge, otherDrag;
        synchronized (WAKE) {
            other = s != slow || f != fast;
            slow = s;
            fast = f;
            otherEdge = em != edgeMode;
            edgeMode = em;
            otherDrag = dm != dragMode;
            dragMode = dm;
            if (dm != DRAG_TAP_TAP && heldClicks > 0) {
                taps += heldClicks; // no longer waiting for a drag
                heldClicks = 0;
                wantApply = true;
            }
        }
        boolean otherLook = lm != AaDayNight.lookMode;
        AaDayNight.lookMode = lm;
        if (otherEdge && want && on) {
            log(cat("edge tap: ", edgeName(em)));
        }
        if (otherDrag && want && on) {
            log(cat("drag: ", dragName(dm)));
        }
        if (otherLook && want && on) {
            dayNightChanged(); // AaDayNight logs the look at the next round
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
            log(cat("edge tap: ", edgeName(em)));
            log(cat("drag: ", dragName(dm)));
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
        int id, x = 0, y = 0, fingers = 1;
        Object r = null;
        try {
            Class c = p.getClass();
            id = ((Integer) c.getMethod("getID", new Class[0]).invoke(p, new Object[0])).intValue();
            if (id == TOUCH_MOVED_REL) {
                x = ((Integer) c.getMethod("getX", new Class[0]).invoke(p, new Object[0])).intValue();
                y = ((Integer) c.getMethod("getY", new Class[0]).invoke(p, new Object[0])).intValue();
            }
            if (id == TOUCH_PRESSED && AaUnit.kind() != AaUnit.NEW) {
                x = intOf(p, "getX", -1);
                y = intOf(p, "getY", -1);
            }
            if (id == TOUCH_MOVED_ABS) {
                x = intOf(p, "getX", 0);
                y = intOf(p, "getY", 0);
                fingers = intOf(p, "getFingerCount", 1);
            }
            r = c.getMethod("getReceiver", new Class[0]).invoke(p, new Object[0]);
        } catch (Throwable t) {
            return true;
        }
        String line = null;
        long now = System.currentTimeMillis();
        boolean hideNow = false;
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
                absValid = absMulti = false;
                touchX = touchY = 0;
                pressX = x;
                pressY = y;
                edge = 0; // the joystick event right after says which edge
                pressDotUp = cursorUp;
                dragMaybe = false;
                heldMoveX = heldMoveY = 0;
                if (heldClicks > 0) {
                    if (dragMode == DRAG_TAP_TAP && now - heldAt <= DRAG_WAIT_MS && now >= heldAt) {
                        dragMaybe = true; // right after a tap: a drag if it moves (not at an edge)
                    } else {
                        taps += heldClicks;
                        heldClicks = 0;
                    }
                }
            } else if (id == TOUCH_MOVED_ABS) {
                line = position(x, y, fingers, now);
                cursorUp |= !pressActive || pressMoved > ABS_SLOP;
            } else if (id == TOUCH_MOVED_REL) {
                int sx = steps(x), sy = steps(y), g = gain(Math.max(abs(sx), abs(sy)));
                int dx = sx * g, dy = sy * g;
                if (dragMaybe && !dragging) {
                    heldMoveX += dx; // not yet: it may still be a click
                    heldMoveY += dy;
                } else {
                    moveX += dx;
                    moveY += dy;
                }
                if (pressActive) {
                    pressMoved += abs(sx) + abs(sy);
                }
                if (dragMaybe && !dragging && pressActive && pressMoved > TAP_SLOP && !tapSent) {
                    dragging = dragDown = true; // the finger goes down where the cursor stood
                    heldClicks = 0;
                    moveX += heldMoveX;
                    moveY += heldMoveY;
                    heldMoveX = heldMoveY = 0;
                }
                cursorUp |= !pressActive || pressMoved > TAP_SLOP;
                moves++;
                if (!firstMoveLogged) {
                    firstMoveLogged = true;
                    line = new StringBuffer(64).append("first finger move: raw ").append(x).append(' ').append(y)
                            .append(", cursor ").append(dx / 100).append(' ').append(dy / 100).append(" px").toString();
                }
            } else if (id == TOUCH_RELEASED) {
                boolean dragged = dragging;
                boolean tap = !dragged && pressActive && !tapSent && (AaUnit.kind() != AaUnit.NEW ? pressMoved <= TAP_SLOP
                        : pressMoved <= ABS_SLOP && !absMulti && now - lastPress <= TAP_MS
                        && lastPress - knobAt > KNOB_MS);
                if (dragged) {
                    dragging = false;
                    dragUp = true;
                    tapSent = true; // the pad's TAPPED after it is no click
                    tapAt = now;
                }
                absValid = false;
                line = new StringBuffer(96).append("press ").append(pressNo).append(" at ").append(pressX).append(' ')
                        .append(pressY).append(": moved ").append(pressMoved)
                        .append(" pad steps, ").append(dragged ? "drag" : !tap ? "no tap" : edge == 0 ? "tap" : "edge ").append(tap && edge != 0
                                ? String.valueOf(edge) : "").append(", finger moves so far ")
                        .append(moves).append(", encoder steps so far ").append(steps).toString();
                pressActive = false;
                if (tap) {
                    tapSent = true;
                    tapAt = now;
                    int key = arrowKey(edge);
                    if (key != 0) {
                        arrow = key;
                        cursorUp = false; // the focus is in use: hide at once
                        hideNow = true;
                    } else if (edge == 0 || cursorUp) {
                        // the middle, or a corner while the cursor shows
                        if (dragMode != DRAG_TAP_TAP) {
                            taps++; // at once: nothing waits for a second press
                        } else if (dragMaybe) {
                            taps += heldClicks + 1; // a double tap: both clicks now
                            heldClicks = 0;
                        } else {
                            heldClicks++; // waits for a drag
                            heldAt = now;
                        }
                        cursorUp = true;
                    }
                    // what the finger rolled while tapping does not count
                    moveX -= touchX;
                    moveY -= touchY;
                } else if (dragMaybe && !dragged) {
                    taps += heldClicks; // neither a click nor a drag: the first click goes
                    heldClicks = 0;
                    moveX += heldMoveX;
                    moveY += heldMoveY;
                }
                dragMaybe = false;
                heldMoveX = heldMoveY = 0;
                touchX = touchY = 0;
            } else if (id == TOUCH_TAPPED) {
                // after the release; an edge press is an arrow or nothing, never a click
                if (arrowKey(edge) == 0 && (!tapSent || AaUnit.kind() == AaUnit.NEW && now - tapAt > TAPPED_AGAIN_MS)) {
                    tapSent = true;
                    tapAt = now;
                    taps++;
                    cursorUp = true;
                    line = cat("tap from the pad's TAPPED, press ", new Integer(pressNo));
                }
            }
            // hidden stays hidden: a later event (the pad's TAPPED, a hover) must not keep it for HIDE_MS
            lastUse = hideNow || !cursorUp ? now - HIDE_MS : now;
            wantApply = true;
            WAKE.notifyAll();
        }
        if (line != null) {
            log(line);
        }
        return false;
    }

    /* Whether the press now on the pad becomes a drag if it stays still
       (drag mode 1). A newer pad may sit on the knob and says "pressed" at every
       touch: no grab by a finger that rests there while the cursor is hidden,
       around a turn of the knob, or with a second finger. Under WAKE. */
    private static boolean mayGrab() {
        if (dragMode != DRAG_HOLD || !pressActive || dragging || tapSent || edge != 0) {
            return false;
        }
        return AaUnit.kind() != AaUnit.NEW ? pressMoved <= TAP_SLOP
                : pressMoved <= ABS_SLOP && !absMulti && pressDotUp && lastPress - knobAt > KNOB_MS;
    }

    private static long holdMs() {
        return AaUnit.kind() == AaUnit.NEW ? HOLD_NEW_MS : HOLD_MS;
    }

    /* A finger's position on the pad (newer units): its way since the last one
       moves the cursor, right and down as on the pad. Under WAKE; a line for
       the log or null. */
    private static String position(int x, int y, int fingers, long now) {
        long dt = now - absAt;
        absMulti |= fingers > 1;
        if (!absValid || fingers != 1 || dt < 0 || dt > ABS_GAP_MS || now - knobAt < KNOB_MS) {
            if (!absValid) {
                absFrom = x;
                absFromY = y;
            }
            absValid = true;
            absX = x;
            absY = y;
            absAt = now;
            return null;
        }
        int per = AaUnit.perStep(), dx = x - absX, dy = y - absY;
        absX = x;
        absY = y;
        absAt = now;
        // the gain is by speed: steps in the time the older pads take for a report
        int ms = dt < 10 ? 10 : (int) dt;
        int g = gain(Math.max(abs(dx), abs(dy)) * 100 / per * REPORT_MS / ms);
        int mx = dx * 100 / per * g + dx * 100 % per * g / per, my = dy * 100 / per * g + dy * 100 % per * g / per;
        boolean held = dragMaybe && !dragging; // not yet: it may still be a click
        if (held) {
            heldMoveX += mx;
            heldMoveY += my;
        } else {
            moveX += mx;
            moveY += my;
        }
        if (pressActive) {
            if (!held) {
                touchX += mx;
                touchY += my;
            }
            int far = (abs(x - absFrom) + abs(y - absFromY)) * 100 / per;
            if (far > pressMoved) {
                pressMoved = far;
            }
            if (held && pressMoved > ABS_SLOP && !absMulti && !tapSent) {
                dragging = dragDown = true; // the finger goes down where the cursor stood
                heldClicks = 0;
                moveX += heldMoveX;
                moveY += heldMoveY;
                heldMoveX = heldMoveY = 0;
            }
        }
        moves++;
        if (firstMoveLogged) {
            return null;
        }
        firstMoveLogged = true;
        return new StringBuffer(96).append("first finger move: positions, keypanel type ").append(AaUnit.pad)
                .append(", now ").append(x).append(' ').append(y).append(", by ").append(dx).append(' ').append(dy)
                .append(" in ").append(dt).append(" ms, cursor ").append(mx / 100).append(' ').append(my / 100)
                .append(" px").toString();
    }

    /* The touchpad's keys: kept, and encoder steps move the cursor. */
    private static boolean key(KeyEvent e) {
        int id = e.getID(), code = e.getKeyCode();
        boolean encoder = id == KEY_TURNED && (code == KEY_TP_ENCODER_X || code == KEY_TP_ENCODER_Y);
        long now = System.currentTimeMillis();
        boolean pressJoystick;
        synchronized (WAKE) {
            if ((id == KEY_PRESSED || id == KEY_TURNED) && code == KEY_KNOB) {
                knobAt = now;
                if (cursorUp && !pressActive) {
                    cursorUp = false;
                    heldClicks = 0; // the knob instead: no click under a hidden cursor
                    lastUse = now - HIDE_MS; // the focus is in use: hide at once
                    WAKE.notifyAll();
                }
            }
            // newer pads say "pressed" at every touch, and the joystick is its own
            pressJoystick = AaUnit.kind() != AaUnit.NEW && id == KEY_MOVED && now - lastPress >= 0 && now - lastPress < JOYSTICK_AFTER_MS;
            if (id == KEY_MOVED && pressActive) {
                int dir = intOf(e, "getDirection", 0);
                if (pressJoystick) {
                    edge = edgeMode == 0 || edgeMode == 1 && pressDotUp ? 0 : dir;
                    if (edge == 0 && !cursorUp) {
                        cursorUp = true; // a touch in the middle shows it
                        wantApply = true;
                        WAKE.notifyAll();
                    }
                    if (edge != 0 && dragMaybe && !dragging) {
                        dragMaybe = false; // an edge: no drag, the held click goes now
                        taps += heldClicks;
                        heldClicks = 0;
                        moveX += heldMoveX;
                        moveY += heldMoveY;
                        heldMoveX = heldMoveY = 0;
                        wantApply = true;
                        WAKE.notifyAll();
                    }
                } else if (dir != 0) {
                    tapSent = true; // the joystick was pushed: no click on top
                    tapAt = now;
                }
            }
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
                cursorUp = true;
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
            phone = choice(AaUnit.phoneModel());
        } catch (Throwable ignored) {
            // as not shown
        }
        boolean aaNow = screen == AaUnit.aaScreen() && phone == PHONE_AA;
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
                    heldClicks = 0;
                    dragMaybe = false;
                    if (dragging) {
                        dragging = false;
                        dragUp = true; // never leave the phone a finger down
                        wantApply = true;
                    }
                }
                WAKE.notifyAll();
            }
        }
        if (changed) {
            log(new StringBuffer(80).append("android auto screen: ").append(aaNow ? "up" : "left").append(" (screen ")
                    .append(screen).append(", phone ").append(phone).append(')').toString());
        }
        return aaNow;
    }

    // ------------------------------------------------------------ the HMI thread's side

    public void hmiRun(int job) {
        if (job == JOB_RESTORE) {
            synchronized (WAKE) {
                cursorUp = false;
            }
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
        boolean pan, up, down, lift;
        int dx, dy, n, key;
        Object r;
        synchronized (WAKE) {
            pan = wantPan && onAA;
            wantPan = false;
            down = dragDown;
            lift = dragUp;
            dragDown = dragUp = false;
            dx = moveX;
            dy = moveY;
            n = taps;
            key = arrow;
            up = cursorUp;
            moveX = moveY = taps = arrow = 0;
            r = receiver;
        }
        if (!on) {
            synchronized (WAKE) {
                gliding = false;
            }
            drag(ACTION_UP, dragLastX, dragLastY); // switched off mid-drag: lift the finger
            return;
        }
        if (pan) {
            pan();
        }
        if (AaUnit.kind() == AaUnit.NEW && !AaUnit.sized) {
            AaTouchView.size();
        }
        if (placedW != AaUnit.width) { // first use, or the size came later
            placedW = AaUnit.width;
            drawnX = cursorX = (AaUnit.left + AaUnit.right) * 50;
            drawnY = cursorY = (AaUnit.top + AaUnit.bottom) * 50;
        }
        if (down) {
            drag(ACTION_DOWN, cursorX / 100, cursorY / 100); // before this frame's moves
        }
        long now = System.currentTimeMillis();
        boolean stood = drawnX == cursorX && drawnY == cursorY;
        cursorX = clamp(cursorX + dx, AaUnit.left * 100, AaUnit.right * 100);
        cursorY = clamp(cursorY + dy, AaUnit.top * 100, AaUnit.bottom * 100);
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
        if (dragOn) {
            if (lift) {
                drawnX = cursorX; // the finger comes up where the cursor ends
                drawnY = cursorY;
            }
            if (drawnX / 100 != dragLastX || drawnY / 100 != dragLastY) {
                drag(ACTION_MOVE, drawnX / 100, drawnY / 100);
            }
            if (lift) {
                drag(ACTION_UP, dragLastX, dragLastY);
            }
        }
        if (key != 0) {
            arrow(key);
        }
        if (!up) { // nothing to draw: the place is only kept
            drawnX = cursorX;
            drawnY = cursorY;
            synchronized (WAKE) {
                gliding = false;
            }
            return;
        }
        if (n > 0) {
            tapPopAt = now; // the clicks below: the dot grows for a moment
        }
        boolean pop = tapPopAt != 0 && now - tapPopAt < TAP_POP_MS && now >= tapPopAt;
        if (!pop) {
            tapPopAt = 0;
        }
        int dot = dragOn ? AaTouchView.DOT_GRAB : pop ? AaTouchView.DOT_TAP : (int) AaTouchView.DOT;
        AaTouchView.show(drawnX / 100, drawnY / 100, AaDayNight.nightLook(), dot, r); // CLUSTERMAP_AA_TOUCH_LOOK
        int ms = (int) (System.currentTimeMillis() - now);
        frames++;
        drawMs += ms;
        if (ms > drawMax) {
            drawMax = ms;
        }
        for (int i = 0; i < n; i++) {
            tap(cursorX / 100, cursorY / 100);
        }
        boolean more = drawnX != cursorX || drawnY != cursorY || tapPopAt != 0; // a pop ends in a frame of its own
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
            if (!padThere(kbd)) {
                return;
            }
            Class kc = Class.forName("de.audi.atip.hmi.KbdService");
            int before = ((Integer) kc.getMethod("getRecognizerMode", new Class[0])
                    .invoke(kbd, new Object[0])).intValue(), mode = AaUnit.padMode();
            if (before == mode) {
                return;
            }
            if (!panSet) {
                prevMode = before;
            }
            Object ok = setMode(kc, kbd, mode);
            panSet = true;
            log(new StringBuffer(64).append("keypanel mode ").append(before).append(" -> ").append(mode)
                    .append(" (map panning): ")
                    .append(ok).toString());
        } catch (Throwable t) {
            log(cat("keypanel: ", t));
        }
    }

    private static Object setMode(Class kc, Object kbd, int mode) throws Exception {
        if (AaUnit.kind() == AaUnit.NEW) {
            return kc.getMethod("setRecognizerMode", new Class[] {Integer.TYPE})
                    .invoke(kbd, new Object[] {new Integer(mode)});
        }
        return kc.getMethod("setRecognizerMode",
                new Class[] {Integer.TYPE, Class.forName("de.audi.atip.hmi.KbdGenericSettings")})
                .invoke(kbd, new Object[] {new Integer(mode), null});
    }

    /* In NEW: which control panel it is, and whether that has a touchpad (the
       stock Android Auto settings say yes for every car). */
    private static boolean padThere(Object kbd) {
        if (AaUnit.kind() != AaUnit.NEW) {
            return true;
        }
        AaUnit.pad = intOf(kbd, "getCurrentKeyboardType", 0);
        if (!padLogged && AaUnit.pad != 0) {
            padLogged = true;
            log(new StringBuffer(80).append("keypanel: type ").append(AaUnit.pad).append(AaUnit.knobOnly()
                    ? ", no touchpad: the cursor has nothing to follow" : ", with a touchpad").toString());
        }
        return !AaUnit.knobOnly();
    }

    /** Whether this unit can have the cursor, as far as is known yet. */
    static boolean possible() {
        if (AaUnit.kind() == AaUnit.NONE) {
            return false;
        }
        try {
            Object kbd = kbd();
            return kbd == null || padThere(kbd);
        } catch (Throwable t) {
            return true; // not up yet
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
            if (now == AaUnit.padMode() && prevMode >= 0) {
                Object ok = setMode(kc, kbd, prevMode);
                log(new StringBuffer(64).append("keypanel mode ").append(now).append(" -> ").append(prevMode).append(" (put back): ")
                        .append(ok).toString());
            } else {
                log(cat("keypanel mode left as it is: ", new Integer(now)));
            }
        } catch (Throwable t) {
            log(cat("keypanel: ", t));
        }
    }

    /* A touchscreen press and release at x, y of the display. */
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

    /* The drag's finger, as a touchscreen's: down, moved, up (HMI thread). */
    private static void drag(int action, int x, int y) {
        if (dragFailed || action != ACTION_DOWN && !dragOn) {
            return;
        }
        try {
            post(action, x, y);
            dragLastX = x;
            dragLastY = y;
            if (action == ACTION_DOWN) {
                dragOn = true;
                dragMoves = 0;
                log(new StringBuffer(48).append("drag: down at ").append(x).append(' ').append(y).toString());
            } else if (action == ACTION_MOVE) {
                dragMoves++;
            } else {
                dragOn = false;
                log(new StringBuffer(64).append("drag: up at ").append(x).append(' ').append(y).append(", ")
                        .append(dragMoves).append(" moves sent").toString());
            }
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException
                    ? ((java.lang.reflect.InvocationTargetException) t).getTargetException() : t;
            dragFailed = true;
            dragOn = false;
            log(cat("drag failed, no more drags until the next start: ", c));
        }
    }

    /* JoystickEvent's direction as Android's key, as stock's key controller
       has it: N up, E right, S down, W left; a corner is none. */
    private static int arrowKey(int dir) {
        return dir == 2 ? 19 : dir == 4 ? 22 : dir == 6 ? 20 : dir == 8 ? 21 : 0;
    }

    /* An arrow for Android Auto's focus, pressed and released. */
    private static void arrow(int key) {
        try {
            connect();
            postButton.invoke(aa, new Object[] {new Integer(key), new Integer(ACTION_DOWN)});
            postButton.invoke(aa, new Object[] {new Integer(key), new Integer(ACTION_UP)});
            log(cat("arrow sent, key ", new Integer(key)));
        } catch (Throwable t) {
            log(cat("arrow failed: ", t instanceof java.lang.reflect.InvocationTargetException
                    ? ((java.lang.reflect.InvocationTargetException) t).getTargetException() : t));
        }
    }

    private static void connect() throws Exception {
        Class tc = Class.forName("org.dsi.ifc.androidauto2.TouchEvent");
        if (aa == null) {
            aa = service("org.dsi.ifc.androidauto2.DSIAndroidAuto2");
            if (aa == null) {
                throw new IllegalStateException("no DSIAndroidAuto2 service");
            }
            postTouch = Class.forName("org.dsi.ifc.androidauto2.DSIAndroidAuto2").getMethod("postTouchEvent",
                    new Class[] {Integer.TYPE, Array.newInstance(tc, 0).getClass(), Integer.TYPE, Integer.TYPE});
            postButton = Class.forName("org.dsi.ifc.androidauto2.DSIAndroidAuto2").getMethod("postButtonEvent",
                    new Class[] {Integer.TYPE, Integer.TYPE});
            log(cat("android auto service: ", aa.getClass().getName()));
        }
    }

    private static void post(int action, int x, int y) throws Exception {
        connect();
        Class tc = Class.forName("org.dsi.ifc.androidauto2.TouchEvent");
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

    private static int clamp(int v, int from, int to) {
        return v < from ? from : v >= to ? to - 1 : v;
    }

    /* The key's source, by name: the newer builds' KeyEvent (AU37x, AUG22,
     * AU43x, AU62x, AU276) has none, and then dflt. */
    static int keySource(Object e, int dflt) {
        return intOf(e, "getKeySource", dflt);
    }

    static int intOf(Object o, String getter, int dflt) {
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
        return AaUnit.framework();
    }

    private static Object hmiService() throws Exception {
        Object fw = framework();
        return fw == null ? null : Class.forName("de.audi.atip.base.IFrameworkAccess")
                .getMethod("getHMIService", new Class[0]).invoke(fw, new Object[0]);
    }

    private static int screen() throws Exception {
        Object s = hmiService();
        if (s != null && AaUnit.kind() == AaUnit.NEW) {
            Object w = Class.forName("de.audi.atip.hmi.HMIService").getMethod("getRootWindow",
                    new Class[] {Integer.TYPE}).invoke(s, new Object[] {new Integer(TERMINAL)});
            Object now = w == null ? null : Class.forName("de.audi.atip.hmi.IRootWindow")
                    .getMethod("getCurrentScreen", new Class[0]).invoke(w, new Object[0]);
            return now == null ? -1 : ((Integer) Class.forName("de.audi.atip.hmi.view.Screen")
                    .getMethod("getID", new Class[0]).invoke(now, new Object[0])).intValue();
        }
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
    private static String dragName(int mode) {
        return mode == DRAG_HOLD ? "hold still, then move (clicks at once)"
                : mode == DRAG_TAP_TAP ? "tap, then press and move (clicks wait)" : "off (clicks at once)";
    }

    private static String edgeName(int mode) {
        return mode == 2 ? "focus arrow always, hides the cursor"
                : mode == 1 ? "focus arrow only while no cursor shows" : "no arrows, it clicks";
    }

    /* A one-digit setting; dflt when it is missing or not a digit. */
    private static int digit(String conf, String key, int dflt) {
        int i = conf.startsWith(key) ? 0 : conf.indexOf(cat("\n", key));
        if (i < 0) {
            return dflt;
        }
        i = conf.indexOf('=', i) + 1;
        char c = i < conf.length() ? conf.charAt(i) : ' ';
        return c >= '0' && c <= '9' ? c - '0' : dflt;
    }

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
