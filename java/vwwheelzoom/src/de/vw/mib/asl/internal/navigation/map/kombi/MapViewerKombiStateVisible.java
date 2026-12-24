package de.vw.mib.asl.internal.navigation.map.kombi;

import de.vw.mib.genericevents.EventGeneric;
import de.vw.mib.genericevents.hsm.AbstractHsmState;
import de.vw.mib.genericevents.hsm.Hsm;
import de.vw.mib.genericevents.hsm.HsmState;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Hashtable;
import local.clustermap.WheelZoom;

/**
 * mib-cluster-map: the steering-wheel roller zooms the CarPlay map on the
 * Virtual Cockpit of VW-group MIB2 High units with the VW navigation
 * (de.vw.mib.asl.internal.navigation), first made for the Skoda train
 * MHI2_ER_SKG13_P4526.
 *
 * Written for this project as a replacement for the stock state of the same
 * name: the cockpit-map state machine's "map shown in the cockpit" state,
 * which gets every roller event (one step up or down, held up or down, and a
 * press). While the CarPlay map covers the cockpit, a single step goes to
 * the CarPlay hook through WheelZoom (java/wheelzoom), the same 8-byte
 * datagram the Audi build sends. Everything else, and every step while the
 * CarPlay map is not up, does what the car does without this jar:
 *
 *   entry   the cockpit zoom follows the auto zoom if that is on, else the
 *           last zoom (kept in range) becomes the recommended one
 *   start   the cockpit map is told its zoom, the zoom goes to the cockpit
 *           display (BAP), and the map is made visible
 *   roller  (only with the navigation's cockpit-zoom feature flag)
 *           +1/-1     one zoom step on the cockpit map, auto zoom off
 *           127/-128  held: the continuous zoom-in / zoom-out states
 *           0         press: auto zoom on or off
 *   other   handed to the parent state
 *
 * The stock classes are reached by name through reflection, so this class
 * names none of them in its bytecode but its superclass, the event and the
 * state machine target in its constructor; it compiles against stubs/.
 * A stock call that fails is written to /tmp/clustermap-wheelzoom.log and
 * the event is dropped, never thrown on into the navigation.
 *
 * Only for the interface builds it was checked against: the installer
 * compares lsd.jxe's size first (tests/vwwheelzoom_check.sh). Java 1.2 class
 * library and language only (the unit's J9).
 */
public class MapViewerKombiStateVisible extends AbstractHsmState {
    private static final int EV_ENTRY = 2;
    private static final int EV_START = 3;
    private static final int EV_EXIT = 4;
    private static final int EV_ROLLER = 1073744564;
    private static final int COCKPIT_ZOOM_FLAG = 71;
    private static final int HELD_UP = 127;
    private static final int HELD_DOWN = -128;
    private static final int PRESS = 0;

    private static final String PKG = "de.vw.mib.asl.internal.navigation.map.";
    private static final String MAIN = PKG + "kombi.MapViewerKombiStateMain";
    private static final String UTILS = PKG + "MapViewerUtils";
    private static final String SERVICES = "de.vw.mib.asl.framework.internal.framework.ServiceManager";

    private static final Class[] NONE = new Class[0];
    private static final Object[] NO_ARGS = new Object[0];
    private static final Hashtable METHODS = new Hashtable();

    private final Object target;
    private boolean announced;

    public MapViewerKombiStateVisible(MapViewerKombiTargetHSM owner, String name, HsmState parent) {
        super(hsmOf(owner), name, parent);
        target = owner;
    }

    /* Called by the navigation's DSI dispatcher (by name) in this state. */
    public HsmState dsiMapViewerControlUpdateViewVisible(boolean visible, int handle) {
        if (visible) {
            try {
                call(field("notifierModel"), "notifyKombiMapVisible", NONE, NO_ARGS);
            } catch (Throwable t) {
                failed("notifyKombiMapVisible", t);
            }
        }
        return null;
    }

