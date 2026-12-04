#!/bin/bash
# MediaText (track title in the cockpit's media tab) against stand-ins for
# the stock HMI (tests/mediatext_fakes): the HMI service and its models, the
# cockpit's shown screens, and the CarPlay media screen built as
# CombiScreenFactory.kombiTerminalModePlay builds it. (The CarPlay DSI stubs let
# CallLog load: the call text reads its fields.) One run through the
# settings without a restart: the older single line (log, tab, layout), a
# track with no title, a new screen, the off file, then the three feature
# lines (each on its own, winning over the older line, all, none).
#
#   tests/mediatext_logic_test.sh [ClusterMapWheelZoom.jar]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR=${1:-"$ROOT/build/ClusterMapWheelZoom.jar"}
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/fakes"
SRCS=()
while IFS= read -r -d '' f; do SRCS+=("$f"); done < <(find "$ROOT/tests/mediatext_fakes" "$ROOT/java/wheelzoom/stubs/org/dsi/ifc/carplay" "$ROOT/java/wheelzoom/stubs/org/dsi/ifc/base" "$ROOT/java/wheelzoom/stubs/org/dsi/ifc/global" -name '*.java' -print0)
javac --release 8 -nowarn -d "$T/fakes" "${SRCS[@]}"
cat > "$T/Run.java" <<'JAVA'
import java.io.*;
import java.lang.reflect.*;
import java.net.*;

public class Run {
    static ClassLoader l;
    static String conf, off;
    static int failures;

    static Class<?> c(String n) throws Exception { return Class.forName(n, true, l); }

    static void write(String text) throws Exception {
        FileOutputStream o = new FileOutputStream(conf);
        o.write(text.getBytes());
        o.close();
        new File(conf).setLastModified(System.currentTimeMillis() + 1000 * (long) text.length());
    }

    static Field fld(Class<?> k, String n) throws Exception {
        Field f = k.getDeclaredField(n);
        f.setAccessible(true);
        return f;
    }

    static Object screen() throws Exception {
        return ((Object[]) c("de.audi.tghu.fwhmi.FwHMI").getField("shown").get(null))[1];
    }

    static String texts() throws Exception {
        Object s = screen();
        return (String) s.getClass().getMethod("texts").invoke(s);
    }

    static void title(String t) throws Exception {
        c("de.audi.tghu.fwhmi.FwHMI").getMethod("set", int.class, String.class).invoke(null, 1140, t);
    }

    static void newScreen() throws Exception {
        Object s = c("de.audi.tghu.hmi.view.combi.ddp2.CombiScreen").getMethod("mediaPlay").invoke(null);
        Object[] shown = (Object[]) Array.newInstance(c("de.audi.atip.hmi.view.Screen"), 4);
        shown[1] = s;
        c("de.audi.tghu.fwhmi.FwHMI").getField("shown").set(null, shown);
    }

    static int font(String row) throws Exception {
        Object s = screen();
        Object r = s.getClass().getField(row).get(s);
        return ((Integer) r.getClass().getMethod("font").invoke(r)).intValue();
    }

    static void expect(String what, String want) throws Exception {
        String got = texts();
        if (got.equals(want)) {
            System.out.println("ok    " + what + ": " + got);
        } else {
            System.out.println("FAIL  " + what + ": " + got + "\n      expected: " + want);
            failures++;
        }
    }

