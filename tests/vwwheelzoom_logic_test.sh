#!/bin/bash
# The VW cockpit-map state (ClusterMapVWWheelZoom.jar) against stand-ins for
# the stock navigation classes, with the same access (package-private
# classes and methods, getHsm() in a superclass, the feature flag behind an
# interface), loaded by a different class loader from the jar: a different
# runtime package, as J9 treats the jar and lsd.jxe.
#  1. With no CarPlay stream every roller event takes the stock path.
#  2. With CarPlay on the cockpit, single steps go to UDP 19822 as "MZ01" +
#     the step, and the stock zoom is left alone; held and press stay stock.
#
#   tests/vwwheelzoom_logic_test.sh [ClusterMapVWWheelZoom.jar]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR=${1:-"$ROOT/build/ClusterMapVWWheelZoom.jar"}
T=$(mktemp -d)
mkdir -p "$T/fakes"
javac --release 8 -nowarn -d "$T/fakes" $(find "$ROOT/tests/vwwheelzoom_fakes" -name '*.java')
cat > "$T/Run.java" <<'JAVA'
import java.lang.reflect.*;
import java.net.*;

public class Run {
    static StringBuffer log;
    static Object state;
    static Class<?> ev;
    static Method handle;

    static void send(int id, int value) throws Exception {
        Object e = ev.getConstructor(int.class, int.class).newInstance(id, value);
        Object r = handle.invoke(state, e);
        if (id > 4 && id != 1073744564 && r == null) throw new IllegalStateException("event " + id + " not handed to the parent");
    }

    static void expect(String what, String want) {
        if (!log.toString().equals(want)) {
            System.out.println("FAIL  " + what + "\n      got:      " + log + "\n      expected: " + want);
            System.exit(1);
        }
        System.out.println("ok    " + what);
        log.setLength(0);
    }

    public static void main(String[] a) throws Exception {
        URLClassLoader stock = new URLClassLoader(new URL[] {new java.io.File(a[0]).toURI().toURL()}, ClassLoader.getPlatformClassLoader());
        URLClassLoader jar = new URLClassLoader(new URL[] {new java.io.File(a[1]).toURI().toURL()}, stock) {
            protected Class<?> loadClass(String n, boolean r) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(n)) {
                    Class<?> c = findLoadedClass(n);
                    if (c == null && (n.startsWith("local.") || n.endsWith("MapViewerKombiStateVisible"))) c = findClass(n);
                    return c != null ? c : super.loadClass(n, r);
                }
            }
        };
        String K = "de.vw.mib.asl.internal.navigation.map.kombi.";
        Class<?> targetClass = stock.loadClass(K + "MapViewerKombiTargetHSM");
        Object target = targetClass.getConstructor().newInstance();
        Class<?> hsmState = stock.loadClass("de.vw.mib.genericevents.hsm.HsmState");
        Class<?> visible = jar.loadClass(K + "MapViewerKombiStateVisible");
        if (visible.getClassLoader() != jar) throw new IllegalStateException("state not from the jar loader");
        Object parent = java.lang.reflect.Proxy.newProxyInstance(stock, new Class<?>[] {hsmState}, (p, m, args) -> null);
        state = visible.getConstructor(targetClass, String.class, hsmState).newInstance(target, "stateVisible", parent);
        ev = stock.loadClass("de.vw.mib.genericevents.EventGeneric");
        handle = visible.getMethod("handle", ev);
        log = (StringBuffer) stock.loadClass(K + "Calls").getField("LOG").get(null);
        int ROLLER = 1073744564;

        send(2, 0);
        expect("entry: last zoom (in range) recommended", "recommended(1000) ");
        send(3, 0);
        expect("start: zoom to the cockpit map and display, map visible", "dsi.zoom(1000) bap(10,false) visible ");
        visible.getMethod("dsiMapViewerControlUpdateViewVisible", boolean.class, int.class).invoke(state, true, 0);
        expect("DSI view visible reaches the model", "modelVisible ");
        send(ROLLER, 1);
        expect("roller +1, no CarPlay: stock step", "auto(false) bap(25,false) dsi.zoom(2500) pool.zoom(2500) ");
        send(ROLLER, -1);
        expect("roller -1, no CarPlay: stock step", "auto(false) bap(15,false) dsi.zoom(1500) pool.zoom(1500) ");
        send(ROLLER, 127);
        expect("roller held up: continuous zoom in", "auto(false) transIn ");
        send(ROLLER, -128);
        expect("roller held down: continuous zoom out", "auto(false) transOut ");
        send(ROLLER, 0);
        expect("press: auto zoom on", "auto(true) bap(25,true) dsi.zoom(2500) ");
        send(2, 0);
        expect("entry with auto zoom: its last zoom", "pool.zoom(2500) recommended(2500) ");
        send(ROLLER, 0);
        expect("press: auto zoom off", "auto(false) bap(25,false) ");
        send(99, 0);
        expect("other events: to the parent, nothing done", "");

        // CarPlay on the cockpit: single steps go to the hook, not the car.
        DatagramSocket hook = new DatagramSocket(19822, InetAddress.getByName("127.0.0.1"));
        hook.setSoTimeout(2000);
        java.nio.file.Files.write(new java.io.File(a[3]).toPath(), "1\n".getBytes());
        java.nio.file.Files.write(new java.io.File(a[2]).toPath(), "streaming\n".getBytes());
        int[] steps = {1, -1};
        for (int s : steps) {
            send(ROLLER, s);
            byte[] b = new byte[16];
            DatagramPacket p = new DatagramPacket(b, b.length);
            hook.receive(p);
            String head = new String(b, 0, 4);
            int n = ((b[4] & 255) << 24) | ((b[5] & 255) << 16) | ((b[6] & 255) << 8) | (b[7] & 255);
            if (p.getLength() != 8 || !head.equals("MZ01") || n != s) {
                System.out.println("FAIL  datagram " + head + " " + n + " (" + p.getLength() + " bytes) for step " + s);
                System.exit(1);
            }
            expect("roller " + s + " with CarPlay: MZ01 " + s + " to the hook, stock zoom untouched", "");
        }
        send(ROLLER, 127);
        expect("held with CarPlay: still the stock state (not sent)", "auto(false) transIn ");
        hook.close();
    }
}
JAVA
# The jar reads these fixed paths (as on the unit); the test writes and
# removes them, so it must not run where they already exist.
STATE=/tmp/mibr-carplay111.state PID=/tmp/carplay_cluster.pid
for f in "$STATE" "$PID"; do
    [ ! -e "$f" ] || { echo "FAIL  $f exists here; the test needs it absent"; rm -rf "$T"; exit 1; }
done
trap 'rm -rf "$T"; rm -f "$STATE" "$PID"' EXIT
java "$T/Run.java" "$T/fakes" "$JAR" "$STATE" "$PID"
