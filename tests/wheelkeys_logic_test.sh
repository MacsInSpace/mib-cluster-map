#!/bin/bash
# WheelKeys (steering-wheel keys as next/previous track) against stand-ins
# for the stock HMI: the button models, their listeners and the service that
# hands them out (tests/wheelkeys_fakes). Three runs (log, no line, remap), one start
# per boot: "log" must pass every key on unchanged; "remap" must turn the
# voice key (140001, a BufferedButtonModel) into the stock next key (240002)
# and the nav-info key (40961) into the stock previous key (240003), hold
# back the voice key's other models, wrap again when the stock code sets a
# new listener, and follow the green menu's switches (one key back to stock,
# then all off) without a restart.
#
#   tests/wheelkeys_logic_test.sh [ClusterMapWheelZoom.jar]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR=${1:-"$ROOT/build/ClusterMapWheelZoom.jar"}
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/fakes"
SRCS=()
while IFS= read -r -d '' f; do SRCS+=("$f"); done < <(find "$ROOT/tests/wheelkeys_fakes" -name '*.java' -print0)
javac --release 8 -nowarn -d "$T/fakes" "${SRCS[@]}"
cat > "$T/Run.java" <<'JAVA'
import java.lang.reflect.*;
import java.net.*;

public class Run {
    static Class<?> c(ClassLoader l, String n) throws Exception { return Class.forName(n, true, l); }

