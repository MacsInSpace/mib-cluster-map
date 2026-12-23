package local.clustermap;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.dsi.ifc.trafficregulation.RoadClassSpeedInfo;
import org.dsi.ifc.trafficregulation.TrafficSignInformation;
import org.dsi.ifc.trafficregulation.TrafficSignInformationOnRoute;

/**
 * mib-cluster-map: the speed badge's source on Audi's MHI2 units. Hands the
 * car's speed, the MMI's unit and the current speed limit to the stream
 * player, which draws the badge over the phone's map in the cockpit
 * (player/badge.h).
 *
 * Speed, best first:
 * 1. The car's own speed (CarSpeed: DSICarVehicleStates, the data the stock
 *    code gives Audi's tablets), a float: by default the speed the cockpit
 *    shows, or the true speed (CLUSTERMAP_SPEED_BADGE_SOURCE=real). The car
 *    sends it when it changes; its last valid value is used until the car
 *    says it is not valid. Not every car sends it.
 * 2. The navigation's position (DSINavigation attribute 28, kept by the stock
 *    navigation in DSIResponseContainer, read through reflection): true speed
 *    (GPS) in 2 km/h steps, about once a second while moving, every few
 *    seconds or not at all when stopped. CLUSTERMAP_SPEED_BADGE_SOURCE=nav
 *    uses only this. Where it cannot be read, the car's speed goes on alone.
 * When the car says it stands still (DSIGeneralVehicleStates 22) the speed
 * is 0, whatever the navigation knows.
 *
 * Unit: de.audi.atip.metrics.Speed.getSystemUnit(), 1 km/h, 2 mph, read
 * again every CONF_MS so a change in the MMI's settings follows.
 *
 * Limit, best first, converted to the badge's unit; 0 = no limit known:
 * 1. The car's traffic sign recognition (CarSign: DSICarDriverAssistance,
 *    the signs the traffic sign display shows, from the camera, the map or
 *    both), when one of its signs is a speed limit.
 * 2. Our own listener on the stock DSITrafficRegulation service, the
 *    navigation's current sign (attribute 3; subscribed together with 2 and
 *    4 as the stock navigation does, without which an A6 C7.5 sent no signs
 *    after the first, empty one): the sign's
 *    highestPrioritySpeedLimit, when it is a real limit (type 1, not a
 *    recommended speed; the sign's unit: 0 km/h, 1 mph). Some units leave
 *    that at -1 and give the limit only as sign types (trafficSignOne to
 *    Three, highestPrioritySign saying which of them first), as the stock
 *    navigation draws its icons: then the first speed limit sign there, in
 *    the badge's unit; an end-of-limit sign is no limit. Every new sign
 *    content is logged.
 * Each change of either, and which one is used, is logged. Subscribed again
 * every SUBSCRIBE_MS; every RETRY_MS while this or one of
 * CarSpeed's services is not up yet (the worker starts with the navigation,
 * without waiting).
 *
 * State file: /tmp/clustermap-speed.state, one line "<speed> <unit> <limit>
 * <night>", unit 1 km/h or 2 mph, night 1 in the car's night design, written (new file, then renamed over the old) when it
 * changes and at least every HEARTBEAT_MS while a speed is known (on the
 * units /tmp is /dev/shmem, which cannot rename: there the file is written
 * in place). Without a
 * new speed for FRESH_MS (no car speed, no navigation update, not standing
 * still) it is no longer written, and the player hides the badge when the
 * file gets old. Removed when the setting goes off.
 *
 * Log: /tmp/clustermap-speedbadge.log, at most LOG_MAX: settings, sources,
 * limits, failures; every COMPARE_MS a line with the navigation's and the
 * car's speeds side by side, until the file reaches DETAIL_MAX.
 *
 * Settings: CLUSTERMAP_SPEED_BADGE=1 in gal_dualscreen.conf (off without it),
 * CLUSTERMAP_SPEED_BADGE_SOURCE=shown (default), real or nav; checked every
 * 10 s.
 */
