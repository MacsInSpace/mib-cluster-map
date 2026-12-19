/*
 * Replacement for the stock de.audi.app.terminalmode.keyevents.TMVirtualButtonListener
 * (AU57x K3341 / K3663). Java 1.2 class library and language only.
 *
 * CLUSTERMAP_SOFTKEY_DPAD=1 (opt-in, default off) makes the four soft keys
 * around the rotary knob (SK_NW, SK_SW, SK_NE, SK_SE; HMI key codes 9, 10, 11,
 * 12) work as a D-pad in Android Auto and CarPlay. Each corner sends both of
 * its directions as two press+release ticks, so one press changes zones:
 *   top-left      (9)  = LEFT  then UP
 *   top-right     (11) = RIGHT then UP
 *   bottom-left   (10) = LEFT  then DOWN
 *   bottom-right  (12) = RIGHT then DOWN
 * Off: stock mapping (NW = SOFTKEY_WEST, NE = SOFTKEY_EAST, SW/SE dropped).
 * /tmp/clustermap-softkeys.log records the keys while the option is on.
 */
package de.audi.app.terminalmode.keyevents;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;

import de.audi.app.terminalmode.ITerminalLogger;
import de.audi.app.terminalmode.ITerminalModeComponent;
import de.audi.app.terminalmode.ITerminalModeConfiguration;
import de.audi.app.terminalmode.keyevents.ITerminalModeDSIKeyEventsController;
import de.audi.app.terminalmode.keyevents.Key;
import de.audi.app.terminalmode.keyevents.KeyState;
import de.audi.app.terminalmode.keyevents.NullTerminalModeDSIKeyEventsController;
import de.audi.atip.hmi.HMIService;
import de.audi.atip.hmi.model.VirtualButtonListener;
import de.audi.atip.log.LogChannel;

