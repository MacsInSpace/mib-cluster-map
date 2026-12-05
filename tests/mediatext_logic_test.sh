#!/bin/bash
# MediaText (track title in the cockpit's media tab) against stand-ins for
# the stock HMI (tests/mediatext_fakes): the HMI service and its models, the
# cockpit's shown screens, and the CarPlay media screen built as
# CombiScreenFactory.kombiTerminalModePlay builds it. (The CarPlay DSI stubs let
# CallLog load: the call text reads its fields.) One run through the
# settings without a restart: the older single line (log, tab, layout), a
# track with no title, a new screen, the off file, then the three feature
# lines (each on its own, winning over the older line, all, none). Then the
# own tab texts: the joining and the scrolling window on their own,
# "Artist - Title" in the media tab (scrolled, a stock write, back to stock),
# and the FM and DAB tabs with and without RT+, checked on what the stand-in
# cockpit was sent (only on a repaint, as the stock refreshTerminal).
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

    static String cockpit() throws Exception {
        Object s = screen();
        return (String) s.getClass().getField("cockpit").get(s);
    }

    static void expectCockpit(String what, String want) throws Exception {
        String got = cockpit();
        if (want.equals(got)) {
            System.out.println("ok    " + what + ": cockpit \"" + got + "\"");
        } else {
            System.out.println("FAIL  " + what + ": cockpit \"" + got + "\"\n      expected: \"" + want + "\"");
            failures++;
        }
    }

    static void check(String what, boolean ok, String got) {
        if (ok) System.out.println("ok    " + what);
        else { System.out.println("FAIL  " + what + ": " + got); failures++; }
    }

    static void radioScreen(int id, int tabText) throws Exception {
        Object s = c("de.audi.tghu.hmi.view.combi.ddp2.CombiScreen").getMethod("radio", int.class, int.class)
            .invoke(null, id, tabText);
        Object[] shown = (Object[]) Array.newInstance(c("de.audi.atip.hmi.view.Screen"), 4);
        shown[2] = s;
        c("de.audi.tghu.fwhmi.FwHMI").getField("shown").set(null, shown);
    }

    static Object radio() throws Exception {
        return ((Object[]) c("de.audi.tghu.fwhmi.FwHMI").getField("shown").get(null))[2];
    }

    static String radioCockpit() throws Exception {
        Object s = radio();
        return (String) s.getClass().getField("cockpit").get(s);
    }

    static void expectRadio(String what, String want) throws Exception {
        String got = radioCockpit();
        if (want.equals(got)) {
            System.out.println("ok    " + what + ": cockpit \"" + got + "\"");
        } else {
            System.out.println("FAIL  " + what + ": cockpit \"" + got + "\"\n      expected: \"" + want + "\"");
            failures++;
        }
    }

    /* How many routing slots of a screen hold its tab. */
    static int tabSlots(Object s) throws Exception {
        Object tab = s.getClass().getField("tab").get(s);
        Object[][] rW = (Object[][]) fld(c("de.audi.tghu.hmi.view.ScreenWidget"), "replacementWidgets").get(s);
        int n = 0;
        for (Object[] slot : rW) for (Object o : slot) if (o == tab) n++;
        return n;
    }

    static String otherText(Object s) throws Exception {
        Object o = s.getClass().getField("other").get(s);
        return (String) o.getClass().getMethod("shown").invoke(o);
    }

    static void label(int id, String t) throws Exception {
        c("de.audi.tghu.fwhmi.FwHMI").getMethod("set", int.class, String.class).invoke(null, id, t);
    }

    static void ownTexts(String[] a) throws Exception {
        // The joining, on its own.
        Method join = c("local.clustermap.MediaText").getDeclaredMethod("join", String.class, String.class, String.class);
        join.setAccessible(true);
        String[][] joins = {
            {null, "STS, RJD2", "Next One", "STS, RJD2 - Next One"},
            {"Radio X", "Artist A", "Song B", "Radio X: Artist A - Song B"},
            {"Radio X", "", "Song B", "Radio X: Song B"},
            {"Radio X", "Radio X", "Song B", "Radio X: Song B"},
            {" Radio X ", " Artist A ", " Song B ", "Radio X: Artist A - Song B"},
            {"", null, "Song B", "Song B"}};
        for (String[] j : joins) {
            String got = (String) join.invoke(null, j[0], j[1], j[2]);
            check("join " + j[0] + " / " + j[1] + " / " + j[2] + " -> " + j[3], got.equals(j[3]), got);
        }

        // The scrolling window, on its own, on a clock of its own.
        Class<?> sc = c("local.clustermap.Scroller");
        Constructor<?> k = sc.getDeclaredConstructor();
        k.setAccessible(true);
        Method win = sc.getDeclaredMethod("window", String.class, int.class, int.class, long.class);
        Method busy = sc.getDeclaredMethod("busy");
        win.setAccessible(true);
        busy.setAccessible(true);
        Object once = k.newInstance(), loop = k.newInstance(), off = k.newInstance();
        String abc = "abcdefghij";
        // Called every 50 ms, as the worker asks while it scrolls: each
        // change of window, with its time.
        String wantOnce = "abcd@0 bcde@2000 cdef@2350 defg@2700 efgh@3050 fghi@3400 ghij@3750 abcd@5750 ";
        String wantLoop = "abcd@0 bcde@2000 cdef@2350 defg@2700 efgh@3050 fghi@3400 ghij@3750 abcd@5750 bcde@7750 cdef@8100 ";
        StringBuffer go = new StringBuffer(), gl = new StringBuffer();
        String po = null, pl = null;
        for (long now = 0; now <= 8200; now += 50) {
            String o = (String) win.invoke(once, abc, 4, 1, now), p = (String) win.invoke(loop, abc, 4, 2, now);
            if (!o.equals(po)) go.append(o).append('@').append(now).append(' ');
            if (!p.equals(pl)) gl.append(p).append('@').append(now).append(' ');
            po = o;
            pl = p;
        }
        check("scroll once: hold 2 s, a step every 350 ms, hold at the end, rest at the start", go.toString().equals(wantOnce), go + "\n      expected: " + wantOnce);
        check("scroll once: resting is not busy", !((Boolean) busy.invoke(once)).booleanValue(), "busy");
        check("scroll loop: moves again after the hold", gl.toString().equals(wantLoop), gl + "\n      expected: " + wantLoop);
        check("scroll loop: still busy", ((Boolean) busy.invoke(loop)).booleanValue(), "not busy");
        check("scroll off: the whole text", win.invoke(off, abc, 4, 0, 5000L).equals(abc), "cut");
        check("a text that fits: whole, not busy", win.invoke(off, "abc", 4, 2, 0L).equals("abc") && !((Boolean) busy.invoke(off)).booleanValue(), "cut or busy");
        check("a new text starts at its beginning", win.invoke(once, "0123456789", 4, 1, 9000L).equals("0123"), "not at the start");

        // "Artist - Title" in the media tab. Model 1140 holds "Next One".
        newScreen();
        write("CLUSTERMAP_MEDIA_TEXT_TAB=full\nCLUSTERMAP_MEDIA_TEXT_SCROLL=0\n");
        Thread.sleep(2600);
        String t = "Track: Next One", ar = "Artist: STS, RJD2", al = "Album: STS x RJD2";
        expect("full: artist - title in the tab", "[STS, RJD2 - Next One] {Apple CarPlay} " + t + " | " + ar + " | " + al);
        expectCockpit("full: sent to the cockpit", "STS, RJD2 - Next One");
        check("full: the tab out of the stock title slot", tabSlots(screen()) == 0, tabSlots(screen()) + " slot(s)");
        title("Next One");   // stock writes the same title again
        Thread.sleep(300);
        expectCockpit("full: a stock write of the title keeps ours", "STS, RJD2 - Next One");
        title("Next Two");
        Thread.sleep(1200);
        expectCockpit("full: a new title", "STS, RJD2 - Next Two");

        // Scrolled in 8 characters, once: start, steps, the end, back.
        // (A new setting moves the next new text: a new title here.)
        write("CLUSTERMAP_MEDIA_TEXT_TAB=full\nCLUSTERMAP_MEDIA_TEXT_WIDTH=8\nCLUSTERMAP_MEDIA_TEXT_SCROLL=once\n");
        Thread.sleep(2600);
        title("Next Six");
        String full = "STS, RJD2 - Next Six";
        long until = System.currentTimeMillis() + 13000;
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<String>();
        String bad = null, last = null;
        while (System.currentTimeMillis() < until) {
            String w = cockpit();
            if (w != null && !w.equals(full)) {
                if (w.length() != 8 || full.indexOf(w) < 0) bad = w;
                seen.add(w);
                last = w;
            }
            Thread.sleep(50);
        }
        check("scrolled: 8-character windows of the text only", bad == null, "\"" + bad + "\"");
        check("scrolled: from the start to the end", seen.contains("STS, RJD") && seen.contains("Next Six") && seen.size() >= 10, seen.toString());
        check("scrolled once: rests at the start", "STS, RJD".equals(last), "\"" + last + "\"");

        write("CLUSTERMAP_MEDIA_TEXT_TAB=0\n");
        Thread.sleep(2600);
        expect("tab off: stock again", "[Media] {Apple CarPlay} " + t.replace("One", "Six") + " | " + ar + " | " + al);
        expectCockpit("tab off: stock text sent", "Media");
        check("tab off: the tab back in its stock slot", tabSlots(screen()) == 1, tabSlots(screen()) + " slot(s)");

        // FM: model 10023 is the station name; RT+ writes 10101/10102.
        label(10023, "Radio X");
        label(10101, "Radio X");
        label(10102, "");
        radioScreen(190191, 190233);
        write("CLUSTERMAP_MEDIA_TEXT_RADIO=1\nCLUSTERMAP_MEDIA_TEXT_WIDTH=80\n");
        Thread.sleep(2600);
        expectRadio("FM, no RT+: the station name", "Radio X");
        label(10101, "Artist A");
        label(10102, "Song B");
        Thread.sleep(1200);
        expectRadio("FM, RT+: station: artist - title", "Radio X: Artist A - Song B");
        check("FM: only the tab (logical widget 0) is ours", otherText(radio()).equals("Radio X"), otherText(radio()));
        check("FM: the tab out of the station-name slot", tabSlots(radio()) == 0, tabSlots(radio()) + " slot(s)");
        label(10023, "Radio X");   // stock writes the station name again
        Thread.sleep(300);
        expectRadio("FM: a stock write of the station name keeps ours", "Radio X: Artist A - Song B");
        label(10101, "Radio X");
        label(10102, "Song C");
        Thread.sleep(1200);
        expectRadio("FM: no RT+ artist (the station name again)", "Radio X: Song C");
        label(10102, "");
        Thread.sleep(1200);
        expectRadio("FM: RT+ gone: the stock station name back", "Radio X");
        check("FM: the tab back in its slot", tabSlots(radio()) == 1, tabSlots(radio()) + " slot(s)");
        label(10023, "Radio Y");
        Thread.sleep(300);
        expectRadio("FM: stock updates the tab again", "Radio Y");

        // DAB: RT+ writes 10098/10099.
        label(10098, "Artist D");
        label(10099, "Song E");
        radioScreen(190110, 190004);
        Thread.sleep(1200);
        expectRadio("DAB, RT+: station: artist - title", "Radio Y: Artist D - Song E");
        write("CLUSTERMAP_MEDIA_TEXT_RADIO=0\n");
        Thread.sleep(2600);
        expectRadio("radio off: the stock station name back", "Radio Y");
        check("radio off: the tab back in its slot", tabSlots(radio()) == 1, tabSlots(radio()) + " slot(s)");
        String lg = new String(java.nio.file.Files.readAllBytes(new File(a[2] + "/mediatext.log").toPath()));
        check("scrolling logs the whole text, not each step", lg.indexOf("tab \"TS, RJD2\"") < 0 && lg.indexOf("tab \"STS, RJD2 - Next Six\"") >= 0, "steps in the log");
        check("the radio tab's text is not logged", lg.indexOf("Song B") < 0 && lg.indexOf("Artist A") < 0, "found in the log");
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

        ownTexts(a);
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