    public static void main(String[] a) throws Exception {
        conf = a[2] + "/gal_dualscreen.conf";
        off = a[2] + "/off";
        System.setProperty("clustermap.mediatext.conf", conf);
        System.setProperty("clustermap.mediatext.off", off);
        System.setProperty("clustermap.mediatext.log", a[2] + "/mediatext.log");
        System.setProperty("clustermap.mediatext.delay", "100");
        l = new URLClassLoader(new URL[] {
            new File(a[0]).toURI().toURL(), new File(a[1]).toURI().toURL()},
            ClassLoader.getPlatformClassLoader());
        Class<?> fwhmi = c("de.audi.tghu.fwhmi.FwHMI");
        Object hmi = fwhmi.getField("INSTANCE").get(null);
        c("de.audi.tghu.navi.app.Navigation").getField("fw").set(null, hmi);
        Method set = fwhmi.getMethod("set", int.class, String.class);
        set.invoke(null, 1140, "Doin' It Right");
        set.invoke(null, 1137, "STS, RJD2");
        set.invoke(null, 1136, "STS x RJD2");
        newScreen();
        String stock = "[Media] {Apple CarPlay} Track: Doin' It Right | Artist: STS, RJD2 | Album: STS x RJD2";
        expect("stock screen", stock);

        write("# no media text line\n");
        c("local.clustermap.MediaText").getMethod("start").invoke(null);
        Thread.sleep(1500);
        expect("no line: stock (off by default)", stock);

        write("CLUSTERMAP_MEDIA_TEXT=log\n");
        Thread.sleep(2600);
        expect("log: stock", stock);

        write("CLUSTERMAP_MEDIA_TEXT=tab\n");
        Thread.sleep(2600);
        expect("tab", "[Doin' It Right] {Apple CarPlay} Track: Doin' It Right | Artist: STS, RJD2 | Album: STS x RJD2");

        write("CLUSTERMAP_MEDIA_TEXT=layout\n");
        Thread.sleep(2600);
        String layout = "[Doin' It Right] { } Doin' It Right | STS, RJD2 | STS x RJD2";
        expect("layout", layout);

        title("");
        Thread.sleep(1200);
        expect("no title: Media in the tab", "[Media] { }  | STS, RJD2 | STS x RJD2");
        title("Next One");
        Thread.sleep(1200);
        expect("new title", "[Next One] { } Next One | STS, RJD2 | STS x RJD2");

        newScreen();   // the screen is built again each time it is shown
        Thread.sleep(1200);
        expect("new screen set up again", "[Next One] { } Next One | STS, RJD2 | STS x RJD2");

        new FileOutputStream(off).close();
        Thread.sleep(1200);
        expect("off file: stock", "[Media] {Apple CarPlay} Track: Next One | Artist: STS, RJD2 | Album: STS x RJD2");
        new File(off).delete();
        Thread.sleep(1200);
        expect("off file gone: layout again", "[Next One] { } Next One | STS, RJD2 | STS x RJD2");

        String t = "Track: Next One", ar = "Artist: STS, RJD2", al = "Album: STS x RJD2";
        String pt = "Next One", par = "STS, RJD2", pal = "STS x RJD2";
        write("CLUSTERMAP_MEDIA_TEXT=layout\nCLUSTERMAP_MEDIA_TEXT_ROWS=0\n");
        Thread.sleep(2600);
        expect("own line wins over the old one", "[Next One] { } " + t + " | " + ar + " | " + al);

        write("CLUSTERMAP_MEDIA_TEXT_TAB=1\nCLUSTERMAP_MEDIA_TEXT_ROWS=0\nCLUSTERMAP_MEDIA_TEXT_HEADER=0\n");
        Thread.sleep(2600);
        expect("tab only", "[Next One] {Apple CarPlay} " + t + " | " + ar + " | " + al);

        write("CLUSTERMAP_MEDIA_TEXT_TAB=0\nCLUSTERMAP_MEDIA_TEXT_ROWS=1\nCLUSTERMAP_MEDIA_TEXT_HEADER=0\n");
        Thread.sleep(2600);
        expect("rows only", "[Media] {Apple CarPlay} " + pt + " | " + par + " | " + pal);

        write("CLUSTERMAP_MEDIA_TEXT_TAB=0\nCLUSTERMAP_MEDIA_TEXT_ROWS=0\nCLUSTERMAP_MEDIA_TEXT_HEADER=1\n");
        Thread.sleep(2600);
        expect("header only", "[Media] { } " + t + " | " + ar + " | " + al);

        write("CLUSTERMAP_MEDIA_TEXT_TAB=1\nCLUSTERMAP_MEDIA_TEXT_ROWS=1\nCLUSTERMAP_MEDIA_TEXT_HEADER=1\n");
        Thread.sleep(2600);
        expect("all three", "[Next One] { } " + pt + " | " + par + " | " + pal);
        if (font("row1") == 0 && font("row2") == 0 && font("row3") == 0) System.out.println("ok    rows keep the stock font");
        else { System.out.println("FAIL  row font: " + font("row1") + " " + font("row2") + " " + font("row3")); failures++; }

        // A CarPlay call (CallLog's fields, as its listener sets them) on the rows.
        write("CLUSTERMAP_MEDIA_TEXT_TAB=1\nCLUSTERMAP_MEDIA_TEXT_ROWS=1\nCLUSTERMAP_MEDIA_TEXT_HEADER=1\nCLUSTERMAP_MEDIA_TEXT_CALL=1\n");
        Thread.sleep(2600);
        Class<?> cl = c("local.clustermap.CallLog");
        for (Field fd : cl.getDeclaredFields()) fd.setAccessible(true);
        fld(cl, "callName").set(null, "Jane Doe");
        fld(cl, "callNumber").set(null, "+391234567890");
        fld(cl, "callDirection").setInt(null, 0);
        fld(cl, "callStatus").setInt(null, 3);
        Thread.sleep(1200);
        expect("incoming call", "[Jane Doe] { } Jane Doe | +391234567890 | Incoming call");
        fld(cl, "callSince").setLong(null, System.currentTimeMillis() - 64300L); // 1:05 after the 1.2-s wait
        fld(cl, "callStatus").setInt(null, 1);
        Thread.sleep(1200);
        // 65 s ago, read 1.2 s later: 1:05 or, on a slow run, 1:06.
        String timed = texts();
        if (timed.equals("[Jane Doe] { } Jane Doe | +391234567890 | 1:05") || timed.equals("[Jane Doe] { } Jane Doe | +391234567890 | 1:06")) System.out.println("ok    active call, its time: " + timed);
        else { System.out.println("FAIL  active call, its time: " + timed + "\n      expected: ... | 1:05 (or 1:06)"); failures++; }
        title("Track During Call");   // stock writes a new track mid-call
        Thread.sleep(1200);
        if (texts().startsWith("[Jane Doe] { } Jane Doe | +391234567890 | 1:0")) System.out.println("ok    call text kept over a stock write");
        else { System.out.println("FAIL  call text kept over a stock write: " + texts()); failures++; }
        fld(cl, "callStatus").setInt(null, 0);
        Thread.sleep(1200);
        expect("call over: the newest track back", "[Track During Call] { } Track During Call | " + par + " | " + pal);
        String lg = new String(java.nio.file.Files.readAllBytes(new File(a[2] + "/mediatext.log").toPath()));
        if (lg.indexOf("Jane") < 0 && lg.indexOf("1234567") < 0) System.out.println("ok    no caller name or number in the log");
        else { System.out.println("FAIL  caller in the log"); failures++; }
        title("Next One");
        fld(cl, "callDirection").setInt(null, 1);
        fld(cl, "callName").set(null, "");
        fld(cl, "callStatus").setInt(null, 3);
        Thread.sleep(1200);
        expect("outgoing, number only", "[+391234567890] { } +391234567890 |  | Calling");
        write("CLUSTERMAP_MEDIA_TEXT_TAB=1\nCLUSTERMAP_MEDIA_TEXT_ROWS=1\nCLUSTERMAP_MEDIA_TEXT_HEADER=1\n");
        Thread.sleep(2600);
        expect("call line off mid-call: track back", "[Next One] { } " + pt + " | " + par + " | " + pal);
        fld(cl, "callStatus").setInt(null, 0);

        write("CLUSTERMAP_MEDIA_TEXT_TAB=0\nCLUSTERMAP_MEDIA_TEXT_ROWS=0\nCLUSTERMAP_MEDIA_TEXT_HEADER=0\nCLUSTERMAP_MEDIA_TEXT=layout\n");
        Thread.sleep(2600);
        expect("all three off, old layout line ignored", "[Media] {Apple CarPlay} " + t + " | " + ar + " | " + al);

        write("CLUSTERMAP_MEDIA_TEXT=0\n");
        Thread.sleep(2600);
        expect("0: stock", "[Media] {Apple CarPlay} " + t + " | " + ar + " | " + al);
        Class<?> h = c("de.audi.atip.hmi.event.TestHmiThread");
        String offThread = (String) h.getMethod("offThread").invoke(null);
        int posted = (Integer) h.getMethod("posted").invoke(null);
        if (offThread.equals("none") && posted > 0) System.out.println("ok    screen changes on the HMI thread only");
        else { System.out.println("FAIL  off the HMI thread: " + offThread + ", posted " + posted); failures++; }
        System.exit(failures == 0 ? 0 : 1);
    }
}
JAVA
javac -nowarn -d "$T" "$T/Run.java"
if java -cp "$T" Run "$JAR" "$T/fakes" "$T"; then
    echo "--- log"; cat "$T/mediatext.log" | sed 's/^[0-9]* //'
    echo MEDIATEXT_LOGIC_OK
else
    echo "--- log"; cat "$T/mediatext.log" 2>/dev/null
    echo MEDIATEXT_LOGIC_FAILED; exit 1
fi
