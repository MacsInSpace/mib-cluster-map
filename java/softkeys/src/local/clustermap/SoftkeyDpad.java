package local.clustermap;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.BufferedReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import de.audi.atip.hmi.model.VirtualButtonListener;

/**
 * mib-cluster-map: the four soft keys around the rotary knob as a D-pad
 * (CLUSTERMAP_SOFTKEY_DPAD=1, off by default), on the AU57x K3341 / K3663,
 * and on the newer Audi interface (A3 8V P5089 and the others with the
 * EALManager): the same stock listener and key table there, with its own two
 * model ids (3200037 for 240022, 3200038 for 240001), the framework from the
 * widgets (as AaUnit has it) and ten more listener calls (the touch screen's,
 * the touchpad's press and release, a long key press), passed on to stock.
 *
 * The stock terminal mode listener (TMVirtualButtonListener) is reached by
 * reflection and wrapped, not replaced: it stays the listener that receives
 * the stock keypad/rotary calls. Our wrapper passes every call to it, except
 * the four corner soft keys while the option is on:
 *   top-left      (9)  = JS_WEST  then JS_NORTH
 *   top-right     (11) = JS_EAST  then JS_NORTH
 *   bottom-left   (10) = JS_WEST  then JS_SOUTH
 *   bottom-right  (12) = JS_EAST  then JS_SOUTH
 * Each direction is one press and one release through the stock listener's
 * own ITerminalModeDSIKeyEventsController (its protected keyEventListener
 * field, read by reflection), so one press changes zones. Off, the soft keys
 * do exactly what stock does.
 *
 * The stock listener is installed later by the terminal mode service and can
 * be set again, so a daemon thread checks models 240022 and 240001 every 2 s
 * and wraps a new listener on the HMI thread (SoftkeyHmi.post). While the stock
 * configuration has two virtual button models, events on 240022 are ignored
 * as stock ignores them.
 *
 * Log while on: /tmp/clustermap-softkeys.log, at most 16 KiB.
 * All stock classes are reached by reflection, except the listener interface
 * the wrapper has to implement (VirtualButtonListener, compile-only stub).
 * Java 1.2 class library and language only.
 */
public final class SoftkeyDpad implements Runnable, SoftkeyHmiJob {
    /* The interface's two virtual button models: the A6/A7 C7.5's, or the newer one's. */
    private static final boolean NEW = !SoftkeyHmi.oldInterface();
    private static final int MODEL_MAIN = NEW ? 3200037 : 240022;
    private static final int MODEL_SECOND = NEW ? 3200038 : 240001;
    private static final int[] MODELS = {MODEL_MAIN, MODEL_SECOND};

    private static final String CONF = System.getProperty("clustermap.softkeydpad.conf",
            "/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf");
    private static final String CONF_KEY = "CLUSTERMAP_SOFTKEY_DPAD=";
    private static final String SOFTKEY_LOG = "/tmp/clustermap-softkeys.log";
    private static final int SOFTKEY_LOG_MAX = 16384;

    private static final Object LOCK = new Object();
    private static Thread worker;
    private static volatile Object hmiApp;
    private static boolean fallbackNoted;

    private static boolean confRead = false;
    private static long confAt = 0;
    private static boolean confOn = false;

    private static final int JOB_WRAP = 1;

    private SoftkeyDpad() {
    }

