package de.audi.atip.hmi.event;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;

import local.clustermap.AaTouch;
import local.clustermap.Hmi;
import local.clustermap.TouchCursorFilter;
import de.audi.atip.hmi.IHMIServiceApp;
import de.audi.atip.hmi.IRootWindow;
import de.audi.atip.hmi.KbdService;
import de.audi.atip.hmi.modelaccess.ChoiceModelApp;
import de.audi.atip.hmi.view.Screen;
import de.audi.tghu.fwhmi.AbstractWindow;

/**
 * AATOUCH: the MMI touchpad moves a cursor on the Android Auto screen, and a
 * tap touches the phone's screen where the cursor is, like MIB2-Patcher's
 * TOUCHCURSOR does for CarPlay. New class, not part of lsd.jxe.
 *
 * How: TouchCursorFilter is put at the head of the HMI event queue's filter
 * chain (since reworked against the maintainer's rule 9 review: no stock
 * class is replaced). The filter asks intercept() about every event while
 * the event is being queued, so intercept() only decides and queues the
 * work; every change to the keypanel, the cursor or the phone touch runs on
 * the HMI thread through Hmi.post.
 *
 * While Android Auto is on the centre screen (screen 240000, model 1122 not
 * CarPlay):
 * - As soon as the AA screen is up the keypanel is switched to map panning
 *   (6), which sends TOUCH_PAD_MOVED_REL finger moves instead of encoder/zone
 *   keys, so the first swipe moves the cursor.
 * - MOVED_REL steps move the cursor (TouchCursorView); a tap is sent to the
 *   phone as a touchscreen press and release at the cursor (AaTouch). The
 *   cursor colour follows the car's day/night mode (AaTouch.isNight()).
 * - Touchpad keys and the joystick event of a press near the pad edge are
 *   swallowed, so the Android Auto focus does not move as well. The knob,
 *   select press, BACK and the four soft keys work as stock.
 * Everywhere else, and when off, every event passes as stock.
 *
 * Off by default: CLUSTERMAP_AA_TOUCH_CURSOR=1 (or on) in
 * /mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf switches it on;
 * /tmp/clustermap-aa-touch-off also turns it off.
 * Log: /mnt/persist/aa_touchcursor.log, at most 64 KiB.
 */
public final class TouchCursor implements Runnable {

    private static final String LOG_FILE = "/mnt/persist/aa_touchcursor.log";
    private static final long MAX_LOG_SIZE = 65536;

    // Screen ID of the terminal mode (Android Auto / CarPlay) screen
    private static final int AA_SCREEN = 240000;
    // KbdService.RECOGNIZERMODE_MAP_PANNING, which sends finger moves
    private static final int MODE_MAP_PANNING = 6;
    // Cursor pixels per touchpad step, as a fraction
    private static final int CURSOR_GAIN_TIMES = 5;
    private static final int CURSOR_GAIN_DIVIDE = 2;
    // The joystick event of a press near the pad edge comes about 20 ms after the press
    private static final long JOYSTICK_AFTER_PRESS_MS = 150;
    // A tap moves the cursor less than this; a swipe moves it further and
    // must not click on release. The touchpad's own TAPPED gesture can lag
    // after a swipe, so a tap is also sent on the touchpad RELEASED event.
    private static final int TAP_MOVE_MAX_PX = 12;

    // de.audi.atip.hmi.event.TouchEvent IDs
    private static final int TOUCH_PAD_PRESSED = 10904;
    private static final int TOUCH_PAD_RELEASED = 10905;
    private static final int TOUCH_PAD_TAPPED = 10906;
    private static final int TOUCH_PAD_CHARS_RECOGNIZED = 10908;
    private static final int TOUCH_PAD_APPROACHED = 10909;
    private static final int TOUCH_PAD_ABANDONED = 10910;
    private static final int TOUCH_PAD_MOVED_REL = 10912;

    // de.audi.atip.hmi.event.KeyEvent key source and touchpad encoder keys
    private static final int KBD_TOUCHPAD = 9;
    private static final int KEY_TP_ENCODER_X = 64;
    private static final int KEY_TP_ENCODER_Y = 65;