    public static void main(String[] a) throws Exception {
        String mode = a[2];
        URLClassLoader l = new URLClassLoader(new URL[] {
            new java.io.File(a[0]).toURI().toURL(), new java.io.File(a[1]).toURI().toURL()},
            ClassLoader.getPlatformClassLoader());
        Object hmi = c(l, "de.audi.tghu.navi.app.Navigation").getField("fw").get(null);
        hmi = hmi.getClass().getField("hmi").get(hmi);
        Method get = hmi.getClass().getMethod("getButtonModel", int.class);
        Constructor<?> rec = c(l, "de.audi.atip.hmi.model.Recorder").getConstructor(String.class);
        Class<?> bl = c(l, "de.audi.atip.hmi.model.ButtonListener");
        int[] ids = {140001, 140002, 40961, 240002, 240003, 240020};
        String[] names = {"sds", "sdslong", "navi", "tm", "tm", "phone"};
        for (int i = 0; i < ids.length; i++) {
            Object m = get.invoke(hmi, ids[i]);
            m.getClass().getMethod("setButtonListener", bl).invoke(m, rec.newInstance(names[i]));
        }
        StringBuffer log = (StringBuffer) c(l, "de.audi.atip.hmi.model.ButtonModel").getField("LOG").get(null);
        c(l, "local.clustermap.WheelKeys").getMethod("start").invoke(null);
        Thread.sleep(800);   // first wrapping round

        press(get, hmi, 140001); press(get, hmi, 40961); event(get, hmi, 140002, "keyPressed");
        event(get, hmi, 40961, "keyTyped");
        String got1 = log.toString(); log.setLength(0);

        // The stock code sets a new listener on the voice key: wrapped again.
        Object v = get.invoke(hmi, 140001);
        v.getClass().getMethod("setButtonListener", bl).invoke(v, rec.newInstance("sds2"));
        Thread.sleep(2600);
        press(get, hmi, 140001);
        // A key that reports only "typed" (no press of its own for 1.5 s).
        event(get, hmi, 40961, "keyTyped");
        String got2 = log.toString();

        String want1, want2;
        if (mode.equals("log") || mode.equals("default")) {
            want1 = "sds:down(140001) sds:up(140001) navi:down(40961) navi:up(40961) sdslong:down(140002) navi:typed(40961) ";
            want2 = "sds2:down(140001) sds2:up(140001) navi:typed(40961) ";
        } else {
            // The voice key's long model is held back; "typed" right after a
            // press/release pair is not a second skip.
            want1 = "tm:down(240002) tm:up(240002) tm:down(240003) tm:up(240003) ";
            want2 = "tm:down(240002) tm:up(240002) tm:down(240003) tm:up(240003) ";
        }
        if (mode.equals("remap")) {
            // In a CarPlay call (CallLog sets the state): ringing, voice
            // answers and nav-info refuses (CallLog, absent here: nothing
            // reaches a model); active, both hang up.
            Field cs = c(l, "local.clustermap.WheelKeys").getDeclaredField("callStatus");
            cs.setAccessible(true);
            log.setLength(0);
            cs.setInt(null, 3); press(get, hmi, 140001); Thread.sleep(400); press(get, hmi, 40961);
            cs.setInt(null, 1); press(get, hmi, 40961);
            cs.setInt(null, 0); Thread.sleep(400); press(get, hmi, 140001);
            String got3 = log.toString();
            String want3 = "phone:down(240020) phone:up(240020) "
                    + "phone:down(240020) phone:up(240020) tm:down(240002) tm:up(240002) ";
            System.out.println("in a call: " + got3);
            if (!got3.equals(want3)) { System.out.println("FAIL  in a call, expected: " + want3); System.exit(1); }
        }
        System.out.println(mode + " calls: " + got1 + "| " + got2);
        if (!got1.equals(want1)) { System.out.println("FAIL  expected: " + want1); System.exit(1); }
        if (!got2.equals(want2)) { System.out.println("FAIL  after a new stock listener, expected: " + want2); System.exit(1); }
        System.out.println("ok    " + mode);
        if (mode.equals("remap")) {
            // A lone release of the remapped voice key (after a double press,
            // as on the car) reaches neither the stock key nor the speech dialog.
            log.setLength(0);
            event(get, hmi, 140001, "keyReleased");
            if (log.length() != 0) { System.out.println("FAIL  lone release passed on: " + log); System.exit(1); }
            System.out.println("ok    lone release of a remapped key held back");

            // Double taps (on by default): the second tap does the stock job
            // and one tap of the opposite stock key cancels the first skip.
            // The nav-info key sends pressed/typed/released per tap (as on
            // the car); the voice key's second tap comes as model 140003.
            Thread.sleep(400);
            log.setLength(0);
            tap3(get, hmi, 40961); tap3(get, hmi, 40961);
            String wantNav = "tm:down(240003) tm:up(240003) tm:down(240002) tm:up(240002) "
                + "navi:down(40961) navi:typed(40961) navi:up(40961) ";
            if (!log.toString().equals(wantNav)) { System.out.println("FAIL  nav-info double tap, expected: " + wantNav + " got: " + log); System.exit(1); }
            System.out.println("ok    nav-info double tap: repeat announcement, skip cancelled");
            Thread.sleep(400);
            log.setLength(0);
            event(get, hmi, 140001, "keyPressed"); event(get, hmi, 140001, "keyTyped"); event(get, hmi, 140001, "keyReleased");
            event(get, hmi, 140003, "keyPressed"); event(get, hmi, 140003, "keyTyped"); event(get, hmi, 140001, "keyReleased");
            String wantVoice = "tm:down(240002) tm:up(240002) tm:down(240003) tm:up(240003) "
                + "sds2:down(140001) sds2:typed(140001) sds2:up(140001) ";
            if (!log.toString().equals(wantVoice)) { System.out.println("FAIL  voice double tap, expected: " + wantVoice + " got: " + log); System.exit(1); }
            System.out.println("ok    voice double tap: speech dialog, skip cancelled");
            // Too slow for a double tap: two skips.
            Thread.sleep(400);
            log.setLength(0);
            tap3(get, hmi, 40961); Thread.sleep(450); tap3(get, hmi, 40961);
            String wantSlow = "tm:down(240003) tm:up(240003) tm:down(240003) tm:up(240003) ";
            if (!log.toString().equals(wantSlow)) { System.out.println("FAIL  slow second tap, expected: " + wantSlow + " got: " + log); System.exit(1); }
            System.out.println("ok    slow second tap is another skip");
            // Double tap switched off for the voice key in the menu.
            java.nio.file.Files.write(java.nio.file.Paths.get(a[3]),
                "CLUSTERMAP_WHEEL_KEYS=remap\nCLUSTERMAP_WHEEL_KEYS_DOUBLE_NEXT=0\n".getBytes());
            Thread.sleep(2600);
            log.setLength(0);
            event(get, hmi, 140001, "keyPressed"); event(get, hmi, 140001, "keyReleased");
            event(get, hmi, 140003, "keyPressed"); event(get, hmi, 140003, "keyTyped"); event(get, hmi, 140001, "keyReleased");
            String wantOff = "tm:down(240002) tm:up(240002) ";
            if (!log.toString().equals(wantOff)) { System.out.println("FAIL  voice double tap off, expected: " + wantOff + " got: " + log); System.exit(1); }
            System.out.println("ok    voice double tap off: only the skip");
            // The green menu switches one button back to stock: the other
            // stays remapped, with no restart.
            java.nio.file.Files.write(java.nio.file.Paths.get(a[3]),
                "CLUSTERMAP_WHEEL_KEYS=remap\nCLUSTERMAP_WHEEL_KEYS_PREV=0\n".getBytes());
            Thread.sleep(2600);
            log.setLength(0);
            press(get, hmi, 40961); press(get, hmi, 140001);
            String want3 = "navi:down(40961) navi:up(40961) tm:down(240002) tm:up(240002) ";
            if (!log.toString().equals(want3)) { System.out.println("FAIL  nav-info key back to stock, expected: " + want3 + " got: " + log); System.exit(1); }
            System.out.println("ok    one key back to stock from the menu");
            // ... and all of it off: the voice key and its long press reach
            // the speech dialog again.
            java.nio.file.Files.write(java.nio.file.Paths.get(a[3]), "CLUSTERMAP_WHEEL_KEYS=0\n".getBytes());
            Thread.sleep(2600);
            log.setLength(0);
            press(get, hmi, 140001); event(get, hmi, 140002, "keyPressed"); press(get, hmi, 40961);
            String want4 = "sds2:down(140001) sds2:up(140001) sdslong:down(140002) navi:down(40961) navi:up(40961) ";
            if (!log.toString().equals(want4)) { System.out.println("FAIL  switched off, expected: " + want4 + " got: " + log); System.exit(1); }
            System.out.println("ok    switched off from the menu, every key stock");
        }
        System.exit(0);
    }