public class TMVirtualButtonListener
implements VirtualButtonListener,
ITerminalModeComponent {
    private static final String LOGCLASS = "TMVirtualButtonListener";
    protected final LogChannel logger;
    private final HMIService terminalModeContext;
    private final NullTerminalModeDSIKeyEventsController nullKeyEventListener;
    protected volatile ITerminalModeDSIKeyEventsController keyEventListener;
    private final int decrementMultiplier;
    private final int incrementMultiplier;
    private final ITerminalModeConfiguration configuration;

    public TMVirtualButtonListener(ITerminalLogger iTerminalLogger, ITerminalModeConfiguration iTerminalModeConfiguration, HMIService hMIService) {
        this.logger = iTerminalLogger.hmi();
        this.configuration = iTerminalModeConfiguration;
        this.terminalModeContext = hMIService;
        this.nullKeyEventListener = new NullTerminalModeDSIKeyEventsController(iTerminalLogger.hmi());
        this.keyEventListener = this.nullKeyEventListener;
        this.decrementMultiplier = this.configuration.isKnobDirectionInverted() ? -1 : 1;
        this.incrementMultiplier = this.configuration.isKnobDirectionInverted() ? 1 : -1;
    }

    public void init() {
        this.logger.log(100000000, 943, (Object)LOGCLASS);
        if (this.configuration.hasTwoVirtualButtonModels()) {
            this.terminalModeContext.getVirtualButtonModel(240001).setVirtualButtonListener((VirtualButtonListener)this);
        }
        this.terminalModeContext.getVirtualButtonModel(240022).setVirtualButtonListener((VirtualButtonListener)this);
    }

    public void deinit() {
        this.logger.log(1000000, 5909, (Object)LOGCLASS);
        if (this.configuration.hasTwoVirtualButtonModels()) {
            this.terminalModeContext.getVirtualButtonModel(240001).setVirtualButtonListener(null);
        }
        this.terminalModeContext.getVirtualButtonModel(240022).setVirtualButtonListener(null);
    }

    public void decrement(int n, int n2, int n3) {
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 944, (Object)LOGCLASS, (Object)String.valueOf(n2), (Object)String.valueOf(n));
        }
        this.keyEventListener.updateRotary(n2 * this.decrementMultiplier);
    }

    public void increment(int n, int n2, int n3) {
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 945, (Object)LOGCLASS, (Object)String.valueOf(n2), (Object)String.valueOf(n));
        }
        this.keyEventListener.updateRotary(n2 * this.incrementMultiplier);
    }

    public void keyPressed(int n, int n2, int n3) {
        Key key;
        if (240022 == n && this.configuration.hasTwoVirtualButtonModels()) {
            return;
        }
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 946, (Object)LOGCLASS, (Object)String.valueOf(n2), (Object)String.valueOf(n));
        }
        if (dpadOn()) {
            logKey("P", n, n2);
            if (n2 >= 9 && n2 <= 12) {
                sendCorner(n2);
                return;
            }
        }
        if (null != (key = this.getKey(n2))) {
            this.keyEventListener.updateKey(key, KeyState.PRESSED);
        }
    }

    public void keyReleased(int n, int n2, int n3) {
        Key key;
        if (240022 == n && this.configuration.hasTwoVirtualButtonModels()) {
            return;
        }
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 947, (Object)LOGCLASS, (Object)String.valueOf(n2), (Object)String.valueOf(n));
        }
        if (dpadOn()) {
            logKey("R", n, n2);
            if (n2 >= 9 && n2 <= 12) {
                return;
            }
        }
        if (null != (key = this.getKey(n2))) {
            this.keyEventListener.updateKey(key, KeyState.RELEASED);
        }
    }

    public void keyTyped(int n, int n2, int n3) {
        if (240022 == n && this.configuration.hasTwoVirtualButtonModels()) {
            return;
        }
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 948, (Object)LOGCLASS, (Object)String.valueOf(n2), (Object)String.valueOf(n));
        }
    }

    public void keyLongTyped(int n, int n2, int n3) {
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 949, (Object)LOGCLASS, (Object)String.valueOf(n2), (Object)String.valueOf(n));
        }
    }

    public void stickN(int n, int n2) {
        if (240022 == n && this.configuration.hasTwoVirtualButtonModels()) {
            return;
        }
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 950, (Object)LOGCLASS);
        }
        if (dpadOn()) {
            logKey("JN", n, n2);
        }
        this.keyEventListener.updateKey(Key.JS_NORTH, KeyState.PRESSED);
        this.keyEventListener.updateKey(Key.JS_NORTH, KeyState.RELEASED);
    }

    public void stickNW(int n, int n2) {
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 951, (Object)LOGCLASS);
        }
    }

    public void stickW(int n, int n2) {
        if (240022 == n && this.configuration.hasTwoVirtualButtonModels()) {
            return;
        }
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 952, (Object)LOGCLASS);
        }
        if (dpadOn()) {
            logKey("JW", n, n2);
        }
        this.keyEventListener.updateKey(Key.JS_WEST, KeyState.PRESSED);
        this.keyEventListener.updateKey(Key.JS_WEST, KeyState.RELEASED);
    }

    public void stickSW(int n, int n2) {
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 953, (Object)LOGCLASS);
        }
    }

    public void stickS(int n, int n2) {
        if (240022 == n && this.configuration.hasTwoVirtualButtonModels()) {
            return;
        }
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 954, (Object)LOGCLASS);
        }
        if (dpadOn()) {
            logKey("JS", n, n2);
        }
        this.keyEventListener.updateKey(Key.JS_SOUTH, KeyState.PRESSED);
        this.keyEventListener.updateKey(Key.JS_SOUTH, KeyState.RELEASED);
    }

    public void stickSE(int n, int n2) {
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 955, (Object)LOGCLASS);
        }
    }

    public void stickE(int n, int n2) {
        if (240022 == n && this.configuration.hasTwoVirtualButtonModels()) {
            return;
        }
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 956, (Object)LOGCLASS);
        }
        if (dpadOn()) {
            logKey("JE", n, n2);
        }
        this.keyEventListener.updateKey(Key.JS_EAST, KeyState.PRESSED);
        this.keyEventListener.updateKey(Key.JS_EAST, KeyState.RELEASED);
    }

    public void stickNE(int n, int n2) {
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 957, (Object)LOGCLASS);
        }
    }

    public void stickIdle(int n, int n2) {
        if (240022 == n && this.configuration.hasTwoVirtualButtonModels()) {
            return;
        }
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 958, (Object)LOGCLASS);
        }
        this.keyEventListener.updateKey(Key.JS_MIDDLE, KeyState.PRESSED);
        this.keyEventListener.updateKey(Key.JS_MIDDLE, KeyState.RELEASED);
    }

    public void touchPadPositionMoved(int n, int n2, int n3, int n4, int n5, int n6) {
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 959, (Object)LOGCLASS);
        }
    }

    public void touchPadReleased(int n, int n2, int n3) {
    }

    public void touchPadPressed(int n, int n2, int n3) {
    }

    public void touchScreenMoved(int n, int n2, int n3, int n4, int n5, int n6) {
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 960, (Object)LOGCLASS);
        }
    }

    public void touchScreenPressed(int n, int n2, int n3, int n4) {
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 961, (Object)LOGCLASS);
        }
    }

    public void touchScreenLongPressed(int n, int n2, int n3, int n4) {
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 962, (Object)LOGCLASS);
        }
    }

    public void touchScreenReleased(int n, int n2, int n3, int n4) {
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 963, (Object)LOGCLASS);
        }
    }

    public void touchScreenDoubleClick(int n, int n2, int n3, int n4) {
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 964, (Object)LOGCLASS);
        }
    }

    public void touchScreenPinch(int n, float f, int n2, int n3, int n4) {
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 965, (Object)LOGCLASS);
        }
    }

    public void touchScreenRotate(int n, short s, int n2) {
        if (this.logger.isDebug2()) {
            this.logger.log(100000000, 966, (Object)LOGCLASS);
        }
    }

    private Key getKey(int n) {
        switch (n) {
            case 17: {
                return Key.DDS_SELECT;
            }
            case 15: {
                return Key.BACK;
            }
            case 9: {
                return Key.SOFTKEY_WEST;
            }
            case 11: {
                return Key.SOFTKEY_EAST;
            }
        }
        return null;
    }

    public void setDSIKeyEventController(ITerminalModeDSIKeyEventsController iTerminalModeDSIKeyEventsController) {
        this.keyEventListener = iTerminalModeDSIKeyEventsController;
    }

    /* CLUSTERMAP_SOFTKEY_DPAD=1 enables the corner soft keys as a D-pad; off by default. */
    private static final String CONF = System.getProperty("clustermap.softkeydpad.conf",
            "/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf");
    private static final String CONF_KEY = "CLUSTERMAP_SOFTKEY_DPAD=";
    private static boolean confRead = false;
    private static long confAt = 0;
    private static boolean confOn = false;

    private static synchronized boolean dpadOn() {
        long now = System.currentTimeMillis();
        if (!confRead || now < confAt || now - confAt > 2000L) {
            confRead = true;
            confAt = now;
            boolean on = false;
            BufferedReader in = null;
            try {
                in = new BufferedReader(new InputStreamReader(
                        new FileInputStream(CONF), "ISO-8859-1"));
                String line;
                while ((line = in.readLine()) != null) {
                    String s = line.trim();
                    if (s.startsWith(CONF_KEY)) {
                        String v = s.substring(CONF_KEY.length()).trim();
                        on = v.equals("1") || v.equals("on") || v.equals("ON");
                    }
                }
            } catch (Throwable ignored) {
                // no conf: off
            } finally {
                if (in != null) {
                    try {
                        in.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
            confOn = on;
        }
        return confOn;
    }

    private static Key[] cornerKeys(int n) {
        switch (n) {
            case 9: {
                return new Key[] {Key.JS_WEST, Key.JS_NORTH};
            }
            case 11: {
                return new Key[] {Key.JS_EAST, Key.JS_NORTH};
            }
            case 10: {
                return new Key[] {Key.JS_WEST, Key.JS_SOUTH};
            }
            case 12: {
                return new Key[] {Key.JS_EAST, Key.JS_SOUTH};
            }
            default: {
                return null;
            }
        }
    }

    private void sendCorner(int n) {
        Key[] keys = cornerKeys(n);
        if (keys == null) {
            return;
        }
        for (int i = 0; i < keys.length; i++) {
            this.keyEventListener.updateKey(keys[i], KeyState.PRESSED);
            this.keyEventListener.updateKey(keys[i], KeyState.RELEASED);
        }
    }

    /* Diagnostic log for the four soft keys around the knob: /tmp/clustermap-softkeys.log. */
    private static final String SOFTKEY_LOG = "/tmp/clustermap-softkeys.log";
    private static final int SOFTKEY_LOG_MAX = 16384;

    private static void logKey(String what, int model, int code) {
        try {
            File f = new File(SOFTKEY_LOG);
            boolean append = f.length() < SOFTKEY_LOG_MAX;
            FileOutputStream out = new FileOutputStream(f, append);
            try {
                StringBuffer sb = new StringBuffer(40);
                sb.append(System.currentTimeMillis());
                sb.append(' ');
                sb.append(what);
                sb.append(' ');
                sb.append(model);
                sb.append(' ');
                sb.append(code);
                sb.append('\n');
                out.write(sb.toString().getBytes("ISO-8859-1"));
            } finally {
                out.close();
            }
        } catch (Throwable ignored) {
        }
    }
}
