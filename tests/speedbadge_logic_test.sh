#!/bin/bash
# The speed badge's limit logic (ClusterMapSpeed.jar's SpeedBadge) against
# stand-ins of the stock DSI classes, loaded by a different class loader from
# the jar, as on the unit:
#  - the navigation's sign types as speed limits (the stock table);
#  - the navigation's current sign: its limit field first, else the sign
#    types from the one the sign puts first, an end sign as no limit,
#    nothing from an update that is not valid or a recommended speed;
#  - km/h and mph between the sign's unit and the badge's;
#  - the camera's sign before the navigation's;
#  - all three navigation attributes let go when the badge goes off.
#
#   tests/speedbadge_logic_test.sh [ClusterMapSpeed.jar]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR=${1:-"$ROOT/build/ClusterMapSpeed.jar"}
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/fakes"
# The build's stand-ins, with the test's own in place of the ones it fills in.
SRCS=()
while IFS= read -r f; do
    rel=${f#"$ROOT/java/speedbadge/stubs/"}
    [ -f "$ROOT/tests/speedbadge_fakes/$rel" ] || SRCS+=("$f")
done < <(find "$ROOT/java/speedbadge/stubs" -name '*.java')
while IFS= read -r f; do SRCS+=("$f"); done < <(find "$ROOT/tests/speedbadge_fakes" -name '*.java')
javac --release 8 -nowarn -d "$T/fakes" "${SRCS[@]}"
cat > "$T/Run.java" <<'JAVA'
import java.lang.reflect.*;
import java.net.*;

public class Run {
    static int fails;
    static ClassLoader stock;

    static void check(String what, Object got, Object want) {
        if (String.valueOf(got).equals(String.valueOf(want))) {
            System.out.println("ok    " + what);
        } else {
            System.out.println("FAIL  " + what + ": got " + got + ", want " + want);
            fails++;
        }
    }

    static Object get(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    static void set(Object o, String name, Object v) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(o, v);
    }

    /* A current sign as the navigation sends it. */
    static Object sign(int prio, int one, int two, int three, Object limit) throws Exception {
        Class<?> c = stock.loadClass("org.dsi.ifc.trafficregulation.TrafficSignInformation");
        Object s = c.getDeclaredConstructor().newInstance();
        c.getField("highestPrioritySign").setInt(s, prio);
        c.getField("trafficSignOne").setInt(s, one);
        c.getField("trafficSignTwo").setInt(s, two);
        c.getField("trafficSignThree").setInt(s, three);
        c.getField("highestPrioritySpeedLimit").set(s, limit);
        return s;
    }

    static Object info(int limit, int type, int unit) throws Exception {
        return stock.loadClass("org.dsi.ifc.trafficregulation.SpeedLimitInfo")
                .getConstructor(int.class, int.class, int.class).newInstance(limit, type, unit);
    }

    public static void main(String[] a) throws Exception {
        System.setProperty("clustermap.speedbadge.log", a[2]);
        stock = new URLClassLoader(new URL[] {new java.io.File(a[0]).toURI().toURL()}, ClassLoader.getPlatformClassLoader());
        URLClassLoader jar = new URLClassLoader(new URL[] {new java.io.File(a[1]).toURI().toURL()}, stock) {
            protected Class<?> loadClass(String n, boolean r) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(n)) {
                    Class<?> c = findLoadedClass(n);
                    if (c == null && n.startsWith("local.")) c = findClass(n);
                    return c != null ? c : super.loadClass(n, r);
                }
            }
        };
        Class<?> sb = jar.loadClass("local.clustermap.SpeedBadge");
        if (sb.getClassLoader() != jar) throw new IllegalStateException("SpeedBadge not from the jar loader");

        // The stock table of sign types (DSITrafficRegulation).
        Method signLimit = sb.getDeclaredMethod("signLimit", int.class);
        signLimit.setAccessible(true);
        int[][] table = {
            {2, 5}, {11, 50}, {13, 60}, {15, 70}, {17, 80}, {27, 160}, {28, 200},
            {30, 5}, {39, 50}, {55, 160}, {122, 250}, {125, 200},
            {60, -1}, {114, -1}, {119, -1}, {121, -1}, {123, -1}, {124, -1},
            {0, 0}, {1, 0}, {29, 0}, {56, 0}, {115, 0}, {126, 0},
        };
        for (int[] t : table) check("sign type " + t[0], signLimit.invoke(null, t[0]), t[1]);

        Constructor<?> ctor = sb.getDeclaredConstructor();
        ctor.setAccessible(true);
        Object badge = ctor.newInstance();
        Class<?> tsi = stock.loadClass("org.dsi.ifc.trafficregulation.TrafficSignInformation");
        Method update = sb.getMethod("updateCurrentTrafficSign", tsi, int.class);
        String[][] cases = {
            // what, then the expected limit and unit (0 km/h, 1 mph)
            {"limit field 70 km/h (as an A6 C7.5 sends it)", "70", "0"},
            {"limit field -1: the sign type puts 70", "70", "0"},
            {"second sign first: 60 before 50", "60", "0"},
            {"an end-of-limit sign: no limit", "0", "0"},
            {"an update that is not valid: no limit", "0", "0"},
            {"a recommended speed is no limit", "0", "0"},
            {"limit field 30 mph", "30", "1"},
            {"the start-up empty sign (prio 1, no types, -1 mph)", "0", "0"},
        };
        Object[][] in = {
            {sign(1, 15, 0, 0, info(70, 1, 0)), 1},
            {sign(1, 15, 0, 0, info(-1, 1, 1)), 1},
            {sign(2, 11, 13, 0, null), 1},
            {sign(1, 60, 0, 0, null), 1},
            {sign(1, 15, 0, 0, info(70, 1, 0)), 2},
            {sign(1, 0, 0, 0, info(90, 2, 0)), 1},
            {sign(1, 0, 0, 0, info(30, 1, 1)), 1},
            {sign(1, 0, 0, 0, info(-1, 1, 1)), 1},
        };
        for (int i = 0; i < cases.length; i++) {
            update.invoke(badge, in[i][0], in[i][1]);
            check(cases[i][0], get(badge, "signLimit") + " " + get(badge, "signUnit"), cases[i][1] + " " + cases[i][2]);
        }
        update.invoke(badge, sign(1, 15, 0, 0, info(70, 1, 0)), 1);
        String log = new String(java.nio.file.Files.readAllBytes(new java.io.File(a[2]).toPath()));
        check("the log says where a limit came from", log.contains("navigation sign: 70 km/h, from limit field"), true);
        check("the log has the sign's content", log.contains("navigation sign content: prio 1, signs 15 0 0"), true);

        // Units: the badge's (1 km/h, 2 mph) against the sign's (0 km/h, 1 mph).
        Method inUnit = sb.getDeclaredMethod("inUnit", int.class, int.class);
        inUnit.setAccessible(true);
        check("30 mph on a km/h badge", inUnit.invoke(badge, 30, 1), 48);
        check("50 km/h on a km/h badge", inUnit.invoke(badge, 50, 0), 50);
        check("no limit stays none", inUnit.invoke(badge, -1, 0), 0);
        set(badge, "unit", 2);
        check("50 km/h on an mph badge", inUnit.invoke(badge, 50, 0), 31);
        check("30 mph on an mph badge", inUnit.invoke(badge, 30, 1), 30);
        set(badge, "unit", 1);

        // The badge's limit: the camera's sign first, the navigation's second.
        Method limit = sb.getDeclaredMethod("limit");
        limit.setAccessible(true);
        update.invoke(badge, sign(1, 11, 0, 0, info(50, 1, 0)), 1);
        check("navigation only: 50", limit.invoke(badge), 50);
        Object tsd = get(badge, "tsd");
        ((int[]) get(tsd, "type"))[0] = 1;
        ((int[]) get(tsd, "value"))[0] = 80;
        ((String[]) get(tsd, "from"))[0] = "fusion";
        check("camera 80 and navigation 50: the camera's", limit.invoke(badge), 80);
        ((int[]) get(tsd, "type"))[0] = 0;
        check("camera gone: the navigation's again", limit.invoke(badge), 50);

        // Off: every attribute subscribed is let go, not only the current sign.
        Object dsi = stock.loadClass("org.dsi.ifc.base.DSIBase").getDeclaredConstructor().newInstance();
        set(badge, "signDsi", dsi);
        Method unsubscribe = sb.getDeclaredMethod("unsubscribe");
        unsubscribe.setAccessible(true);
        unsubscribe.invoke(badge);
        check("off lets go of 2, 3 and 4", get(dsi, "calls").toString().trim(), "clear 2 clear 3 clear 4");
        check("off forgets the limit", get(badge, "signLimit"), 0);

        if (fails > 0) {
            System.out.println(fails + " failed");
            System.exit(1);
        }
        System.out.println("SPEEDBADGE_LOGIC_OK");
    }
}
JAVA
javac -nowarn -d "$T" "$T/Run.java"
java -cp "$T" Run "$T/fakes" "$JAR" "$T/speedbadge.log"