public final class SpeedBadge implements Runnable,
        org.dsi.ifc.trafficregulation.DSITrafficRegulationListener {
    private static final String CONF = System.getProperty("clustermap.speedbadge.conf",
            "/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf");
    private static final String STATE = System.getProperty("clustermap.speedbadge.state",
            "/tmp/clustermap-speed.state");
    private static final String LOG = System.getProperty("clustermap.speedbadge.log",
            "/tmp/clustermap-speedbadge.log");
    private static final long LOG_MAX = 131072L, DETAIL_MAX = 114688L;
    private static final long POLL_MS = 250L, CONF_MS = 10000L, SUBSCRIBE_MS = 30000L, RETRY_MS = 5000L,
            HEARTBEAT_MS = 2000L, FRESH_MS = 30000L, CAR_FRESH_MS = 3000L, COMPARE_MS = 5000L,
            RATE_MS = 60000L;
    private static final int SIGN_ATTR = 3;        // DSITrafficRegulation ATTR_CURRENTTRAFFICSIGN
    /* All stock's navigation subscribes with its traffic sign setting on: 2 the
       country's speeds, 3 the current sign, 4 the signs ahead on the route.
       2 and 4 are only logged, to see what the navigation sends. */
    private static final int[] SIGN_ATTRS = {2, SIGN_ATTR, 4};
    private static final int UNIT_KMH = 1, UNIT_MPH = 2;
    private static final int SOURCE_SHOWN = 0, SOURCE_REAL = 1, SOURCE_NAV = 2;
    private static final Object LOCK = new Object(), FILE = new Object();
    private static Thread worker;
    private static long t0;

    /* Reflection, found once. navigation is null where the container has its
       own getInstance (older units), else the Navigation's. */
    private Method navigation, container, position;
    private Field speed;
    private boolean navFailed;
    private long navRetryAt;

    private final CarSpeed car = new CarSpeed();
    private final CarSign tsd = new CarSign();
    private String limitSeen = "";      // the camera limit's source as last logged
    private int seenCam = -1, seenNav = -1, seenUnit = -1;
    private int source = SOURCE_SHOWN;
    private String using = "";          // the source in use, as logged

    /* The navigation's last update. */
    private Object last;
    private int lastNav = Integer.MIN_VALUE;
    private long navAt;

    private int unit = UNIT_KMH;
    private boolean firstLogged, renameFailed;
    private long subscribedAt, valueAt, writtenAt, comparedAt, rateAt, rateUpdates;
    private Object signDsi;

    /* The current sign's limit, as the sign gives it; set from the DSI thread. */
    private volatile int signLimit, signUnit;
    /* The last sign content logged. */
    private String signSeen = "";
    /* What came from the navigation since the last subscribe, for the log. */
    private volatile int signCalls, signInvalid, aheadCalls, countryCalls, signValid = -2;
    private String aheadSeen = "", callsSeen = "";
    /* DSITrafficRegulation's sign types 2 to 28: a speed limit of this
       (30 to 55 the same on a variable message sign, one fewer). */
    private static final int[] SIGN_LIMITS = {5, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55, 60, 65, 70, 75, 80, 85,
            90, 95, 100, 110, 120, 130, 140, 150, 160, 200};

    /* What the state file says now. */
    private String written;

    private SpeedBadge() {
    }

    /** From ClusterMapStart.jar, once per start; only the first call counts. */
    public static void start() {
        try {
            synchronized (LOCK) {
                if (worker != null) {
                    return;
                }
                worker = new Thread(new SpeedBadge(), "ClusterMapSpeedBadge");
                worker.setDaemon(true);
                worker.setPriority(Thread.MIN_PRIORITY);
                worker.start();
            }
        } catch (Throwable t) {
            log(cat("start failed: ", t));
        }
    }

    /* No pause at the start: services not up yet are asked for again every
       RETRY_MS until all are found, then every SUBSCRIBE_MS. */
    public void run() {
        boolean wasOn = false;
        while (true) {
            try {
                String conf = conf();
                boolean on = has(conf, "CLUSTERMAP_SPEED_BADGE=1");
                if (on != wasOn) {
                    if (on && t0 == 0) {
                        t0 = System.currentTimeMillis();
                    }
                    log(on ? cat("speed badge (mib-cluster-map): on, clock ", new java.util.Date())
                            : "speed badge (mib-cluster-map): off");
                    wasOn = on;
                    if (!on) {
                        unsubscribe();
                        car.unsubscribe();
                        tsd.unsubscribe();
                        limitSeen = "";
                        seenCam = -1;
                        new File(STATE).delete();
                        written = null;
                        last = null;
                        lastNav = Integer.MIN_VALUE;
                        navAt = 0;
                        valueAt = 0;
                        using = "";
                    }
                }
                if (!on) {
                    Thread.sleep(CONF_MS);
                    continue;
                }
                int s = has(conf, "CLUSTERMAP_SPEED_BADGE_SOURCE=nav") ? SOURCE_NAV
                        : has(conf, "CLUSTERMAP_SPEED_BADGE_SOURCE=real") ? SOURCE_REAL : SOURCE_SHOWN;
                if (s != source || !firstLogged) {
                    source = s;
                    log(s == SOURCE_NAV ? "source setting: navigation only"
                            : s == SOURCE_REAL ? "source setting: the car's true speed, else navigation"
                            : "source setting: the car's shown speed, else navigation");
                }
                readUnit();
                long until = System.currentTimeMillis() + CONF_MS;
                while (System.currentTimeMillis() < until) {
                    long now = System.currentTimeMillis();
                    if (now - subscribedAt >= (signDsi != null && car.found() && tsd.found() ? SUBSCRIBE_MS : RETRY_MS)) {
                        subscribedAt = now;
                        try {
                            subscribe();
                        } catch (Throwable t) {
                            log(cat("limit: subscribe failed: ", t));
                        }
                        car.subscribe();
                        tsd.subscribe();
                    }
                    poll(now);
                    Thread.sleep(POLL_MS);
                }
            } catch (Throwable t) {
                log(cat("round failed: ", t));
                try {
                    Thread.sleep(CONF_MS);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void readUnit() {
        int u = UNIT_KMH;
        try {
            Object v = Class.forName("de.audi.atip.metrics.Speed")
                    .getMethod("getSystemUnit", new Class[0]).invoke(null, new Object[0]);
            if (v instanceof Integer && ((Integer) v).intValue() == UNIT_MPH) {
                u = UNIT_MPH;
            }
        } catch (Throwable t) {
            if (!firstLogged) log(cat("unit not read, km/h: ", t));
        }
        if (u != unit || !firstLogged) {
            unit = u;
            log(u == UNIT_MPH ? "unit: mph" : "unit: km/h");
        }
    }

    private void poll(long now) throws Exception {
        if (now >= navRetryAt) {
            try {
                pollNav(now);
                navFailed = false;
            } catch (Throwable t) { // no navigation to read: the car's own speed does not need it
                navRetryAt = now + CONF_MS;
                if (!navFailed) log(cat("navigation's speed not read: ", t));
                navFailed = true;
            }
        }

        /* The car's speed, when the setting allows it: its last valid value. The
           car sends it only when it changes, so a steady speed sends nothing;
           it counts until the car says it is not valid or we unsubscribe. */
        float carValue = -1f;
        if (source != SOURCE_NAV) {
            boolean real = source == SOURCE_REAL;
            long at = real ? car.realAt : car.shownAt;
            if (at != 0) {
                carValue = inUnit(real ? car.real : car.shown, real ? car.realUnit : car.shownUnit);
            }
        }
        int value;
        String from;
        if (car.standstill) {
            value = 0;
            from = "standstill";
            valueAt = now;
        } else if (carValue >= 0f) {
            value = Math.min(Math.round(carValue), 999);
            from = source == SOURCE_REAL ? "car (true speed)" : "car (shown speed)";
            valueAt = now;
        } else if (navAt != 0) {
            value = shown(lastNav);
            from = "navigation";
            if (navAt > valueAt) valueAt = navAt;
        } else {
            return; // nothing known yet
        }
        if (!from.equals(using)) {
            using = from;
            log(cat("speed from: ", from));
        }
        compare(now);
        if (now - valueAt >= FRESH_MS) {
            return; // no speed for a while: the file ages and the player hides the badge
        }
        String line = new StringBuffer(24).append(value).append(' ').append(unit).append(' ')
                .append(limit()).append(' ').append(car.night ? 1 : 0).toString();
        if (line.equals(written) && now - writtenAt < HEARTBEAT_MS) {
            return;
        }
        writeState(line, now);
        if (!firstLogged) {
            firstLogged = true;
            log(cat("first value: ", line));
        }
    }

    private void pollNav(long now) throws Exception {
        if (container == null) {
            Class c = Class.forName("de.audi.tghu.navi.app.command.DSIResponseContainer");
            position = c.getMethod("getSoPosPosition", new Class[0]);
            speed = Class.forName("org.dsi.ifc.navigation.PosPosition").getField("speed");
            try {
                container = c.getMethod("getInstance", new Class[0]);
            } catch (NoSuchMethodException newer) { // there the Navigation has it
                Class n = Class.forName("de.audi.tghu.navi.app.Navigation");
                navigation = n.getMethod("getInstance", new Class[0]);
                container = n.getMethod("getDsiResponseContainer", new Class[0]);
            }
        }
        Object nav = navigation == null ? null : navigation.invoke(null, new Object[0]);
        if (navigation != null && nav == null) {
            return; // not up yet, or a unit without navigation
        }
        Object box = container.invoke(nav, new Object[0]);
        Object pos = box == null ? null : position.invoke(box, new Object[0]);
        if (pos == null) {
            return;
        }
        int v = speed.getInt(pos);
        if (pos != last || v != lastNav) {
            last = pos;
            lastNav = v;
            navAt = now;
        }
    }

    /* Every COMPARE_MS: both speeds side by side, and once a minute the car's update rate. */
    private void compare(long now) {
        if (now - rateAt >= RATE_MS) {
            long n = car.updates;
            if (rateAt != 0) {
                log(new StringBuffer(64).append("car speed: ").append(n - rateUpdates)
                        .append(" updates in the last minute").toString());
            }
            rateAt = now;
            rateUpdates = n;
        }
        if (now - comparedAt < COMPARE_MS) {
            return;
        }
        comparedAt = now;
        StringBuffer b = new StringBuffer(96).append("cmp nav ");
        if (navAt == 0) b.append('-');
        else b.append(shown(lastNav)).append(now - navAt > 5000L ? " (old)" : "");
        b.append(", car shown ");
        speedText(b, car.shownAt, car.shown, car.shownUnit, now);
        b.append(", real ");
        speedText(b, car.realAt, car.real, car.realUnit, now);
        b.append(car.standstill ? ", standstill" : "");
        detail(b.toString());
    }

    private void speedText(StringBuffer b, long at, float v, int u, long now) {
        if (at == 0) {
            b.append('-');
            return;
        }
        float x = inUnit(v, u);
        int tenths = Math.round(x * 10f);
        b.append(tenths / 10).append('.').append(Math.abs(tenths % 10));
        if (now - at >= CAR_FRESH_MS) b.append(" (held)");
    }

    /* A car speed (unit 0 km/h, 1 mph) in the badge's unit. */
    private float inUnit(float v, int carUnit) {
        if (carUnit == 1 && unit == UNIT_KMH) return v * 1.609344f;
        if (carUnit == 0 && unit == UNIT_MPH) return v / 1.609344f;
        return v < 0f ? 0f : v;
    }

    /* cm/s in the badge's unit, rounded: 1 cm/s = 0.036 km/h = 0.0223694 mph. */
    private int shown(int cms) {
        if (cms <= 0) {
            return 0;
        }
        long r = unit == UNIT_MPH ? ((long) cms * 223694L + 5000000L) / 10000000L
                : ((long) cms * 36L + 500L) / 1000L;
        return (int) Math.min(r, 999L);
    }

    /* The current limit in the badge's unit, 0 = none: the car's traffic sign
       recognition first, else the navigation's. */
    private int limit() {
        int nav = inUnit(signLimit, signUnit);
        int[] c = tsd.limit();
        int cam = c == null ? 0 : inUnit(c[0], c[1]);
        int l = cam > 0 ? cam : nav;
        String from = cam > 0 ? tsd.limitFrom : "";
        if (cam != seenCam || nav != seenNav || unit != seenUnit || !from.equals(limitSeen)) {
            seenCam = cam;
            seenNav = nav;
            seenUnit = unit;
            limitSeen = from;
            String u = unit == UNIT_MPH ? " mph" : " km/h";
            StringBuffer b = new StringBuffer(80).append("limit: camera ");
            if (cam > 0) b.append(cam).append(u);
            else b.append("none");
            if (from.length() > 0) b.append(" (").append(from).append(')');
            b.append(", navigation ");
            if (nav > 0) b.append(nav).append(u);
            else b.append("none");
            b.append(" -> ").append(cam > 0 ? "camera" : nav > 0 ? "navigation" : "none");
            log(b.toString());
        }
        return l;
    }

    /* A limit (unit 0 km/h, 1 mph) in the badge's unit, 0 = none. */
    private int inUnit(int l, int u) {
        if (l <= 0) {
            return 0;
        }
        if (u == 1 && unit == UNIT_KMH) {
            return (int) (((long) l * 1609344L + 500000L) / 1000000L);
        }
        if (u == 0 && unit == UNIT_MPH) {
            return (int) (((long) l * 1000000L + 804672L) / 1609344L);
        }
        return l;
    }

    /* New file, then renamed over the old one, so the player never reads half a line. */
    private void writeState(String line, long now) {
        File tmp = new File(cat(STATE, ".new"));
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            out.write(cat(line, "\n").getBytes());
            out.close();
            out = null;
            if (!tmp.renameTo(new File(STATE))) {
                /* /tmp is /dev/shmem on the units, which cannot rename: write
                   the file itself (as VCViewWatcher does); the player shows
                   "--" if it ever reads it half written. */
                if (!renameFailed) {
                    renameFailed = true;
                    log("state file: rename not possible here, written in place");
                }
                out = new FileOutputStream(STATE);
                out.write(cat(line, "\n").getBytes());
                out.close();
                out = null;
                tmp.delete();
            }
            written = line;
            writtenAt = now;
        } catch (Throwable t) {
            log(cat("state file failed: ", t));
        } finally {
            try {
                if (out != null) out.close();
            } catch (Throwable ignored) {
            }
        }
    }

    // ---------------------------------------------------------------- limit

    private void subscribe() throws Exception {
        Object dsi = service("org.dsi.ifc.trafficregulation.DSITrafficRegulation");
        if (dsi == null) {
            if (signDsi == null) log("limit: no DSITrafficRegulation service yet");
            return;
        }
        Class base = Class.forName("org.dsi.ifc.base.DSIBase");
        Class[] sig = new Class[] {Integer.TYPE, Class.forName("org.dsi.ifc.base.DSIListener")};
        for (int i = 0; i < SIGN_ATTRS.length; i++) {
            Object[] args = new Object[] {new Integer(SIGN_ATTRS[i]), this};
            if (dsi == signDsi) {
                base.getMethod("clearNotification", sig).invoke(dsi, args); // no second copy of us
            }
            base.getMethod("setNotification", sig).invoke(dsi, args);
        }
        if (dsi != signDsi) {
            log(cat("limit: subscribed on ", dsi.getClass().getName()));
        } else {
            // what came since the last subscribe; the same again is not logged
            String calls = new StringBuffer(96).append(signCalls).append(" current sign (").append(signInvalid)
                    .append(" not valid), ").append(aheadCalls).append(" signs ahead, ").append(countryCalls)
                    .append(" country speeds").toString();
            if (!calls.equals(callsSeen)) {
                callsSeen = calls;
                log(cat("limit: subscribed again; from the navigation since: ", calls));
            }
        }
        signCalls = 0;
        signInvalid = 0;
        aheadCalls = 0;
        countryCalls = 0;
        signDsi = dsi;
    }

    private void unsubscribe() {
        Object dsi = signDsi;
        signDsi = null;
        subscribedAt = 0;
        signLimit = 0;
        if (dsi == null) {
            return;
        }
        try {
            Class base = Class.forName("org.dsi.ifc.base.DSIBase");
            Class[] sig = new Class[] {Integer.TYPE, Class.forName("org.dsi.ifc.base.DSIListener")};
            for (int i = 0; i < SIGN_ATTRS.length; i++) {
                base.getMethod("clearNotification", sig).invoke(dsi, new Object[] {new Integer(SIGN_ATTRS[i]), this});
            }
        } catch (Throwable t) {
            log(cat("limit: unsubscribe failed: ", t));
        }
    }

    /**
     * The interface's framework, null while it is not up. The newer units
     * (AU37x, AUG22, AU43x, AU62x, AU276) keep it in their widgets' base
     * class, which the older ones do not have; there the navigation hands it
     * out. SpeedPlace uses this too.
     */
    static Object framework() throws Exception {
        Class widget;
        try {
            widget = Class.forName("de.esolutions.hmi.widgets.audi.base.AbstractWidget");
        } catch (ClassNotFoundException older) {
            return Class.forName("de.audi.tghu.navi.app.Navigation")
                    .getMethod("getFramework", new Class[0]).invoke(null, new Object[0]);
        }
        return widget.getField("framework").get(null);
    }

    /* A stock OSGi service by interface name, through the framework's own BundleContext. */
    static Object service(String name) throws Exception {
        Object fw = framework();
        Object bc = fw == null ? null : Class.forName("de.audi.atip.base.IFrameworkAccess")
                .getMethod("getBundleCxt", new Class[0]).invoke(fw, new Object[0]);
        Class bcc = Class.forName("org.osgi.framework.BundleContext");
        Object ref = bc == null ? null : bcc.getMethod("getServiceReference",
                new Class[] {Class.forName("java.lang.String")}).invoke(bc, new Object[] {name});
        return ref == null ? null : bcc.getMethod("getService",
                new Class[] {Class.forName("org.osgi.framework.ServiceReference")}).invoke(bc, new Object[] {ref});
    }

    /* SpeedLimitInfo: speedLimit, speedLimitType (1 a limit, 2 recommended), speedUnit (0 km/h, 1 mph). */
    public void updateCurrentTrafficSign(TrafficSignInformation sign, int valid) {
        int l = 0, u = 0;
        String from = "none";
        signCalls++;
        if (valid != 1) {
            signInvalid++;
        }
        if (valid != signValid) {
            signValid = valid;
            log(new StringBuffer(64).append("navigation sign: valid flag ").append(valid)
                    .append(sign == null ? ", no sign" : "").toString());
        }
        try {
            if (sign != null && valid == 1) {
                Class sc = sign.getClass();
                int info = -1, infoType = 0, infoUnit = 0;
                Object o = sc.getField("highestPrioritySpeedLimit").get(sign);
                if (o != null) {
                    Class c = o.getClass();
                    info = c.getField("speedLimit").getInt(o);
                    infoType = c.getField("speedLimitType").getInt(o);
                    infoUnit = c.getField("speedUnit").getInt(o);
                }
                int prio = field(sign, "highestPrioritySign");
                int[] t = {field(sign, "trafficSignOne"), field(sign, "trafficSignTwo"), field(sign, "trafficSignThree")};
                String seen = new StringBuffer(96).append("prio ").append(prio).append(", signs ").append(t[0])
                        .append(' ').append(t[1]).append(' ').append(t[2]).append(" (sources ")
                        .append(field(sign, "trafficSignOneSource")).append(' ').append(field(sign, "trafficSignTwoSource"))
                        .append(' ').append(field(sign, "trafficSignThreeSource")).append("), speed limit ").append(info)
                        .append(" type ").append(infoType).append(" unit ").append(infoUnit).toString();
                if (!seen.equals(signSeen)) {
                    signSeen = seen;
                    log(cat("navigation sign content: ", seen));
                }
                if (infoType == 1 && info > 0) {
                    l = info;
                    u = infoUnit;
                    from = "limit field";
                } else {
                    // the sign that comes first, then the others in order
                    for (int k = 0; k < 4; k++) {
                        int i = k == 0 ? prio - 1 : k - 1;
                        if (i < 0 || i > 2 || k > 0 && i == prio - 1) {
                            continue;
                        }
                        int v = signLimit(t[i]);
                        if (v != 0) {
                            l = v > 0 ? v : 0;
                            u = unit == UNIT_MPH ? 1 : 0; // a sign's number is in the road's own unit
                            from = v > 0 ? cat("sign type ", new Integer(t[i])) : cat("end sign ", new Integer(t[i]));
                            break;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            log(cat("limit: sign not read: ", t));
        }
        if (l != signLimit || u != signUnit) {
            signLimit = l;
            signUnit = u;
            log(new StringBuffer(64).append("navigation sign: ").append(l).append(u == 1 ? " mph" : " km/h")
                    .append(l == 0 ? " (none)" : "").append(", from ").append(from).toString());
        }
    }

    /* A sign type's speed limit: above 0 a limit, -1 its end, 0 no speed sign
       (or one without a number). */
    static int signLimit(int type) {
        if (type >= 2 && type <= 28) {
            return SIGN_LIMITS[type - 2];
        }
        if (type >= 30 && type <= 55) {
            return SIGN_LIMITS[type - 30];
        }
        if (type == 122) {
            return 250;
        }
        if (type == 125) {
            return 200;
        }
        if (type >= 60 && type <= 114 || type == 119 || type == 120 || type == 121 || type == 123 || type == 124) {
            return -1;
        }
        return 0;
    }

    private static int field(Object o, String name) {
        try {
            return o.getClass().getField(name).getInt(o);
        } catch (Throwable t) {
            return 0;
        }
    }

    public void updateCountrySpeedInformation(RoadClassSpeedInfo[] info, int valid) {
        countryCalls++;
    }

    /* Only logged for now: each sign ahead as its types (by priority), the distance and time to it. */
    public void updateTrafficSignOnRoute(TrafficSignInformationOnRoute[] signs, int valid) {
        aheadCalls++;
        try {
            StringBuffer b = new StringBuffer(160).append("valid ").append(valid).append(", ")
                    .append(signs == null ? 0 : signs.length).append(" signs");
            for (int i = 0; signs != null && i < signs.length && i < 5; i++) {
                Object on = signs[i];
                if (on == null) {
                    continue;
                }
                Class c = on.getClass();
                Object info = c.getField("info").get(on);
                b.append(i == 0 ? ": " : "; ");
                if (info != null) {
                    b.append(field(info, "trafficSignOne")).append('/').append(field(info, "trafficSignTwo"))
                            .append('/').append(field(info, "trafficSignThree"));
                }
                b.append(" at ").append(c.getField("distance").getLong(on)).append(" m, ")
                        .append(c.getField("remainingTime").getLong(on)).append(" s");
            }
            String seen = b.toString();
            if (!seen.equals(aheadSeen)) {
                aheadSeen = seen;
                log(cat("navigation signs ahead: ", seen));
            }
        } catch (Throwable t) {
            log(cat("limit: signs ahead not read: ", t));
        }
    }

    public void requestRoadClassSpeedInfoForCountryResult(RoadClassSpeedInfo[] info, int valid) {
    }

    public void updateTrailerStatus(int status, int valid) {
    }

    public void asyncException(int code, String message, int requestType) {
        log(new StringBuffer(64).append("limit: DSI exception ").append(code).append(' ').append(message)
                .append(" request ").append(requestType).toString());
    }

    // ---------------------------------------------------------------- common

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

    /* The whole line is in the settings: at the start or after a newline. */
    private static boolean has(String text, String line) {
        return text.startsWith(line) || text.indexOf(cat("\n", line)) >= 0;
    }

    static String cat(String a, Object b) {
        return new StringBuffer(a).append(b).toString();
    }

    /* A "cmp" line: dropped once the file reaches DETAIL_MAX, so the rest still fits. */
    private static void detail(String what) {
        write(stamp(what), DETAIL_MAX);
    }

    /* Any other line, after its time in ms since the badge was switched on. */
    static void log(String what) {
        write(stamp(what), LOG_MAX);
    }

    private static String stamp(String what) {
        return new StringBuffer(what.length() + 12).append(t0 == 0 ? 0 : System.currentTimeMillis() - t0)
                .append(' ').append(what).toString();
    }

    private static void write(String what, long max) {
        synchronized (FILE) { // the DSI threads log while the worker logs the rest
            FileOutputStream out = null;
            try {
                if (new File(LOG).length() >= max) {
                    return;
                }
                out = new FileOutputStream(LOG, true);
                out.write(new StringBuffer(what.length() + 2).append(what).append('\n').toString().getBytes());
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