    /** From ClusterMapStart.jar, when the HMI starts; only the first call counts. */
    public static void start() {
        try {
            synchronized (LOCK) {
                if (worker != null) {
                    return;
                }
                worker = new Thread(new SoftkeyDpad(), "ClusterMapSoftkeyDpad");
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
            Thread.sleep(Long.parseLong(System.getProperty("clustermap.softkeydpad.delay", "5000")));
        } catch (Throwable ignored) {
        }
        if (NEW && !SoftkeyHmi.newInterface()) {
            logText("soft keys: neither the A6/A7 C7.5's interface nor the newer Audi one; the D-pad stays off");
            return;
        }
        while (true) {
            try {
                // Wrapping touches the stock button models: on the HMI thread.
                if (!SoftkeyHmi.post(new SoftkeyDpad(), JOB_WRAP) && !fallbackNoted) {
                    fallbackNoted = true;
                }
                Thread.sleep(2000L);
            } catch (Throwable t) {
                note("round failed: ", t);
                try {
                    Thread.sleep(10000L);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** On the HMI thread (SoftkeyHmi): put our wrapper in front of each model's listener. */
    public void hmiRun(int job) {
        try {
            for (int i = 0; i < MODELS.length; i++) {
                wrap(MODELS[i]);
            }
        } catch (Throwable t) {
            note("wrap failed: ", t);
        }
    }

    private static void wrap(int id) {
        try {
            Object m = virtualButtonModel(id);
            if (m == null) {
                return;
            }
            Field f = field(m.getClass(), "buttonListener");
            if (f == null) {
                return;
            }
            Object current = f.get(m);
            if (current instanceof Wrap) {
                return;
            }
            if (!(current instanceof VirtualButtonListener)) {
                return;
            }
            // Only the terminal mode listener (TMVirtualButtonListener) has
            // this field; the fallback listener or another app's listener is
            // left alone (and the terminal mode service may set it later).
            if (field(current.getClass(), "keyEventListener") == null) {
                return;
            }
            Wrap w = new Wrap(id, (VirtualButtonListener) current);
            Method set = m.getClass().getMethod("setVirtualButtonListener",
                    new Class[] {Class.forName("de.audi.atip.hmi.model.VirtualButtonListener")});
            set.invoke(m, new Object[] {w});
        } catch (Throwable t) {
            note(new StringBuffer("model ").append(id).append(": ").toString(), t);
        }
    }

    private static Object virtualButtonModel(int id) throws Exception {
        Object h = hmi();
        if (h == null) {
            return null;
        }
        return Class.forName("de.audi.atip.hmi.IHMIServiceApp")
                .getMethod("getVirtualButtonModel", new Class[] {Integer.TYPE})
                .invoke(h, new Object[] {new Integer(id)});
    }

    private static Object hmi() throws Exception {
        Object h = hmiApp;
        if (h == null) {
            Object fw = SoftkeyHmi.framework();
            if (fw == null) {
                return null;
            }
            h = Class.forName("de.audi.atip.base.IFrameworkAccess")
                    .getMethod("getHmiServiceApp", new Class[0]).invoke(fw, new Object[0]);
            hmiApp = h;
        }
        return h;
    }

    private static Field field(Class c, String name) {
        for (; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException e) {
                // try the superclass
            }
        }
        return null;
    }

    /* ---- the wrapper in front of the stock listener -------------------- */

    static final class Wrap implements VirtualButtonListener {
        private final int id;
        private final VirtualButtonListener stock;
        private final boolean twoModels;

        Wrap(int id, VirtualButtonListener stock) {
            this.id = id;
            this.stock = stock;
            this.twoModels = hasTwoModels(stock);
        }

        private boolean suppressed(int model) {
            // Same guard as the stock listener: with two virtual button
            // models, model 240022 does nothing.
            return model == MODEL_MAIN && this.twoModels;
        }

        public void keyPressed(int model, int code, int arg) {
            if (suppressed(model)) {
                return;
            }
            if (dpadOn()) {
                logKey("P", model, code);
                if (code >= 9 && code <= 12) {
                    sendCorner(this.stock, code);
                    return;
                }
            }
            if (this.stock != null) {
                this.stock.keyPressed(model, code, arg);
            }
        }

        public void keyReleased(int model, int code, int arg) {
            if (suppressed(model)) {
                return;
            }
            if (dpadOn()) {
                logKey("R", model, code);
                if (code >= 9 && code <= 12) {
                    return;
                }
            }
            if (this.stock != null) {
                this.stock.keyReleased(model, code, arg);
            }
        }

        public void keyTyped(int model, int code, int arg) {
            if (suppressed(model)) {
                return;
            }
            if (this.stock != null) {
                this.stock.keyTyped(model, code, arg);
            }
        }

        public void decrement(int a, int b, int c) {
            if (this.stock != null) {
                this.stock.decrement(a, b, c);
            }
        }

        public void increment(int a, int b, int c) {
            if (this.stock != null) {
                this.stock.increment(a, b, c);
            }
        }

        public void touchPadPositionMoved(int a, int b, int c, int d, int e, int f) {
            if (this.stock != null) {
                this.stock.touchPadPositionMoved(a, b, c, d, e, f);
            }
        }

        public void stickN(int model, int arg) {
            if (suppressed(model)) {
                return;
            }
            if (dpadOn()) {
                logKey("JN", model, arg);
            }
            if (this.stock != null) {
                this.stock.stickN(model, arg);
            }
        }

        public void stickNW(int model, int arg) {
            if (this.stock != null) {
                this.stock.stickNW(model, arg);
            }
        }

        public void stickW(int model, int arg) {
            if (suppressed(model)) {
                return;
            }
            if (dpadOn()) {
                logKey("JW", model, arg);
            }
            if (this.stock != null) {
                this.stock.stickW(model, arg);
            }
        }

        public void stickSW(int model, int arg) {
            if (this.stock != null) {
                this.stock.stickSW(model, arg);
            }
        }

        public void stickS(int model, int arg) {
            if (suppressed(model)) {
                return;
            }
            if (dpadOn()) {
                logKey("JS", model, arg);
            }
            if (this.stock != null) {
                this.stock.stickS(model, arg);
            }
        }

        public void stickSE(int model, int arg) {
            if (this.stock != null) {
                this.stock.stickSE(model, arg);
            }
        }

        public void stickE(int model, int arg) {
            if (suppressed(model)) {
                return;
            }
            if (dpadOn()) {
                logKey("JE", model, arg);
            }
            if (this.stock != null) {
                this.stock.stickE(model, arg);
            }
        }

        public void stickNE(int model, int arg) {
            if (this.stock != null) {
                this.stock.stickNE(model, arg);
            }
        }

        public void stickIdle(int model, int arg) {
            if (suppressed(model)) {
                return;
            }
            if (this.stock != null) {
                this.stock.stickIdle(model, arg);
            }
        }

        /* The newer interface's further calls: not in the A6/A7 C7.5's interface (the
           stub), so passed on to the stock listener by name. */
        public void keyLongTyped(int a, int b, int c) {
            pass("keyLongTyped", INT3, new Object[] {new Integer(a), new Integer(b), new Integer(c)});
        }

        public void touchPadPressed(int a, int b, int c) {
            pass("touchPadPressed", INT3, new Object[] {new Integer(a), new Integer(b), new Integer(c)});
        }

        public void touchPadReleased(int a, int b, int c) {
            pass("touchPadReleased", INT3, new Object[] {new Integer(a), new Integer(b), new Integer(c)});
        }

        public void touchScreenMoved(int a, int b, int c, int d, int e, int f) {
            pass("touchScreenMoved", INT6, new Object[] {new Integer(a), new Integer(b), new Integer(c),
                new Integer(d), new Integer(e), new Integer(f)});
        }

        public void touchScreenPressed(int a, int b, int c, int d) {
            pass("touchScreenPressed", INT4, ints4(a, b, c, d));
        }

        public void touchScreenLongPressed(int a, int b, int c, int d) {
            pass("touchScreenLongPressed", INT4, ints4(a, b, c, d));
        }

        public void touchScreenReleased(int a, int b, int c, int d) {
            pass("touchScreenReleased", INT4, ints4(a, b, c, d));
        }

        public void touchScreenDoubleClick(int a, int b, int c, int d) {
            pass("touchScreenDoubleClick", INT4, ints4(a, b, c, d));
        }

        public void touchScreenPinch(int a, float b, int c, int d, int e) {
            pass("touchScreenPinch", new Class[] {Integer.TYPE, Float.TYPE, Integer.TYPE, Integer.TYPE, Integer.TYPE},
                    new Object[] {new Integer(a), new Float(b), new Integer(c), new Integer(d), new Integer(e)});
        }

        public void touchScreenRotate(int a, short b, int c) {
            pass("touchScreenRotate", new Class[] {Integer.TYPE, Short.TYPE, Integer.TYPE},
                    new Object[] {new Integer(a), new Short(b), new Integer(c)});
        }

        private void pass(String name, Class[] sig, Object[] args) {
            if (this.stock == null) {
                return;
            }
            try {
                this.stock.getClass().getMethod(name, sig).invoke(this.stock, args);
            } catch (Throwable t) {
                note(new StringBuffer(name).append(" not passed on: ").toString(), t);
            }
        }
    }

    private static final Class[] INT3 = {Integer.TYPE, Integer.TYPE, Integer.TYPE};
    private static final Class[] INT4 = {Integer.TYPE, Integer.TYPE, Integer.TYPE, Integer.TYPE};
    private static final Class[] INT6 = {Integer.TYPE, Integer.TYPE, Integer.TYPE, Integer.TYPE, Integer.TYPE,
        Integer.TYPE};

    private static Object[] ints4(int a, int b, int c, int d) {
        return new Object[] {new Integer(a), new Integer(b), new Integer(c), new Integer(d)};
    }

    /* ---- the stock listener's controller, by reflection ---------------- */

    private static boolean hasTwoModels(VirtualButtonListener stock) {
        if (stock == null) {
            return false;
        }
        try {
            Field f = field(stock.getClass(), "configuration");
            if (f == null) {
                return false;
            }
            Object config = f.get(stock);
            if (config == null) {
                return false;
            }
            Method m = Class.forName("de.audi.app.terminalmode.ITerminalModeConfiguration")
                    .getMethod("hasTwoVirtualButtonModels", new Class[0]);
            return ((Boolean) m.invoke(config, new Object[0])).booleanValue();
        } catch (Throwable t) {
            return false;
        }
    }

    private static Object keyController(VirtualButtonListener stock) {
        if (stock == null) {
            return null;
        }
        try {
            Field f = field(stock.getClass(), "keyEventListener");
            if (f == null) {
                return null;
            }
            return f.get(stock);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Class keyClass;
    private static Class stateClass;
    private static Method updateKeyMethod;

    private static void ensureKeys() throws Exception {
        if (updateKeyMethod == null) {
            Class kc = Class.forName("de.audi.app.terminalmode.keyevents.Key");
            Class sc = Class.forName("de.audi.app.terminalmode.keyevents.KeyState");
            Method m = Class.forName("de.audi.app.terminalmode.keyevents.ITerminalModeDSIKeyEventsController")
                    .getMethod("updateKey", new Class[] {kc, sc});
            keyClass = kc;
            stateClass = sc;
            updateKeyMethod = m;
        }
    }

    private static void sendCorner(VirtualButtonListener stock, int code) {
        Object controller = keyController(stock);
        if (controller == null) {
            return;
        }
        try {
            ensureKeys();
        } catch (Throwable t) {
            note("key types not found: ", t);
            return;
        }
        String first;
        String second;
        switch (code) {
            case 9:
                first = "JS_WEST";
                second = "JS_NORTH";
                break;
            case 11:
                first = "JS_EAST";
                second = "JS_NORTH";
                break;
            case 10:
                first = "JS_WEST";
                second = "JS_SOUTH";
                break;
            case 12:
                first = "JS_EAST";
                second = "JS_SOUTH";
                break;
            default:
                return;
        }
        sendKey(controller, first, "PRESSED");
        sendKey(controller, first, "RELEASED");
        sendKey(controller, second, "PRESSED");
        sendKey(controller, second, "RELEASED");
    }

    private static void sendKey(Object controller, String keyName, String stateName) {
        try {
            Object key = keyClass.getField(keyName).get(null);
            Object state = stateClass.getField(stateName).get(null);
            updateKeyMethod.invoke(controller, new Object[] {key, state});
        } catch (Throwable t) {
            note(new StringBuffer("send ").append(keyName).append(' ').append(stateName).append(" failed: ").toString(), t);
        }
    }

    /* ---- settings ------------------------------------------------------- */

    /* CLUSTERMAP_SOFTKEY_DPAD=1 enables the corner soft keys as a D-pad; off by default. */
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

    /* ---- log ------------------------------------------------------------ */

    private static void logKey(String what, int model, int code) {
        logText(new StringBuffer(40).append(what).append(' ').append(model).append(' ').append(code).toString());
    }

    private static void logText(String text) {
        try {
            File f = new File(SOFTKEY_LOG);
            boolean append = f.length() < SOFTKEY_LOG_MAX;
            FileOutputStream out = new FileOutputStream(f, append);
            try {
                StringBuffer sb = new StringBuffer(text.length() + 24);
                sb.append(System.currentTimeMillis());
                sb.append(' ');
                sb.append(text);
                sb.append('\n');
                out.write(sb.toString().getBytes("ISO-8859-1"));
            } finally {
                out.close();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void note(String what, Throwable t) {
        if (t == null) {
            return;
        }
        logText(new StringBuffer(what).append(String.valueOf(t)).toString());
    }
}
