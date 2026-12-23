package local.clustermap;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * State shared by the touch cursor classes (touchpad cursor for Android Auto):
 * - the DSIAndroidAuto2Proxy handle, so taps go to the phone as touchscreen
 *   press/release events (source 1, actions 0/1);
 * - whether the cursor is switched on (CLUSTERMAP_AA_TOUCH_CURSOR=1 in
 *   gal_dualscreen.conf, default off; /tmp/clustermap-aa-touch-off disables);
 * - the car's day/night state, passed in from DSIAndroidAuto2Proxy.setNightMode
 *   (the same value Android Auto gets: NightDayModeHandler's requested mode).
 *
 * Stock classes are reached by reflection, so this class needs no stubs and
 * cannot break the HMI if Android Auto is not there. Java 1.2 class library
 * and language only.
 */
public final class AaTouch {
    public static final int TOUCHSOURCE_TOUCHSCREEN = 1;
    public static final int POINTERACTION_DOWN = 0;
    public static final int POINTERACTION_UP = 1;

    private static final String CONF = System.getProperty("clustermap.aatouch.conf",
            "/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf");
    private static final String OFF = "/tmp/clustermap-aa-touch-off";
    private static final String CONF_KEY = "CLUSTERMAP_AA_TOUCH_CURSOR=";

    private static volatile Object proxy;
    private static final Object LOCK = new Object();

    private static Class touchEventClass;
    private static Constructor touchEventCtor;
    private static Method postTouchEvent;

    private static boolean confRead = false;
    private static long confAt = 0;
    private static boolean confOn = false;

    /* -1 unknown, 0 day, 1 night */
    private static volatile int nightMode = -1;

    private AaTouch() {
    }

    /** Called by our DSIAndroidAuto2Proxy (written from scratch) when it is made. */
    public static void attach(Object dsiProxy) {
        proxy = dsiProxy;
    }

    /** Called on every DSIAndroidAuto2.setNightMode: true = night. */
    public static void setNightMode(boolean night) {
        nightMode = night ? 1 : 0;
    }

    public static boolean isNight() {
        return nightMode == 1;
    }

    public static int nightState() {
        return nightMode;
    }

    /** True when CLUSTERMAP_AA_TOUCH_CURSOR=1 (or on) and not switched off. */
    public static synchronized boolean touchCursorEnabled() {
        if (new File(OFF).exists()) {
            return false;
        }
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

    /** Press and release a touchscreen finger at x, y in the 800x480 picture. */
    public static void tap(int x, int y) throws Exception {
        post(TOUCHSOURCE_TOUCHSCREEN, POINTERACTION_DOWN, x, y);
        post(TOUCHSOURCE_TOUCHSCREEN, POINTERACTION_UP, x, y);
    }

    /** One touch event. Throws if the DSI proxy is missing; caller logs it. */
    public static void post(int source, int action, int x, int y) throws Exception {
        Object p = proxy;
        if (p == null) {
            throw new IllegalStateException("Android Auto DSI proxy not attached");
        }
        synchronized (LOCK) {
            if (touchEventClass == null) {
                touchEventClass = Class.forName("org.dsi.ifc.androidauto2.TouchEvent");
            }
            if (touchEventCtor == null) {
                touchEventCtor = touchEventClass.getConstructor(new Class[] {
                        Integer.TYPE, Integer.TYPE, Integer.TYPE});
            }
            if (postTouchEvent == null) {
                Object array = Array.newInstance(touchEventClass, 1);
                postTouchEvent = p.getClass().getMethod("postTouchEvent", new Class[] {
                        Integer.TYPE, array.getClass(), Integer.TYPE, Integer.TYPE});
            }
        }
        Object event = touchEventCtor.newInstance(new Object[] {
                new Integer(x), new Integer(y), new Integer(0)});
        Object array = Array.newInstance(touchEventClass, 1);
        Array.set(array, 0, event);
        postTouchEvent.invoke(p, new Object[] {
                new Integer(source), array, new Integer(action), new Integer(0)});
    }
}