    // de.audi.atip.hmi.model 1122: 0 none, 1 CarPlay, 2 Android Auto
    private static final int ACTIVE_SMARTPHONE = 1122;

    // HMI-thread work queued by the filter (the filter runs on the posting
    // thread, with the event queue's monitor held).
    private static final int TASK_PRESS = 1;
    private static final int TASK_MOVE = 2;
    private static final int TASK_RELEASE = 3;
    private static final int TASK_TAPPED = 4;
    private static final int TASK_MODE = 5;
    private static final int TASK_HIDE = 6;

    private static final Object MODE_LOCK = new Object();
    private static final Object START_LOCK = new Object();
    private static Thread worker;
    private static boolean filterInstalled = false;
    private static boolean installFailedLogged = false;

    private static volatile int windowX = 0;
    private static volatile int windowY = 0;
    private static volatile int windowWidth = 800;
    private static volatile int windowHeight = 480;
    private static volatile boolean shown = false;
    private static volatile boolean hidePending = false;
    private static volatile long lastPress = 0;

    // Guarded by MODE_LOCK (written by the filter thread and HMI thread).
    private static boolean modeSet = false;
    private static boolean modeLost = false;
    private static boolean modePending = false;
    private static boolean lastOnAA = false;

    // Only used on the HMI thread (or the filter thread for the once flags).
    private static volatile boolean offLogged = false;
    private static volatile boolean failureLogged = false;
    private static int cursorX = 400;
    private static int cursorY = 240;
    private static int pressMovePx = 0;
    private static boolean pressActive = false;
    private static boolean tapSentForPress = false;
    private static boolean tapLogged = false;
    private static boolean releaseTapLogged = false;
    private static boolean modeLogged = false;
    private static boolean pressedLogged = false;
    private static boolean movedLogged = false;
    private static boolean themeLogged = false;

    private TouchCursor() {
    }

    /** From the wheel-zoom timer's constructor; starts the filter thread. */
    public static void start() {
        try {
            synchronized (START_LOCK) {
                if (worker != null) {
                    return;
                }
                worker = new Thread(new TouchCursor(), "ClusterMapTouchCursor");
                worker.setDaemon(true);
                worker.setPriority(Thread.MIN_PRIORITY);
                worker.start();
            }
        } catch (Throwable t) {
            noteFailure(t);
        }
    }