    public HsmState handle(EventGeneric event) throws Exception {
        int id = event.getReceiverEventId();
        try {
            if (id == EV_ENTRY) {
                handleEntry();
            } else if (id == EV_START) {
                handleStart();
            } else if (id == EV_EXIT) {
                handleExit();
            } else if (id == EV_ROLLER) {
                onRoller(event.getInt(0));
            } else {
                handleDefault(event);
                return getParent();
            }
        } catch (Throwable t) {
            failed(new StringBuffer("event ").append(id).toString(), t);
        }
        return null;
    }

    /* Package access, as in the stock class: one zoom step on the cockpit map. */
    void handleSetZoom(int step) {
        try {
            stepZoom(step);
        } catch (Throwable t) {
            failed("zoom step", t);
        }
    }

    private void onRoller(int value) throws Exception {
        if ((value == 1 || value == -1) && WheelZoom.forward(value)) {
            return;
        }
        if (!cockpitZoomAllowed()) {
            return;
        }
        Object pool = field("datapool");
        if (value == HELD_UP || value == HELD_DOWN) {
            setAutozoom(pool, false);
            call(target, value == HELD_UP ? "transStateMapScaleContinuousIn"
                    : "transStateMapScaleContinuousOut", NONE, NO_ARGS);
        } else if (value == PRESS) {
            toggleAutozoom(pool);
        } else if (value == 1 || value == -1) {
            stepZoom(value);
        }
        if (!announced) {
            announced = true;
            WheelZoom.note("VW cockpit map state: ", "roller handled by the stock zoom");
        }
    }

    /* Nothing to do on the way out. */
    private void handleExit() {
    }

    /* Not ours: the parent state gets it. */
    private void handleDefault(EventGeneric event) {
    }

    private void handleEntry() throws Exception {
        Object pool = field("datapool");
        int zoom;
        if (isAutozoom(pool)) {
            zoom = intOf(call(pool, "getAutoZoomRecommendedZoomLast", NONE, NO_ARGS));
            call(pool, "setZoomLevel", ints(1), new Object[] {new Integer(zoom)});
            setRecommended(pool, (float) zoom);
        } else {
            zoom = intOf(call(pool, "getZoomLevel", NONE, NO_ARGS));
            Object inRange = callStatic(UTILS, "checkZoomLevelIsInRange", floats(1),
                    new Object[] {new Float((float) zoom)});
            setRecommended(pool, ((Float) inRange).floatValue());
        }
    }

    private void handleStart() throws Exception {
        Object pool = field("datapool");
        Object dsi = field("notifierDSI");
        int zoom = intOf(call(pool, "getZoomLevel", NONE, NO_ARGS));
        setCockpitZoom(dsi, zoom);
        toCockpitDisplay(zoom, isAutozoom(pool));
        call(dsi, "viewSetVisible", NONE, NO_ARGS);
    }

    private void stepZoom(int step) throws Exception {
        Object pool = field("datapool");
        setAutozoom(pool, false);
        int index = intOf(callStatic(UTILS, "calculateZoomListIndexForKombiNew", ints(1),
                new Object[] {new Integer(step)}));
        float level = ((Float) callStatic(UTILS, "calculateZoomLevelByZoomIndex", ints(1),
                new Object[] {new Integer(index)})).floatValue();
        int zoom = (int) level;
        toCockpitDisplay(zoom, false);
        setCockpitZoom(field("notifierDSI"), zoom);
        call(pool, "setZoomLevel", ints(1), new Object[] {new Integer(zoom)});
    }

    private void toggleAutozoom(Object pool) throws Exception {
        if (isAutozoom(pool)) {
            setAutozoom(pool, false);
            int zoom = intOf(call(pool, "getZoomLevel", NONE, NO_ARGS));
            toCockpitDisplay(zoom, false);
        } else {
            setAutozoom(pool, true);
            int zoom = intOf(call(pool, "getAutoZoomRecommendedZoomLast", NONE, NO_ARGS));
            toCockpitDisplay(zoom, true);
            setCockpitZoom(field("notifierDSI"), zoom);
        }
    }