    /* One tap as the car's nav-info key reports it: pressed, typed, released. */
    static void tap3(Method get, Object hmi, int id) throws Exception {
        event(get, hmi, id, "keyPressed");
        event(get, hmi, id, "keyTyped");
        event(get, hmi, id, "keyReleased");
    }

    static void press(Method get, Object hmi, int id) throws Exception {
        event(get, hmi, id, "keyPressed");
        event(get, hmi, id, "keyReleased");
    }

    static void event(Method get, Object hmi, int id, String what) throws Exception {
        Object m = get.invoke(hmi, id);
        m.getClass().getMethod(what, int.class, int.class).invoke(m, 0, 0);
    }
}
JAVA
javac --release 11 -nowarn -d "$T" "$T/Run.java"
for MODE in log default remap; do
    # The unit's copy of gal_dualscreen.conf, as the installer writes it.
    # "default": no active line at all, which must leave every key stock
    # (off by default).
    if [ "$MODE" = default ]; then
        printf '# settings\n#CLUSTERMAP_WHEEL_KEYS=0\n' > "$T/gal_dualscreen.conf"
    else
        printf '# settings\n#CLUSTERMAP_WHEEL_KEYS=0\nCLUSTERMAP_WHEEL_KEYS=%s\n' "$MODE" > "$T/gal_dualscreen.conf"
    fi
    java -Dclustermap.wheelkeys.conf="$T/gal_dualscreen.conf" -Dclustermap.wheelkeys.delay=0 \
        -Dclustermap.wheelkeys.log="$T/wheelkeys.log" -cp "$T" Run "$JAR" "$T/fakes" "$MODE" "$T/gal_dualscreen.conf"
done
echo "--- log of the last run"
cat "$T/wheelkeys.log"
echo WHEELKEYS_LOGIC_OK