    /** Waits until the cursor is switched on, then installs the event filter. */
    public void run() {
        try {
            Thread.sleep(Long.parseLong(System.getProperty("clustermap.aatouch.delay", "1000")));
        } catch (Throwable ignored) {
        }
        while (true) {
            try {
                if (filterInstalled) {
                    return;
                }
                if (AaTouch.touchCursorEnabled() && install()) {
                    return;
                }
                Thread.sleep(2000L);
            } catch (Throwable t) {
                noteFailure(t);
                try {
                    Thread.sleep(10000L);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static boolean install() {
        try {
            Object fw = Class.forName("de.audi.tghu.navi.app.Navigation")
                    .getMethod("getFramework", new Class[0]).invoke(null, new Object[0]);
            if (fw == null) {
                return false;
            }
            Object service = Class.forName("de.audi.atip.base.IFrameworkAccess")
                    .getMethod("getHMIService", new Class[0]).invoke(fw, new Object[0]);
            if (service == null) {
                return false;
            }
            Object admin = Class.forName("de.audi.atip.hmi.HMIService")
                    .getMethod("getEventDispatcherAdmin", new Class[0]).invoke(service, new Object[0]);
            if (admin == null) {
                return false;
            }
            TouchCursorFilter f = new TouchCursorFilter();
            Method add = Class.forName("de.audi.atip.hmi.event.EventDispatcherAdmin")
                    .getMethod("addEventFilter",
                            new Class[] {Class.forName("de.esolutions.fw.util.commons.job.IJobFilter")});
            add.invoke(admin, new Object[] {f});
            filterInstalled = true;
            log(new StringBuffer(96).append("filter installed in ")
                    .append(admin.getClass().getName()).toString());
            return true;
        } catch (Throwable t) {
            if (!installFailedLogged) {
                installFailedLogged = true;
                log("filter not installed", t);
            }
            return false;
        }
    }

    /**
     * Handles the event while it is being queued; true means it must not be
     * dispatched. Runs on the posting thread and never throws.
     */
    public static boolean intercept(ATIPEvent event) {
        if (event == null) {
            return false;
        }
        try {
            if (event instanceof TouchEvent) {
                return onTouch((TouchEvent) event);
            }
            if (event instanceof KeyEvent) {
                return onKey((KeyEvent) event);
            }
            warmUp(event);
        } catch (Throwable t) {
            // Never break event dispatch
            noteFailure(t);
        }
        return false;
    }

    private static boolean onTouch(TouchEvent event) {
        ATIPEventListener receiver = event.getReceiver();
        if (!isCursorScreen(receiver)) {
            hideIfShown(receiver);
            return false;
        }
        int id = event.getID();
        if (id == TOUCH_PAD_CHARS_RECOGNIZED || id == TOUCH_PAD_APPROACHED || id == TOUCH_PAD_ABANDONED) {
            scheduleModeIfUnset(receiver);
            return false;
        }
        if (id == TOUCH_PAD_PRESSED) {
            lastPress = System.currentTimeMillis();
            postTask(TASK_PRESS, receiver, 0, 0);
        } else if (id == TOUCH_PAD_MOVED_REL) {
            postTask(TASK_MOVE, receiver, event.getX(), event.getY());
        } else if (id == TOUCH_PAD_RELEASED) {
            postTask(TASK_RELEASE, receiver, 0, 0);
        } else if (id == TOUCH_PAD_TAPPED) {
            postTask(TASK_TAPPED, receiver, 0, 0);
        }
        return true;
    }

    private static boolean onKey(KeyEvent event) {
        ATIPEventListener receiver = event.getReceiver();
        if (!isCursorScreen(receiver)) {
            hideIfShown(receiver);
            return false;
        }
        if (!modeIsSet()) {
            scheduleModeIfUnset(receiver);
        }
        int code = event.getKeyCode();
        boolean encoder = code == KEY_TP_ENCODER_X || code == KEY_TP_ENCODER_Y;
        if (encoder) {
            // Only the terminal mode app's modes send these: switch again on the next press
            synchronized (MODE_LOCK) {
                modeLost = true;
            }
        }
        long sincePress = System.currentTimeMillis() - lastPress;
        boolean pressJoystick = event instanceof JoystickEvent && sincePress >= 0
                && sincePress < JOYSTICK_AFTER_PRESS_MS;
        return event.getKeySource() == KBD_TOUCHPAD || encoder || pressJoystick;
    }

    /** True while the cursor is on and the Android Auto screen (not CarPlay) is showing. */
    private static boolean isCursorScreen(ATIPEventListener receiver) {
        boolean on = cursorScreenNow(receiver);
        synchronized (MODE_LOCK) {
            if (on && !lastOnAA) {
                // Other screens set their own keypanel modes
                modeSet = false;
            }
            lastOnAA = on;
        }
        return on;
    }

    private static boolean cursorScreenNow(ATIPEventListener receiver) {
        int screen = screenOf(receiver);
        boolean on = screen == AA_SCREEN && activePhone(receiver) != 1;
        if (on && !AaTouch.touchCursorEnabled()) {
            if (!offLogged) {
                offLogged = true;
                log("switch is off (CLUSTERMAP_AA_TOUCH_CURSOR not 1)");
            }
            on = false;
        }
        return on;
    }

    /** The active smartphone model: 0 none, 1 CarPlay, 2 Android Auto, -1 unknown. */
    private static int activePhone(ATIPEventListener receiver) {
        try {
            if (!(receiver instanceof AbstractWindow)) {
                return -1;
            }
            AbstractWindow window = (AbstractWindow) receiver;
            IHMIServiceApp app = window.getFramework().getHmiServiceApp();
            ChoiceModelApp model = app.getChoiceModel(ACTIVE_SMARTPHONE);
            return model == null ? -1 : model.getValue();
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Sets map panning as soon as the AA screen is up, before the first touch: the keypanel
     *  only reports finger moves in that mode from the next gesture after the switch. */
    private static void warmUp(ATIPEvent event) {
        ATIPEventListener receiver = event.getReceiver();
        if (!(receiver instanceof IRootWindow)) {
            // Our own posted RunnableEvent (and non-window events) are not a screen change.
            return;
        }
        if (isCursorScreen(receiver)) {
            scheduleModeIfUnset(receiver);
        }
    }

    private static boolean modeIsSet() {
        synchronized (MODE_LOCK) {
            return modeSet;
        }
    }

    private static void scheduleModeIfUnset(ATIPEventListener receiver) {
        synchronized (MODE_LOCK) {
            if (modeSet || modePending) {
                return;
            }
            modePending = true;
        }
        postTask(TASK_MODE, receiver, 0, 0);
    }

    /** Switches the keypanel to map panning, once per visit or after the terminal mode app reset it. */
    private static void applyMode(ATIPEventListener receiver) {
        synchronized (MODE_LOCK) {
            if (modeSet && !modeLost) {
                return;
            }
        }
        if (!(receiver instanceof AbstractWindow)) {
            return;
        }
        if (!cursorScreenNow(receiver)) {
            return;
        }
        synchronized (MODE_LOCK) {
            if (modeSet && !modeLost) {
                return;
            }
            modeSet = true;
            modeLost = false;
        }
        try {
            AbstractWindow window = (AbstractWindow) receiver;
            KbdService kbd = window.getFramework().getHMIService()
                    .getHMITerminal(window.getTerminalID()).getKbdService();
            // Null settings: KbdHandler uses the defaults of the mode, as for the map screen
            if (!kbd.setRecognizerMode(MODE_MAP_PANNING, null)) {
                if (!modeLogged) {
                    modeLogged = true;
                    log("keypanel did not take map panning mode");
                }
            } else if (!modeLogged) {
                modeLogged = true;
                log("keypanel switched to map panning mode");
            }
        } catch (Throwable t) {
            if (!modeLogged) {
                modeLogged = true;
                log("mode switch failed", t);
            }
        }
    }

    private static void showCursor(ATIPEventListener receiver) {
        if (!themeLogged) {
            themeLogged = true;
            log(new StringBuffer("cursor theme night=").append(AaTouch.nightState()).toString());
        }
        TouchCursorView.show(receiver, windowX + cursorX, windowY + cursorY, AaTouch.isNight());
        shown = true;
    }

    static void noteHidden() {
        shown = false;
    }

    private static void hideIfShown(ATIPEventListener receiver) {
        if (!shown || hidePending) {
            return;
        }
        hidePending = true;
        postTask(TASK_HIDE, receiver, 0, 0);
    }

    private static void tap() {
        try {
            AaTouch.tap(cursorX, cursorY);
            if (!tapLogged) {
                tapLogged = true;
                log(new StringBuffer("first tap sent at ").append(cursorX).append(',').append(cursorY).toString());
            }
        } catch (Throwable t) {
            noteFailure(t);
        }
    }

    private static void postTask(int kind, ATIPEventListener receiver, int a, int b) {
        try {
            Hmi.post(new Task(kind, receiver, a, b));
        } catch (Throwable t) {
            noteFailure(t);
        }
    }

    private static void runTask(int kind, ATIPEventListener receiver, int a, int b) {
        switch (kind) {
            case TASK_PRESS: {
                if (!pressedLogged) {
                    pressedLogged = true;
                    log(new StringBuffer("first touchpad press on AA screen, night=")
                            .append(AaTouch.nightState()).toString());
                }
                pressMovePx = 0;
                pressActive = true;
                tapSentForPress = false;
                applyMode(receiver);
                showCursor(receiver);
                break;
            }
            case TASK_MOVE: {
                if (!movedLogged) {
                    movedLogged = true;
                    log(new StringBuffer("first touchpad move x=").append(a)
                            .append(" y=").append(b).toString());
                }
                int dx = step(a);
                int dy = step(b);
                if (pressActive) {
                    pressMovePx += abs(dx) + abs(dy);
                }
                cursorX = clamp(cursorX + dx, windowWidth);
                cursorY = clamp(cursorY + dy, windowHeight);
                showCursor(receiver);
                break;
            }
            case TASK_RELEASE: {
                boolean click = pressActive && !tapSentForPress && isTapMove(pressMovePx);
                pressActive = false;
                tapSentForPress = true;
                if (click) {
                    showCursor(receiver);
                    if (!releaseTapLogged) {
                        releaseTapLogged = true;
                        log("tap on touchpad release");
                    }
                    tap();
                }
                break;
            }
            case TASK_TAPPED: {
                if (!tapSentForPress) {
                    tapSentForPress = true;
                    showCursor(receiver);
                    tap();
                }
                break;
            }
            case TASK_MODE: {
                synchronized (MODE_LOCK) {
                    modePending = false;
                }
                applyMode(receiver);
                break;
            }
            case TASK_HIDE: {
                hidePending = false;
                TouchCursorView.hide(receiver);
                break;
            }
            default:
                break;
        }
    }

    /** Cursor pixels for one MOVED_REL value, a signed byte (255 is -1). */
    private static int step(int value) {
        int signed = value > 127 ? value - 256 : value;
        // The pad counts the other way round than the screen on both axes
        return -signed * CURSOR_GAIN_TIMES / CURSOR_GAIN_DIVIDE;
    }

    private static int abs(int value) {
        return value < 0 ? -value : value;
    }

    /** True when the finger stayed inside the tap slop since the press. */
    static boolean isTapMove(int movedPx) {
        return movedPx <= TAP_MOVE_MAX_PX;
    }

    private static int clamp(int value, int size) {
        if (value < 0) {
            return 0;
        }
        return value >= size ? size - 1 : value;
    }

    private static int screenOf(ATIPEventListener receiver) {
        if (receiver instanceof IRootWindow) {
            Screen screen = ((IRootWindow) receiver).getCurrentScreen();
            if (screen != null) {
                return screen.getID();
            }
        }
        return -1;
    }

    private static void noteFailure(Throwable t) {
        if (!failureLogged) {
            failureLogged = true;
            log("event handling failed", t);
        }
    }

    /** Appends a message and the stack trace to the log. Never throws. */
    static void log(String message, Throwable t) {
        log(new StringBuffer(message).append(": ").append(t).toString());
        try {
            PrintStream out = new PrintStream(new FileOutputStream(LOG_FILE, true));
            try {
                t.printStackTrace(out);
            } finally {
                out.close();
            }
        } catch (Throwable ignored) {
            // Logging is best effort
        }
    }

    /** Appends a line to the log. Never throws. */
    static void log(String message) {
        try {
            File file = new File(LOG_FILE);
            boolean append = file.length() < MAX_LOG_SIZE;
            FileOutputStream out = new FileOutputStream(file, append);
            try {
                out.write(new StringBuffer(64).append(System.currentTimeMillis()).append(' ')
                        .append(message).append('\n').toString().getBytes("ISO-8859-1"));
            } finally {
                out.close();
            }
        } catch (Throwable t) {
            // Logging is best effort
        }
    }

    private static final class Task implements Runnable {
        private final int kind;
        private final ATIPEventListener receiver;
        private final int a;
        private final int b;

        Task(int kind, ATIPEventListener receiver, int a, int b) {
            this.kind = kind;
            this.receiver = receiver;
            this.a = a;
            this.b = b;
        }

        public void run() {
            try {
                runTask(this.kind, this.receiver, this.a, this.b);
            } catch (Throwable t) {
                noteFailure(t);
            }
        }
    }
}
