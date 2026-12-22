#!/bin/bash
# MediaText (track title in the cockpit's media tab) against stand-ins for
# the stock HMI (tests/mediatext_fakes): the HMI service and its models, the
# cockpit's shown screens, and the CarPlay media screen built as
# CombiScreenFactory.kombiTerminalModePlay builds it. (The CarPlay DSI stubs let
# CallLog load: the call text reads its fields.) Two runs side by side.
# The first goes through the settings without a restart: the older single
# line (log, tab, layout), a track with no title, a new screen, the off
# file, then the three feature
# lines (each on its own, winning over the older line, all, none). The
# second starts where the first ends (off, the title "Next One"): the
# own tab texts: the joining, title case and the scrolling on their own,
# the tab's format (the title alone by default, "Artist - Title" only with
# TAB on), "Artist - Title" in the media tab (its icon, not scrolled by
# default, scrolled with the start trimmed when asked, a stock write, the
# screen connected again, back to stock), and the FM and DAB tabs with and
# without RT+
# (capitals in title case, the same screen shown again after another), checked
# on what the stand-in cockpit was sent (only on a repaint, as the stock
# refreshTerminal).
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

    /* The tab's icon (signID, as the stock AbstractCombiLabel keeps it). */
    static int sign(Object s) throws Exception {
        Object tab = s.getClass().getField("tab").get(s);
        return fld(c("de.audi.tghu.hmi.view.combi.ddp2.AbstractCombiLabel"), "signID").getInt(tab);
    }

    /* The stock HMI connects a screen again (the cockpit switching tabs):
     * every label works its text out again, past the routing tables. */
    static void reconnect(Object s) throws Exception {
        s.getClass().getMethod("reconnect").invoke(s);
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
        // change, with its time. The start is trimmed (the cockpit cuts the
        // rest with "..."); it stops when 4 characters are left.
        String wantOnce = "abcdefghij@0 bcdefghij@2000 cdefghij@2350 defghij@2700 efghij@3050 fghij@3400 ghij@3750 abcdefghij@5750 ";
        String wantLoop = "abcdefghij@0 bcdefghij@2000 cdefghij@2350 defghij@2700 efghij@3050 fghij@3400 ghij@3750 abcdefghij@5750 bcdefghij@7750 cdefghij@8100 ";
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
        check("a new text starts at its beginning", win.invoke(once, "0123456789", 4, 1, 9000L).equals("0123456789") && ((Boolean) busy.invoke(once)).booleanValue(), "not at the start");
        // A word at a time: "aa bb cc dd ee" in 5 stops at "dd ee".
        Method winW = sc.getDeclaredMethod("window", String.class, int.class, int.class, boolean.class, long.class);
        winW.setAccessible(true);
        Object wd = k.newInstance();
        StringBuffer gw = new StringBuffer();
        String pw = null;
        for (long now = 0; now <= 5000; now += 50) {
            String w = (String) winW.invoke(wd, "aa bb cc dd ee", 5, 1, true, now);
            if (!w.equals(pw)) gw.append(w).append('@').append(now).append('|');
            pw = w;
        }
        String wantW = "aa bb cc dd ee@0|bb cc dd ee@2000|cc dd ee@2350|dd ee@2700|aa bb cc dd ee@4700|";
        check("scroll by word: next word each step, stops when the rest fits", gw.toString().equals(wantW), gw + "\n      expected: " + wantW);
        // A changed setting starts the same text again.
        Object rs = k.newInstance();
        for (long now = 0; now <= 6000; now += 50) win.invoke(rs, abc, 4, 1, now);
        boolean rested = !((Boolean) busy.invoke(rs)).booleanValue();
        win.invoke(rs, abc, 5, 1, 6050L);
        check("a changed width starts the text again", rested && ((Boolean) busy.invoke(rs)).booleanValue(), "rested " + rested);

        // Title case, on its own.
        Method fix = c("local.clustermap.TitleCase").getDeclaredMethod("fix", String.class);
        fix.setAccessible(true);
        String[][] cases = {
            {"SHADOW OF INTENT", "Shadow of Intent"}, {"METALLICA", "Metallica"}, {"SUM 41", "Sum 41"},
            {"SIOUXSIE AND THE BANSHEES", "Siouxsie and the Banshees"}, {"THE WAR ON DRUGS", "The War on Drugs"},
            {"ROCK FM", "Rock FM"}, {"BBC RADIO 2", "BBC Radio 2"}, {"AC/DC", "AC/DC"}, {"R.E.M.", "R.E.M."},
            {"TLC", "TLC"}, {"DJ SHADOW", "DJ Shadow"}, {"PAUL MCCARTNEY", "Paul McCartney"},
            {"SINEAD O'CONNOR", "Sinead O'Connor"}, {"DON'T STOP ME NOW", "Don't Stop Me Now"},
            {"I'M A BELIEVER", "I'm a Believer"}, {"BLINK-182", "Blink-182"}, {"JAY-Z", "Jay-Z"},
            {"ROCKY II", "Rocky II"}, {"MR. BIG", "Mr. Big"}, {"WHAT ARE YOU WAITING FOR", "What Are You Waiting For"},
            {"STAIRWAY TO HEAVEN (LIVE)", "Stairway to Heaven (Live)"}, {"IN THE END", "In the End"},
            {"SIMON & GARFUNKEL", "Simon & Garfunkel"}, {"Doin' It Right", "Doin' It Right"}, {"41", "41"}};
        for (String[] tc : cases) {
            String got = (String) fix.invoke(null, tc[0]);
            check("title case " + tc[0] + " -> " + tc[1], tc[1].equals(got), got);
        }
        check("title case null", fix.invoke(null, (Object) null) == null, "not null");

        // The tab's format. Model 1140 holds "Next One".
        newScreen();
        String t = "Track: Next One", ar = "Artist: STS, RJD2", al = "Album: STS x RJD2";
        write("CLUSTERMAP_MEDIA_TEXT_FORMAT=artist_title\n");
        Thread.sleep(2600);
        expect("format artist_title, tab off: stock", "[Media] {Apple CarPlay} " + t + " | " + ar + " | " + al);
        write("CLUSTERMAP_MEDIA_TEXT_TAB=1\n");
        Thread.sleep(2600);
        expect("tab, no format line: the title alone (default)", "[Next One] {Apple CarPlay} " + t + " | " + ar + " | " + al);
        check("format title: the tab stays in its stock slot", tabSlots(screen()) == 1, tabSlots(screen()) + " slot(s)");
        check("format title: no icon set", sign(screen()) == 0, "sign " + sign(screen()));
        write("CLUSTERMAP_MEDIA_TEXT_TAB=1\nCLUSTERMAP_MEDIA_TEXT_FORMAT=title\n");
        Thread.sleep(2600);
        expect("format title: the title alone", "[Next One] {Apple CarPlay} " + t + " | " + ar + " | " + al);

        // "Artist - Title" in the media tab.
        write("CLUSTERMAP_MEDIA_TEXT_TAB=1\nCLUSTERMAP_MEDIA_TEXT_FORMAT=artist_title\n");
        Thread.sleep(2600);
        expect("full: artist - title in the tab", "[STS, RJD2 - Next One] {Apple CarPlay} " + t + " | " + ar + " | " + al);
        expectCockpit("full: sent to the cockpit", "STS, RJD2 - Next One");
        check("full: the tab out of the stock title slot", tabSlots(screen()) == 0, tabSlots(screen()) + " slot(s)");
        check("full: the media icon (118) on the tab", sign(screen()) == 118, "sign " + sign(screen()));
        title("Next One");   // stock writes the same title again
        Thread.sleep(300);
        expectCockpit("full: a stock write of the title keeps ours", "STS, RJD2 - Next One");
        title("Next Two");
        Thread.sleep(1200);
        expectCockpit("full: a new title", "STS, RJD2 - Next Two");
        // Connected again as the cockpit switches tabs: the stock updateText
        // keeps ours (third car test: without the hold the stock title showed
        // with our icon for up to a round, the artist gone).
        reconnect(screen());
        expectCockpit("full: the screen connected again keeps ours", "STS, RJD2 - Next Two");

        write("CLUSTERMAP_MEDIA_TEXT_TAB=1\nCLUSTERMAP_MEDIA_TEXT_FORMAT=artist_title\nCLUSTERMAP_MEDIA_TEXT_ICON=91\n");
        Thread.sleep(2600);
        check("icon setting 91 on the tab", sign(screen()) == 91, "sign " + sign(screen()));
        expectCockpit("icon change sent again", "STS, RJD2 - Next Two");

        // Longer than the tab, no scroll line: never scrolled (the default),
        // the whole text sent and the cockpit cuts it.
        write("CLUSTERMAP_MEDIA_TEXT_TAB=1\nCLUSTERMAP_MEDIA_TEXT_FORMAT=artist_title\nCLUSTERMAP_MEDIA_TEXT_WIDTH=8\n");
        Thread.sleep(2600);
        String moved = null;
        long still = System.currentTimeMillis() + 3500;   // past the hold and a few steps
        while (System.currentTimeMillis() < still) {
            String w = cockpit();
            if (!"STS, RJD2 - Next Two".equals(w)) moved = w;
            Thread.sleep(50);
        }
        check("no scroll line: not scrolled (default 0), the whole text", moved == null, "\"" + moved + "\"");

        // Scrolled with 8 characters, once: the start trimmed step by step
        // until 8 are left, then back to the whole text.
        write("CLUSTERMAP_MEDIA_TEXT_TAB=1\nCLUSTERMAP_MEDIA_TEXT_FORMAT=artist_title\nCLUSTERMAP_MEDIA_TEXT_WIDTH=8\nCLUSTERMAP_MEDIA_TEXT_SCROLL=once\nCLUSTERMAP_MEDIA_TEXT_ICON=0\n");
        Thread.sleep(2600);
        check("icon 0: none", sign(screen()) == 0, "sign " + sign(screen()));
        title("Next Six");
        String full = "STS, RJD2 - Next Six";
        long until = System.currentTimeMillis() + 13000;
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<String>();
        String bad = null, last = null;
        while (System.currentTimeMillis() < until) {
            String w = cockpit();
            if (w != null && w.indexOf("Six") > 0) {
                if (w.length() < 8 || !full.endsWith(w)) bad = w;
                seen.add(w);
                last = w;
            }
            Thread.sleep(50);
        }
        check("scrolled: the text's end only, never under 8 characters", bad == null, "\"" + bad + "\"");
        check("scrolled: from the whole text to the last 8", seen.contains(full) && seen.contains("TS, RJD2 - Next Six") && seen.contains("Next Six") && !seen.contains("ext Six") && seen.size() >= 10, seen.toString());
        check("scrolled once: rests at the whole text", full.equals(last), "\"" + last + "\"");

        write("CLUSTERMAP_MEDIA_TEXT_TAB=0\n");
        Thread.sleep(2600);
        expect("tab off: stock again", "[Media] {Apple CarPlay} " + t.replace("One", "Six") + " | " + ar + " | " + al);
        expectCockpit("tab off: stock text sent", "Media");
        check("tab off: the tab back in its stock slot", tabSlots(screen()) == 1, tabSlots(screen()) + " slot(s)");
        check("tab off: the stock icon (none) back", sign(screen()) == 0, "sign " + sign(screen()));
        reconnect(screen());
        expectCockpit("tab off: connected again, the stock text", "Media");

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
        // The same screen object shown again after another (second car
        // test: the stock HMI keeps it): its tab went back to stock when it
        // left, and is ours again.
        Object fm = radio();
        Object[] other = (Object[]) Array.newInstance(c("de.audi.atip.hmi.view.Screen"), 4);
        other[1] = c("de.audi.tghu.hmi.view.combi.ddp2.CombiScreen").getMethod("mediaPlay").invoke(null);
        c("de.audi.tghu.fwhmi.FwHMI").getField("shown").set(null, other);
        Thread.sleep(1200);
        check("FM screen left: its tab back in its slot", tabSlots(fm) == 1, tabSlots(fm) + " slot(s)");
        Object[] again = (Object[]) Array.newInstance(c("de.audi.atip.hmi.view.Screen"), 4);
        again[2] = fm;
        c("de.audi.tghu.fwhmi.FwHMI").getField("shown").set(null, again);
        Thread.sleep(1200);
        expectRadio("FM screen shown again: ours again", "Radio X: Artist A - Song B");
        check("FM: no icon change on the radio tab", sign(radio()) == 0, "sign " + sign(radio()));
        label(10023, "Radio X");   // stock writes the station name again
        Thread.sleep(300);
        expectRadio("FM: a stock write of the station name keeps ours", "Radio X: Artist A - Song B");
        reconnect(radio());
        expectRadio("FM: the screen connected again keeps ours", "Radio X: Artist A - Song B");
        label(10101, "Radio X");
        label(10102, "Song C");
        Thread.sleep(1200);
        expectRadio("FM: no RT+ artist (the station name again)", "Radio X: Song C");
        label(10102, "");
        Thread.sleep(1200);
        expectRadio("FM: RT+ gone: the stock station name back", "Radio X");
        check("FM: the tab back in its slot", tabSlots(radio()) == 1, tabSlots(radio()) + " slot(s)");
        reconnect(radio());
        expectRadio("FM: connected again, the stock station name", "Radio X");
        label(10023, "Radio Y");
        Thread.sleep(300);
        expectRadio("FM: stock updates the tab again", "Radio Y");
        // Capitals from the station in title case; as sent with CASE=0.
        label(10023, "ROCK FM");
        label(10101, "SHADOW OF INTENT");
        label(10102, "THE MIGHTY DECEIVER");
        Thread.sleep(1200);
        expectRadio("FM, capitals: title case", "Rock FM: Shadow of Intent - The Mighty Deceiver");
        write("CLUSTERMAP_MEDIA_TEXT_RADIO=1\nCLUSTERMAP_MEDIA_TEXT_WIDTH=80\nCLUSTERMAP_MEDIA_TEXT_CASE=0\n");
        Thread.sleep(2600);
        expectRadio("FM, capitals, CASE=0: as sent", "ROCK FM: SHADOW OF INTENT - THE MIGHTY DECEIVER");
        write("CLUSTERMAP_MEDIA_TEXT_RADIO=1\nCLUSTERMAP_MEDIA_TEXT_WIDTH=80\n");
        label(10023, "Radio Y");
        label(10101, "");
        label(10102, "");
        Thread.sleep(2600);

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
        check("scrolling logs the whole text, not each step", lg.indexOf("tab \"TS, RJD2") < 0 && lg.indexOf("tab \"STS, RJD2 - Next Six\"") >= 0, "steps in the log");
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

        // Two parts, each in its own run side by side (a[3]): "settings"
        // (the lines through the settings, ending switched off with the
        // title "Next One") and "own" (the own tab texts, started from that
        // state); with no part, both one after the other.
        String part = a.length > 3 ? a[3] : "all";
        if (part.equals("own")) {
            title("Next One");
            write("CLUSTERMAP_MEDIA_TEXT=0\n");
            c("local.clustermap.MediaText").getMethod("start").invoke(null);
            Thread.sleep(1500);
        } else {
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
        }

        if (!part.equals("settings")) ownTexts(a);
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
# The two parts side by side, each in its own folder (settings, log, output).
mkdir -p "$T/settings" "$T/own"
java -cp "$T" Run "$JAR" "$T/fakes" "$T/settings" settings > "$T/settings/out" 2>&1 & p1=$!
java -cp "$T" Run "$JAR" "$T/fakes" "$T/own" own > "$T/own/out" 2>&1 & p2=$!
rc=0
wait $p1 || rc=1
wait $p2 || rc=1
for part in settings own; do
    echo "--- $part"; cat "$T/$part/out"
    echo "--- $part log"; sed 's/^[0-9]* //' "$T/$part/mediatext.log" 2>/dev/null || true
done
if [ "$rc" = 0 ]; then
    echo MEDIATEXT_LOGIC_OK
else
    echo MEDIATEXT_LOGIC_FAILED; exit 1
fi
