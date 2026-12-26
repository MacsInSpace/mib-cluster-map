#!/bin/bash
# The Android Auto touchpad cursor (ClusterMapAaTouch.jar) against stand-ins
# of the stock classes, loaded by a class loader of its own as on the unit:
#  - the pad's events as AaTouch takes them: a tap clicks, a swipe moves the
#    cursor (slow and fast), an edge tap is a focus arrow by
#    CLUSTERMAP_AA_TOUCH_EDGE, a corner, the knob hides the cursor, the
#    tap-then-drag mode (CLUSTERMAP_AA_TOUCH_DRAG=2), the pad's own TAPPED,
#    the encoder steps of a pad not in map panning, keys not the pad's left
#    to the HMI, and nothing kept off the Android Auto screen;
#  - the newer interface's pads (finger positions): a tap, a long press, a
#    touch right after the knob, two fingers, a move;
#  - what the phone is told (a touchscreen, no touchpad) with the cursor on,
#    stock's answers with it off;
#  - the cursor's look (CLUSTERMAP_AA_TOUCH_LOOK): the cockpit picture, the
#    car's design, the fixed looks;
#  - the settings' parsing and the timings the car tests settled.
#
#   tests/aatouch_logic_test.sh [ClusterMapAaTouch.jar]
#
# It writes /tmp/clustermap-picture.theme (the path the jar reads) and
# removes it.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR=${1:-"$ROOT/build/ClusterMapAaTouch.jar"}
T=$(mktemp -d)
trap 'rm -rf "$T"; rm -f /tmp/clustermap-picture.theme' EXIT
mkdir -p "$T/common" "$T/old" "$T/new"
# The build's stand-ins, with the test's own in place of the ones it fills in.
SRCS=()
while IFS= read -r f; do
    rel=${f#"$ROOT/java/aatouch/stubs/"}
    [ -f "$ROOT/tests/aatouch_fakes/common/$rel" ] || SRCS+=("$f")
done < <(find "$ROOT/java/aatouch/stubs" -name '*.java')
while IFS= read -r f; do SRCS+=("$f"); done < <(find "$ROOT/tests/aatouch_fakes/common" -name '*.java')
javac --release 8 -nowarn -d "$T/common" "${SRCS[@]}"
# The interface's drawing manager tells the jar which generation it is on.
javac --release 8 -nowarn -d "$T/old" $(find "$ROOT/tests/aatouch_fakes/old" -name '*.java')
javac --release 8 -nowarn -d "$T/new" $(find "$ROOT/tests/aatouch_fakes/new" -name '*.java')
cat > "$T/Run.java" <<'JAVA'
import java.io.*;
import java.lang.reflect.*;
import java.net.*;

public class Run {
    static int fails;
    static ClassLoader stock;
    static Class<?> touch, dayNight, unit;
    static Constructor<?> touchEv, keyEv;

    static void check(String what, Object got, Object want) {
        if (String.valueOf(got).equals(String.valueOf(want))) {
            System.out.println("ok    " + what);
        } else {
            System.out.println("FAIL  " + what + ": got " + got + ", want " + want);
            fails++;
        }
    }

    static Field field(Class<?> c, String n) throws Exception {
        Field f = c.getDeclaredField(n);
        f.setAccessible(true);
        return f;
    }

    static Object get(String n) throws Exception {
        return field(touch, n).get(null);
    }

    static void set(String n, Object v) throws Exception {
        field(touch, n).set(null, v);
    }

    static Object call(Class<?> c, String n, Class<?>[] sig, Object... a) throws Exception {
        Method m = c.getDeclaredMethod(n, sig);
        m.setAccessible(true);
        return m.invoke(null, a);
    }

    /* One event as the HMI's filter hands it over, with the Android Auto screen up. */
    static boolean give(Object ev) throws Exception {
        set("onAA", Boolean.TRUE);
        set("screenCheckedAt", Long.valueOf(System.currentTimeMillis()));
        return ((Boolean) call(touch, "decide", new Class<?>[] {Object.class}, ev)).booleanValue();
    }

    static Object pad(int id, int x, int y) throws Exception {
        return touchEv.newInstance(id, x, y);
    }

    static Object key(int id, int code, int source, int dir) throws Exception {
        return keyEv.newInstance(id, code, source, dir);
    }

    static final int PRESSED = 10904, RELEASED = 10905, TAPPED = 10906, MOVED_ABS = 10911, MOVED_REL = 10912;
    static final int KEY_PRESSED = 10401, KEY_TURNED = 10403, KEY_MOVED = 10404, KNOB = 17, TOUCHPAD = 9;

    /* No press, no clicks, nothing moved, the cursor hidden. */
    static void fresh(boolean cursorUp) throws Exception {
        for (String n : new String[] {"taps", "heldClicks", "arrow", "moveX", "moveY", "edge", "heldMoveX", "heldMoveY",
                "pressMoved", "touchX", "touchY"}) {
            set(n, 0);
        }
        for (String n : new String[] {"pressActive", "tapSent", "dragMaybe", "dragging", "dragDown", "dragUp",
                "absValid", "absMulti"}) {
            set(n, Boolean.FALSE);
        }
        set("cursorUp", Boolean.valueOf(cursorUp));
        set("knobAt", Long.valueOf(0L));
        set("heldAt", Long.valueOf(0L));
        set("lastPress", Long.valueOf(0L));
        set("absAt", Long.valueOf(0L));
    }

    static Object grab() throws Exception {
        return call(touch, "mayGrab", new Class<?>[0]);
    }

    static void tap() throws Exception {
        give(pad(PRESSED, 100, 100));
        give(pad(RELEASED, 0, 0));
    }

    static void edgeTap(int dir) throws Exception {
        give(pad(PRESSED, 10, 10));
        give(key(KEY_MOVED, 0, TOUCHPAD, dir));
        give(pad(RELEASED, 0, 0));
    }

    static void load(String jar, String fakes, String kind) throws Exception {
        stock = new URLClassLoader(new URL[] {new File(fakes + "/common/").toURI().toURL(),
                new File(fakes + "/" + kind + "/").toURI().toURL()}, ClassLoader.getPlatformClassLoader());
        URLClassLoader ours = new URLClassLoader(new URL[] {new File(jar).toURI().toURL()}, stock) {
            protected Class<?> loadClass(String n, boolean r) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(n)) {
                    Class<?> c = findLoadedClass(n);
                    if (c == null && n.startsWith("local.")) c = findClass(n);
                    return c != null ? c : super.loadClass(n, r);
                }
            }
        };
        touch = ours.loadClass("local.clustermap.AaTouch");
        if (touch.getClassLoader() != ours) throw new IllegalStateException("AaTouch not from the jar loader");
        dayNight = ours.loadClass("local.clustermap.AaDayNight");
        unit = ours.loadClass("local.clustermap.AaUnit");
        touchEv = stock.loadClass("de.audi.atip.hmi.event.TouchEvent").getConstructor(int.class, int.class, int.class);
        keyEv = stock.loadClass("de.audi.atip.hmi.event.KeyEvent").getConstructor(int.class, int.class, int.class, int.class);
    }

    static void conf(String path, String text) throws Exception {
        try (FileOutputStream o = new FileOutputStream(path)) {
            o.write(text.getBytes("US-ASCII"));
        }
    }

    public static void main(String[] a) throws Exception {
        String jar = a[0], fakes = a[1], dir = a[2];
        String confPath = dir + "/gal_dualscreen.conf";
        System.setProperty("clustermap.aatouch.conf", confPath);
        System.setProperty("clustermap.aatouch.log", dir + "/aatouch.log");
        conf(confPath, "CLUSTERMAP_AA_TOUCH_CURSOR=1\n");
        older(jar, fakes, confPath);
        newer(jar, fakes, confPath);
        if (fails > 0) {
            System.out.println(fails + " failed");
            System.exit(1);
        }
        System.out.println("AATOUCH_LOGIC_OK");
    }

    /* The A6/A7 C7.5's interface (K3663): relative finger moves, its joystick after a press. */
    static void older(String jar, String fakes, String confPath) throws Exception {
        load(jar, fakes, "old");
        check("older interface found", call(unit, "kind", new Class<?>[0]), 1);

        // Off the Android Auto screen nothing is kept or counted.
        fresh(false);
        set("onAA", Boolean.FALSE);
        set("screenCheckedAt", Long.valueOf(System.currentTimeMillis()));
        check("off Android Auto: the press goes to the HMI",
                call(touch, "decide", new Class<?>[] {Object.class}, pad(PRESSED, 1, 1)), true);
        check("off Android Auto: nothing pressed", get("pressActive"), false);

        // A tap in the middle clicks, at once (drag mode 1, the default).
        fresh(false);
        check("a press on Android Auto is kept from the HMI", give(pad(PRESSED, 100, 100)), false);
        give(pad(RELEASED, 0, 0));
        check("a tap: one click", get("taps"), 1);
        check("a tap: the cursor shows", get("cursorUp"), true);
        check("a tap: no arrow", get("arrow"), 0);
        give(pad(TAPPED, 0, 0));
        check("the pad's TAPPED after it: still one click", get("taps"), 1);

        // A swipe moves the cursor, the other way round from the pad's counts, faster when fast.
        fresh(false);
        give(pad(PRESSED, 100, 100));
        give(pad(MOVED_REL, 3, 253)); // 3 steps one way, 3 the other (253 is -3)
        check("a slow move: 3 steps at 175 % (between slow 150 and fast 350)", get("moveX") + " " + get("moveY"), "-525 525");
        give(pad(MOVED_REL, 10, 0));
        check("a fast move: 10 steps at 350 %", get("moveX"), -525 - 3500);
        give(pad(RELEASED, 0, 0));
        check("a swipe is no click", get("taps"), 0);
        give(pad(TAPPED, 0, 0));
        check("the pad's TAPPED when the release was none: a click", get("taps"), 1);

        // Edge taps: the pad's joystick right after the press says which edge.
        int[][] arrows = {{2, 19}, {4, 22}, {6, 20}, {8, 21}};
        for (int[] e : arrows) {
            fresh(true);
            edgeTap(e[0]);
            check("edge " + e[0] + " (always arrows): key " + e[1] + ", no click, the cursor hides",
                    get("arrow") + " " + get("taps") + " " + get("cursorUp"), e[1] + " 0 false");
        }
        fresh(true);
        give(pad(PRESSED, 10, 10));
        check("the joystick after a press is kept from the HMI", give(key(KEY_MOVED, 0, TOUCHPAD, 2)), false);
        set("edgeMode", 0);
        fresh(true);
        edgeTap(2);
        check("edge mode 0: the edge clicks like the middle", get("arrow") + " " + get("taps"), "0 1");
        set("edgeMode", 1);
        fresh(true);
        edgeTap(2);
        check("edge mode 1, cursor showing: a click", get("arrow") + " " + get("taps"), "0 1");
        fresh(false);
        edgeTap(2);
        check("edge mode 1, cursor hidden: an arrow", get("arrow") + " " + get("taps"), "19 0");
        set("edgeMode", 2);
        fresh(false);
        edgeTap(3);
        check("a corner, cursor hidden: nothing", get("arrow") + " " + get("taps"), "0 0");
        fresh(true);
        edgeTap(3);
        check("a corner, cursor showing: a click", get("arrow") + " " + get("taps"), "0 1");

        // The knob: Android Auto's focus in use, so the cursor hides at once; the knob still works.
        fresh(true);
        check("the knob goes to the HMI", give(key(KEY_TURNED, KNOB, 0, 0)), true);
        check("the knob hides the cursor", get("cursorUp"), false);

        // Encoder steps (the pad not in map panning): still move the cursor.
        fresh(false);
        Object enc = key(KEY_TURNED, 64, TOUCHPAD, 0);
        field(enc.getClass(), "clicks").set(enc, 2);
        check("encoder steps are kept from the HMI", give(enc), false);
        give(key(KEY_TURNED, 65, TOUCHPAD, 1));
        check("encoder steps: 2 x 24 px right, 24 px up", get("moveX") + " " + get("moveY"), "4800 -2400");
        check("another key goes to the HMI", give(key(KEY_PRESSED, 30, 1, 0)), true);

        // Tap-then-drag (CLUSTERMAP_AA_TOUCH_DRAG=2): a click waits for a press that moves.
        set("dragMode", 2);
        fresh(false);
        tap();
        check("drag mode 2: a tap waits", get("taps") + " " + get("heldClicks"), "0 1");
        give(pad(PRESSED, 100, 100));
        give(pad(MOVED_REL, 4, 0));
        give(pad(MOVED_REL, 4, 0));
        check("a press that moves right after: a drag, the click is dropped",
                get("dragging") + " " + get("dragDown") + " " + get("heldClicks") + " " + get("taps"), "true true 0 0");
        give(pad(RELEASED, 0, 0));
        check("the release lifts the finger, no click", get("dragging") + " " + get("dragUp") + " " + get("taps"), "false true 0");
        fresh(false);
        tap();
        tap();
        check("a double tap: two clicks", get("taps") + " " + get("heldClicks"), "2 0");
        fresh(false);
        tap();
        set("heldAt", Long.valueOf(System.currentTimeMillis() - 1000L));
        give(pad(PRESSED, 100, 100));
        check("a press long after the tap: the click goes", get("taps") + " " + get("dragMaybe"), "1 false");
        fresh(true);
        tap();
        edgeTap(2);
        check("an edge press after a tap: the click goes, then the arrow", get("taps") + " " + get("arrow"), "1 19");
        set("dragMode", 0);
        fresh(false);
        tap();
        check("drag mode 0: clicks at once", get("taps") + " " + get("heldClicks"), "1 0");
        set("dragMode", 1);

        // The helpers and the timings the car tests settled.
        check("pad value 255 is one step the other way", call(touch, "steps", new Class<?>[] {int.class}, 255), 1);
        check("pad value 3 is three steps", call(touch, "steps", new Class<?>[] {int.class}, 3), -3);
        check("speed at 2 steps: slow", call(touch, "gain", new Class<?>[] {int.class}, 2), 150);
        check("speed at 6 steps: between", call(touch, "gain", new Class<?>[] {int.class}, 6), 250);
        check("speed at 10 steps: fast", call(touch, "gain", new Class<?>[] {int.class}, 10), 350);
        check("a corner has no arrow", call(touch, "arrowKey", new Class<?>[] {int.class}, 5), 0);
        Class<?>[] cs = {String.class, String.class, int.class};
        check("percent read", call(touch, "percent", cs, "A=1\nCLUSTERMAP_AA_TOUCH_SPEED=150\n", "CLUSTERMAP_AA_TOUCH_SPEED=", 120), 150);
        check("percent at the start", call(touch, "percent", cs, "CLUSTERMAP_AA_TOUCH_SPEED=90", "CLUSTERMAP_AA_TOUCH_SPEED=", 120), 90);
        check("percent too small: default", call(touch, "percent", cs, "CLUSTERMAP_AA_TOUCH_SPEED=20", "CLUSTERMAP_AA_TOUCH_SPEED=", 115), 115);
        check("percent too large: default", call(touch, "percent", cs, "CLUSTERMAP_AA_TOUCH_SPEED=700", "CLUSTERMAP_AA_TOUCH_SPEED=", 115), 115);
        check("percent commented out: default", call(touch, "percent", cs, "#CLUSTERMAP_AA_TOUCH_SPEED=150", "CLUSTERMAP_AA_TOUCH_SPEED=", 115), 115);
        check("digit read", call(touch, "digit", cs, "x\nCLUSTERMAP_AA_TOUCH_LOOK=4\n", "CLUSTERMAP_AA_TOUCH_LOOK=", 0), 4);
        check("digit not a digit: default", call(touch, "digit", cs, "CLUSTERMAP_AA_TOUCH_LOOK=x", "CLUSTERMAP_AA_TOUCH_LOOK=", 0), 0);
        check("a hold of 0.3 s grabs for a drag", field(touch, "HOLD_MS").get(null), 300);
        check("a click waits 0.3 s for a drag (mode 2)", field(touch, "DRAG_WAIT_MS").get(null), 300);

        // What the phone is told when the HMI starts Android Auto.
        Class<?> cfg = touch.getClassLoader().loadClass("local.clustermap.AaTouchConfig");
        Object c = call(cfg, "create", new Class<?>[0]);
        check("cursor on: our inputs", c != null && c.getClass() == cfg, true);
        Class<?> sc = c.getClass();
        check("a touchscreen", sc.getMethod("isTouchscreenAvailable").invoke(c), true);
        check("800 x 480", sc.getMethod("getTouchscreenResolutionX").invoke(c) + " " + sc.getMethod("getTouchscreenResolutionY").invoke(c), "800 480");
        check("no touchpad", sc.getMethod("isTouchpadAvailable").invoke(c), false);
        conf(confPath, "#CLUSTERMAP_AA_TOUCH_CURSOR=1\n");
        check("cursor off: stock's inputs", call(cfg, "create", new Class<?>[0]), null);
        conf(confPath, "CLUSTERMAP_AA_TOUCH_CURSOR=1\n");

        looks();
    }

    static void picture(String text, long ageMs) throws Exception {
        File f = new File("/tmp/clustermap-picture.theme");
        conf(f.getPath(), text);
        f.setLastModified(System.currentTimeMillis() - ageMs);
    }

    static boolean white() throws Exception {
        return ((Boolean) call(dayNight, "nightLook", new Class<?>[0])).booleanValue();
    }

    /* CLUSTERMAP_AA_TOUCH_LOOK: true is the white dot (night look), false the dark one. */
    static void looks() throws Exception {
        Field mode = field(dayNight, "lookMode"), night = field(dayNight, "night");
        mode.set(null, 0);
        night.set(null, -1);
        new File("/tmp/clustermap-picture.theme").delete();
        call(dayNight, "readPicture", new Class<?>[0]);
        check("automatic, nothing known: white", white(), true);
        picture("1 150\n", 0);
        check("the picture turning light is a change", call(dayNight, "readPicture", new Class<?>[0]), true);
        check("automatic, a light cockpit picture: the dark dot", white(), false);
        picture("0 40\n", 0);
        call(dayNight, "readPicture", new Class<?>[0]);
        check("automatic, a dark cockpit picture: white", white(), true);
        night.set(null, 0);
        picture("0 40\n", 60000);
        call(dayNight, "readPicture", new Class<?>[0]);
        check("automatic, an old picture: the car's day design, the dark dot", white(), false);
        picture("1 150\n", 0);
        call(dayNight, "readPicture", new Class<?>[0]);
        night.set(null, 1);
        mode.set(null, 1);
        check("the car's design (1): night, white, whatever the picture", white(), true);
        mode.set(null, 2);
        check("always for a light picture (2): the dark dot", white(), false);
        mode.set(null, 3);
        check("always for a dark picture (3): white", white(), true);

    }

    /* The newer interface (AUG22, AU37x, AU43x, AU62x, AU276): the finger's position. */
    static void newer(String jar, String fakes, String confPath) throws Exception {
        load(jar, fakes, "new");
        check("newer interface found", call(unit, "kind", new Class<?>[0]), 2);
        fresh(false);
        tap();
        check("newer: a quick tap clicks", get("taps"), 1);
        fresh(false);
        give(pad(PRESSED, 0, 0));
        set("lastPress", Long.valueOf(System.currentTimeMillis() - 500L));
        give(pad(RELEASED, 0, 0));
        check("newer: a press of 0.5 s is no click", get("taps"), 0);
        fresh(false);
        set("knobAt", Long.valueOf(System.currentTimeMillis()));
        tap();
        check("newer: a touch right after the knob is no click", get("taps"), 0);
        fresh(false);
        give(pad(PRESSED, 0, 0));
        Object two = pad(MOVED_ABS, 100, 100);
        field(two.getClass(), "fingers").set(two, 2);
        give(two);
        give(pad(RELEASED, 0, 0));
        check("newer: two fingers are no click", get("taps"), 0);
        fresh(false);
        give(pad(PRESSED, 0, 0));
        give(pad(MOVED_ABS, 100, 100));
        give(pad(MOVED_ABS, 140, 100));
        check("newer: a finger moving right moves the cursor right", ((Integer) get("moveX")) > 0, true);
        give(pad(RELEASED, 0, 0));
        check("newer: a press that moved is no click", get("taps"), 0);
        // Drag mode 1: held still, then moved. The worker's own rule decides.
        check("newer: a grab takes longer than a tap", (Long) call(touch, "holdMs", new Class<?>[0]) > (Long) field(touch, "TAP_MS").get(null), true);
        fresh(true);
        give(pad(PRESSED, 0, 0));
        give(pad(MOVED_ABS, 100, 100));
        check("newer: a still finger may grab", grab(), true);
        give(pad(MOVED_ABS, 102, 100));
        check("newer: a finger that trembles may grab", grab(), true);
        set("dragging", Boolean.TRUE);
        give(pad(MOVED_ABS, 900, 100));
        check("newer: the drag moves the cursor", ((Integer) get("moveX")) > 0, true);
        give(pad(RELEASED, 0, 0));
        give(pad(TAPPED, 0, 0));
        check("newer: the release lifts the finger, no click", get("dragging") + " " + get("dragUp") + " " + get("taps"), "false true 0");
        fresh(true);
        give(pad(PRESSED, 0, 0));
        give(pad(MOVED_ABS, 100, 100));
        give(pad(MOVED_ABS, 900, 100));
        check("newer: a slide does not grab", grab(), false);
        give(pad(RELEASED, 0, 0));
        fresh(false);
        give(pad(PRESSED, 0, 0));
        check("newer: no grab under a hidden cursor", grab(), false);
        give(pad(RELEASED, 0, 0));
        fresh(true);
        give(pad(PRESSED, 0, 0));
        set("knobAt", Long.valueOf(System.currentTimeMillis()));
        check("newer: no grab while the knob turns", grab(), false);
        fresh(true);
        give(pad(PRESSED, 0, 0));
        two = pad(MOVED_ABS, 100, 100);
        field(two.getClass(), "fingers").set(two, 2);
        give(two);
        check("newer: no grab with two fingers", grab(), false);
        // Drag mode 2: a tap, then a touch that moves.
        set("dragMode", 2);
        fresh(true);
        tap();
        check("newer, drag mode 2: a tap waits", get("taps") + " " + get("heldClicks"), "0 1");
        give(pad(PRESSED, 0, 0));
        give(pad(MOVED_ABS, 100, 100));
        give(pad(MOVED_ABS, 900, 100));
        check("newer: a touch that moves right after: a drag, the click is dropped",
                get("dragging") + " " + get("dragDown") + " " + get("heldClicks") + " " + get("taps"), "true true 0 0");
        give(pad(RELEASED, 0, 0));
        fresh(true);
        tap();
        tap();
        check("newer, drag mode 2: a double tap is two clicks", get("taps") + " " + get("heldClicks"), "2 0");
        set("dragMode", 1);
        Class<?> cfg = touch.getClassLoader().loadClass("local.clustermap.AaTouchConfig");
        Object c = call(cfg, "create", new Class<?>[0]);
        Class<?> sc = c.getClass();
        check("newer: a touchscreen of the display's size", sc.getMethod("isTouchscreenAvailable").invoke(c) + " "
                + sc.getMethod("getTouchscreenResolutionX").invoke(c) + " " + sc.getMethod("getTouchscreenResolutionY").invoke(c),
                "true 1024 480");
    }
}
JAVA
javac -nowarn -d "$T" "$T/Run.java"
java -cp "$T" Run "$JAR" "$T" "$T"