    private boolean cockpitZoomAllowed() throws Exception {
        Class services = Class.forName(SERVICES);
        Object diag = services.getField("configManagerDiag").get(null);
        if (diag == null) {
            return false;
        }
        Object set = call(diag, "isFeatureFlagSet", ints(1),
                new Object[] {new Integer(COCKPIT_ZOOM_FLAG)});
        return ((Boolean) set).booleanValue();
    }

    /* The cockpit display's scale (BAP) is given in hundredths of the zoom. */
    private static void toCockpitDisplay(int zoom, boolean auto) throws Exception {
        Class[] types = new Class[] {Integer.TYPE, Boolean.TYPE};
        callStatic(MAIN, "updateMapScaleInBAP", types,
                new Object[] {new Integer(zoom / 100), auto ? Boolean.TRUE : Boolean.FALSE});
    }

    private static void setCockpitZoom(Object dsi, int zoom) throws Exception {
        call(dsi, "setZoomLevel", floats(1), new Object[] {new Float((float) zoom)});
    }

    private static boolean isAutozoom(Object pool) throws Exception {
        return ((Boolean) call(pool, "isAutozoomActive", NONE, NO_ARGS)).booleanValue();
    }

    private static void setAutozoom(Object pool, boolean on) throws Exception {
        call(pool, "setAutozoomActive", new Class[] {Boolean.TYPE},
                new Object[] {on ? Boolean.TRUE : Boolean.FALSE});
    }

    private static void setRecommended(Object pool, float zoom) throws Exception {
        call(pool, "setRecommendedZoom", floats(1), new Object[] {new Float(zoom)});
    }

    // ---- reflection ---------------------------------------------------------

    private static Hsm hsmOf(Object owner) {
        try {
            return (Hsm) call(owner, "getHsm", NONE, NO_ARGS);
        } catch (Throwable t) {
            failed("getHsm", t);
            return null;
        }
    }

    private Object field(String name) throws Exception {
        for (Class c = target.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (NoSuchFieldException next) {
                // look in the superclass
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object callStatic(String className, String name, Class[] types, Object[] args)
            throws Exception {
        return invoke(find(Class.forName(className), name, types), null, args);
    }

    private static Object call(Object on, String name, Class[] types, Object[] args) throws Exception {
        if (on == null) {
            throw new NullPointerException(name);
        }
        return invoke(find(on.getClass(), name, types), on, args);
    }

    private static Method find(Class start, String name, Class[] types) throws Exception {
        String key = new StringBuffer(start.getName()).append('#').append(name)
                .append('/').append(types.length).toString();
        Method m = (Method) METHODS.get(key);
        if (m != null) {
            return m;
        }
        for (Class c = start; c != null; c = c.getSuperclass()) {
            try {
                m = c.getDeclaredMethod(name, types);
                break;
            } catch (NoSuchMethodException next) {
                // look in the superclass
            }
        }
        if (m == null) {
            m = start.getMethod(name, types);   // interface default lookups
        }
        m.setAccessible(true);
        METHODS.put(key, m);
        return m;
    }

    private static Object invoke(Method m, Object on, Object[] args) throws Exception {
        try {
            return m.invoke(on, args);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getTargetException();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            throw e;
        }
    }

    private static Class[] ints(int n) {
        Class[] c = new Class[n];
        for (int i = 0; i < n; i++) {
            c[i] = Integer.TYPE;
        }
        return c;
    }

    private static Class[] floats(int n) {
        Class[] c = new Class[n];
        for (int i = 0; i < n; i++) {
            c[i] = Float.TYPE;
        }
        return c;
    }

    private static int intOf(Object o) {
        return ((Integer) o).intValue();
    }

    private static void failed(String what, Throwable t) {
        WheelZoom.note("VW cockpit map state failed, event dropped: ",
                new StringBuffer(what).append(": ").append(String.valueOf(t)).toString());
    }
}
