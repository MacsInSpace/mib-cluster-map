package de.audi.atip.hmi.event;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;

import local.clustermap.AaTouch;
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
 * Every touchpad event (TouchEvent) and key event goes through
 * ATIPEvent.dispatch(), which calls intercept(). While Android Auto is on the
 * centre screen (screen 240000, model 1122 not CarPlay):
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
public final class TouchCursor {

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

    private static volatile int windowX = 0;
    private static volatile int windowY = 0;
    private static volatile int windowWidth = 800;
    private static volatile int windowHeight = 480;
    private static volatile boolean modeSet = false;

    // Only used on the HMI thread
    private static boolean modeLost = false;
    private static boolean lastOnAA = false;
    private static int cursorX = 400;
    private static int cursorY = 240;
    private static long lastPress = 0;
    private static int pressMovePx = 0;
    private static boolean pressActive = false;
    private static boolean tapSentForPress = false;
    private static boolean failureLogged = false;
    private static boolean tapLogged = false;
    private static boolean releaseTapLogged = false;
    private static boolean modeLogged = false;
    private static boolean offLogged = false;
    private static boolean pressedLogged = false;
    private static boolean movedLogged = false;
    private static boolean themeLogged = false;

    private TouchCursor() {
    }

    /** Handles the event; true means it must not be dispatched. Never throws. */
    static boolean intercept(ATIPEvent event) {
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
            if (!failureLogged) {
                failureLogged = true;
                log("event handling failed", t);
            }
        }
        return false;
    }

    private static boolean onTouch(TouchEvent event) {
        ATIPEventListener receiver = event.getReceiver();
        if (!isCursorScreen(event)) {
            TouchCursorView.hide(receiver);
            return false;
        }
        int id = event.getID();
        if (id == TOUCH_PAD_CHARS_RECOGNIZED || id == TOUCH_PAD_APPROACHED || id == TOUCH_PAD_ABANDONED) {
            if (!modeSet) {
                applyMode(event);
            }
            return false;
        }
        if (id == TOUCH_PAD_PRESSED) {
            if (!pressedLogged) {
                pressedLogged = true;
                log(new StringBuffer("first touchpad press on AA screen, night=")
                        .append(AaTouch.nightState()).toString());
            }
            lastPress = System.currentTimeMillis();
            pressMovePx = 0;
            pressActive = true;
            tapSentForPress = false;
            applyMode(event);
            showCursor(receiver);
        } else if (id == TOUCH_PAD_MOVED_REL) {
            if (!movedLogged) {
                movedLogged = true;
                log(new StringBuffer("first touchpad move x=").append(event.getX())
                        .append(" y=").append(event.getY()).toString());
            }
            int dx = step(event.getX());
            int dy = step(event.getY());
            if (pressActive) {
                pressMovePx += abs(dx) + abs(dy);
            }
            cursorX = clamp(cursorX + dx, windowWidth);
            cursorY = clamp(cursorY + dy, windowHeight);
            showCursor(receiver);
        } else if (id == TOUCH_PAD_RELEASED) {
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
        } else if (id == TOUCH_PAD_TAPPED) {
            if (!tapSentForPress) {
                tapSentForPress = true;
                showCursor(receiver);
                tap();
            }
        }
        return true;
    }

    private static boolean onKey(KeyEvent event) {
        if (!isCursorScreen(event)) {
            TouchCursorView.hide(event.getReceiver());
            return false;
        }
        if (!modeSet) {
            applyMode(event);
        }
        int code = event.getKeyCode();
        boolean encoder = code == KEY_TP_ENCODER_X || code == KEY_TP_ENCODER_Y;
        if (encoder) {
            // Only the terminal mode app's modes send these: switch again on the next press
            modeLost = true;
        }
        long sincePress = System.currentTimeMillis() - lastPress;
        boolean pressJoystick = event instanceof JoystickEvent && sincePress >= 0
                && sincePress < JOYSTICK_AFTER_PRESS_MS;
        return event.getKeySource() == KBD_TOUCHPAD || encoder || pressJoystick;
    }

    /** True while the cursor is on and the Android Auto screen (not CarPlay) is showing. */
    private static boolean isCursorScreen(ATIPEvent event) {
        int screen = screenOf(event);
        boolean on = screen == AA_SCREEN && activePhone(event) != 1;
        if (on && !AaTouch.touchCursorEnabled()) {
            if (!offLogged) {
                offLogged = true;
                log("switch is off (CLUSTERMAP_AA_TOUCH_CURSOR not 1)");
            }
            on = false;
        }
        if (on && !lastOnAA) {
            // Other screens set their own keypanel modes
            modeSet = false;
        }
        lastOnAA = on;
        return on;
    }

    /** The active smartphone model: 0 none, 1 CarPlay, 2 Android Auto, -1 unknown. */
    private static int activePhone(ATIPEvent event) {
        try {
            ATIPEventListener receiver = event.getReceiver();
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
        if (isCursorScreen(event) && !modeSet) {
            applyMode(event);
        }
    }

    /** Switches the keypanel to map panning, once per visit or after the terminal mode app reset it. */
    private static void applyMode(ATIPEvent event) {
        if (modeSet && !modeLost) {
            return;
        }
        ATIPEventListener receiver = event.getReceiver();
        if (!(receiver instanceof AbstractWindow)) {
            return;
        }
        modeSet = true;
        modeLost = false;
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
    }

    private static void tap() {
        try {
            AaTouch.tap(cursorX, cursorY);
            if (!tapLogged) {
                tapLogged = true;
                log(new StringBuffer("first tap sent at ").append(cursorX).append(',').append(cursorY).toString());
            }
        } catch (Throwable t) {
            if (!failureLogged) {
                failureLogged = true;
                log("touch send failed", t);
            }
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

    private static int screenOf(ATIPEvent event) {
        ATIPEventListener receiver = event.getReceiver();
        if (receiver instanceof IRootWindow) {
            Screen screen = ((IRootWindow) receiver).getCurrentScreen();
            if (screen != null) {
                return screen.getID();
            }
        }
        return -1;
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
}
