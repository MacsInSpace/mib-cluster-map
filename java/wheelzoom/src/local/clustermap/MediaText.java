package local.clustermap;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * mib-cluster-map: the cockpit's smartphone media screen (CarPlay and Android
 * Auto) with the track title in the orange tab, on the AU57x (A6/A7 C7.5,
 * MU1425 lsd.jxe 44688282 bytes).
 *
 * The stock screen is CombiScreenFactory.kombiTerminalModePlay, screen id
 * 190222. Every text on it comes from the head unit through DDP2:
 *   tab     CombiLabel, logical widget 0 (flagMedia), text 190961 "Media",
 *           already given replacement model 1140 (the title) but its text
 *           has no "%1", so the title never shows;
 *   header  CombiChoiceLabel, logical widget 6, model 1122, texts 190978-80
 *           ("Audi smartphone interface", "Apple CarPlay", "Android Auto");
 *   rows    three CombiMultiline: 190962 "Track: %1" (1140), 190963
 *           "Artist: %1" (1137), 190964 "Album: %1" (1136).
 * The screen routes a change of model 1140 to the tab and row 1, 1137 to
 * row 2, 1136 to row 3 (ScreenWidget.replacementWidgets), and each widget
 * then reads its text id again (AbstractLabelWidget.updateText).
 *
 * So nothing new is drawn or sent: this changes only which stock text id a
 * widget uses, all of them texts the cockpit already shows elsewhere
 * (190004 "%1", used by the stock screen itself; 190002 " ", the stock
 * blank). Then it writes models 1140/1137/1136 back with the text they
 * already hold, which makes the HMI run its own update for those widgets on
 * its own thread, exactly as a track change does.
 *
 * Settings: the unit's own copy of gal_dualscreen.conf, read again when it
 * changes (checked every 2 s), switched from the green menu's
 * ClusterMapMediaText screen (scripts/menu_switch.sh). Three features, each
 * on with =1 and off with =0 or no line (the default):
 *   CLUSTERMAP_MEDIA_TEXT_TAB=1     the orange tab shows the track title
 *                                   ("Media" while there is no title);
 *   CLUSTERMAP_MEDIA_TEXT_ROWS=1    the rows lose their "Track:", "Artist:",
 *                                   "Album:" prefixes;
 *   CLUSTERMAP_MEDIA_TEXT_HEADER=1  the "Apple CarPlay" / "Android Auto"
 *                                   line is blank.
 * Two more, not part of "all" (each opt-in on its own):
 *   CLUSTERMAP_MEDIA_TEXT_FORMAT=artist_title  with TAB=1, the tab shows
 *                                   "Artist - Title"; =title (the default,
 *                                   or no line) the title alone, as above;
 *   CLUSTERMAP_MEDIA_TEXT_RADIO=1   the radio's tab (FM screen 190191, DAB
 *                                   190110 and 190190) shows "Station:
 *                                   Artist - Title" while the station sends
 *                                   RadioText+ (DAB: DL+); the station name
 *                                   as stock otherwise.
 * and whether they scroll (Scroller: the text's start trimmed step by step,
 * the cockpit cutting the rest with "..." until the end fits):
 *   CLUSTERMAP_MEDIA_TEXT_SCROLL=0  (the default, or no line) never: the
 *                                   cockpit cuts a long text with "...", as
 *                                   stock (moving text pulls the eye while
 *                                   driving); =once moves through it once per
 *                                   new text, =loop again and again;
 *   CLUSTERMAP_MEDIA_TEXT_WIDTH=n   characters the tab holds, which says when
 *                                   the end is reached (default 24; the
 *                                   cockpit's font is proportional, so this
 *                                   is tuned in the car);
 *   CLUSTERMAP_MEDIA_TEXT_STEP=word moves a word at a time (default char).
 * An all-capitals station name, artist or title ("THE WAR ON DRUGS", as many
 * stations send RT+) is shown in title case ("The War on Drugs", TitleCase);
 * CLUSTERMAP_MEDIA_TEXT_CASE=0 shows it as sent. Only in these two texts:
 * the title alone (FORMAT=title) is the stock text, as sent.
 * and the media tab's icon with FORMAT=artist_title:
 *   CLUSTERMAP_MEDIA_TEXT_ICON=n    the cockpit sign before the text
 *                                   (de.audi.atip.hmi.combi.CombiSign;
 *                                   default 118 SYMBOL_MEDIA, the radio
 *                                   screens' own is 117 SYMBOL_RADIO; 0 none).
 *                                   CombiLabel.addDirtyCombiElements puts
 *                                   CombiSignConverter.convertSign(signID), a
 *                                   character of the cockpit's font, before
 *                                   the label's text; the stock media screens
 *                                   set none, so this sets the tab's signID
 *                                   while our text shows and puts the stock
 *                                   value back after.
 * The radio's artist and title come from the stock tuner's own RT+ decoding
 * (AbstractRTPlusHandler -> SimpleNpsLabelMgr): models 10101/10102 (FM) and
 * 10098/10099 (DAB), the centre screen's "now playing" lines; 10023 is the
 * station name the cockpit's radio tab shows. Without RT+ the title model is
 * empty and the tab is left to stock.
 * These two write the tab's text itself (AbstractLabelWidget.setText, then
 * CombiLabel.setInvalid(true), the way the stock label marks a new text) and
 * ask the screen to send it (CombiScreen.triggerRepaint, as the stock screen
 * does after a model update); no stock model is changed. While our text
 * shows, the tab is out of the screen's routing table, so the stock models'
 * repeated writes do not put the stock text back; it rejoins, with its stock
 * text, when ours goes (first car test: without these two steps the head
 * unit held our text but the cockpit kept the stock one). The stock HMI also
 * works a label's text out again by itself (AbstractLabelWidget.connected
 * -> updateText, as the cockpit switches tabs), which put the stock text
 * back for up to a round (third car test: leaving the media tab, the artist
 * went and came back). So while our text shows, the tab has no text id and no
 * replacement models: AbstractCombiLabel.updateText then keeps the text it
 * holds (a label with no model and textId < 0 is left as it is). Both come
 * back, before the stock text is worked out again, when ours goes.
 * The older single setting is still read, for a feature with no line of its
 * own: CLUSTERMAP_MEDIA_TEXT=tab is the tab only, =layout all three, =0 none,
 * and =log none, with the screen's texts logged (a diagnostic, conf only).
 * The rows keep the screen's stock font.
 * touch /tmp/clustermap-mediatext-off puts the screen back to stock until the
 * next boot. Log: /tmp/clustermap-mediatext.log.
 *
 * Threads: each round (finding the screen, reading and changing its widgets,
 * writing the models back) runs on the HMI's thread (Hmi.post), which owns
 * the screens and models; this class's own thread only reads the settings
 * and asks for a round every 0.5 s, one at a time. While every feature is off
 * and nothing of ours is on a screen, it asks for none and looks again every
 * 2 s (the settings' own pace).
 *
 * How the live screen is found: FwHMI.getCurrentlyActiveCombiScreens(), the
 * screens the cockpit terminal (1) shows now, the same list the stock
 * AbstractWindow hands model updates to. The screen may be built new when
 * it is shown again, so this looks every 0.5 s and sets a new one up; the
 * stock "Media" may show for up to that long. Stock classes are reached by
 * reflection only, as in WheelKeys. Java 1.2 class library and language.
 */
public final class MediaText implements Runnable, HmiJob {
    /* The stock screen and its texts (lang_data.zip, combi module 19). */
    static final int SCREEN = 190222;
    static final int TXT_MEDIA = 190961;   // "Media"
    static final int TXT_PLAIN = 190004;   // "%1"
    static final int TXT_BLANK = 190002;   // " "
    static final int TXT_TRACK = 190962, TXT_ARTIST = 190963, TXT_ALBUM = 190964;
    static final int[] HEADER_STOCK = {190978, 190979, 190980};
    static final int[] HEADER_BLANK = {TXT_BLANK, TXT_BLANK, TXT_BLANK};
    static final int M_TITLE = 1140, M_ARTIST = 1137, M_ALBUM = 1136, M_SOURCE = 1122;

    /* The radio's cockpit screens (CombiScreenFactory.kombiTunSelectFM,
     * kombiTunSelectDAB, kombiTunSelectDABD4) and the tuner's models. */
    static final int SCREEN_FM = 190191, SCREEN_DAB = 190110, SCREEN_DAB_D4 = 190190;
    static final int M_STATION = 10023;                       // COMBI_STATION_NAME_LABEL
    static final int M_FM_ARTIST = 10101, M_FM_TITLE = 10102;   // NOW_PLAYING_FM_LINE2/3
    static final int M_DAB_ARTIST = 10098, M_DAB_TITLE = 10099; // NOW_PLAYING_DAB_LINE2/3
    static final String SEPARATOR = " - ";
    static final int WIDTH_DEFAULT = 24, WIDTH_MIN = 8, WIDTH_MAX = 80;
    /* CombiSign: SYMBOL_MEDIA, the media tab's default icon; the last sign. */
    static final int SIGN_MEDIA = 118, SIGN_LAST = 161;

    /* The features, as bits. */
    static final int F_TAB = 1, F_ROWS = 2, F_HEADER = 4, F_ALL = 7;
    /* Not part of F_ALL (the old "layout" line): a call is shown on the rows. */
    static final int F_CALL = 8;
    /* Not part of F_ALL: "Artist - Title" in the media tab (with F_TAB), and
     * the radio's tab. */
    static final int F_FULL = 16, F_RADIO = 32;

    private static final String LABEL = "de.audi.tghu.hmi.view.combi.ddp2.CombiLabel";
    private static final String ROW = "de.audi.tghu.hmi.view.combi.ddp2.CombiMultiline";
    private static final String CHOICE = "de.audi.tghu.hmi.view.combi.ddp2.CombiChoiceLabel";
    private static final String WIDGET = "de.audi.tghu.hmi.view.AbstractWidget";
    private static final Class[] NONE = new Class[0];
    private static final Object[] NO_ARGS = new Object[0];

    /* The properties are for tests/mediatext_logic_test.sh only. */
    private static final String CONF = System.getProperty("clustermap.mediatext.conf",
            "/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf");
    private static final String OFF = System.getProperty("clustermap.mediatext.off",
            "/tmp/clustermap-mediatext-off");
    private static final String LOG = System.getProperty("clustermap.mediatext.log",
            "/tmp/clustermap-mediatext.log");
    private static final int LOG_MAX = 65536;
    private static final long ROUND = 500L, IDLE = 2000L, RELOAD = 2000L;
    private static final int JOB_ROUND = 1;

    private static final Object LOCK = new Object();
    private static Thread worker;

    private static int features = 0;
    private static boolean logOnly;
    private static long confStamp = -1;
    private static int width = WIDTH_DEFAULT;
    private static int scrollMode = Scroller.OFF;
    private static boolean words;
    /* All-capitals texts in title case (TitleCase). */
    private static boolean titleCase = true;
    /* The media tab's icon (CombiSign), -1: the default (SIGN_MEDIA). */
    private static int icon = -1;

    private Object hmi;
    private Method activeScreens;
    private Object screenSource;
    private boolean noScreensNoted;
    private String lastScreens = "";
    private String lastTexts = "";
    /* The media screen last seen, and what was set on it. */
    private Object screen;
    private volatile Widgets widgets;
    /* A round is posted and has not run yet: no second one. */
    private volatile boolean roundPending;
    private long pendingSince;
    private boolean fallbackNoted;
    private boolean badLayoutNoted;
    /* The title, artist and album the models held before our call text. */
    private String[] saved;
    /* What we last wrote: a model holding anything else was changed by stock. */
    private String[] wrote = new String[3];
    private int lastCall;
    /* The media tab's own text (F_FULL) and the radio tab's (F_RADIO). */
    private final Own mediaOwn = new Own("media tab");
    private final Own radioOwn = new Own("radio tab");
    /* The radio screen last seen, its tab and its id. */
    private Object radioScreen;
    private volatile Object radioTab;
    private int radioId;
    private boolean radioBadNoted;
    /* A window is moving: rounds every Scroller.STEP ms, not every ROUND. */
    private volatile boolean scrolling;

    private MediaText() {
    }

    /** From the wheel-zoom timer's constructor; only the first call counts. */
    public static void start() {
        try {
            synchronized (LOCK) {
                if (worker != null) {
                    return;
                }
                worker = new Thread(new MediaText(), "ClusterMapMediaText");
                worker.setDaemon(true);
                worker.setPriority(Thread.MIN_PRIORITY);
                worker.start();
            }
        } catch (Throwable t) {
            note("start failed: ", t);
        }
    }

    public void run() {
        try {
            Thread.sleep(Long.parseLong(System.getProperty("clustermap.mediatext.delay", "20000")));
        } catch (Throwable ignored) {
        }
        long reloadAt = 0;
        while (true) {
            try {
                long now = System.currentTimeMillis();
                if (now >= reloadAt || now < reloadAt - RELOAD) {
                    reload();
                    reloadAt = now + RELOAD;
                }
                boolean busy = effectiveFeatures() != 0 || logOnly || this.widgets != null
                        || this.radioTab != null;
                if (this.roundPending && now - this.pendingSince > 5000L) {
                    this.roundPending = false; // never run: ask again
                }
                if (busy && !this.roundPending) {
                    this.roundPending = true;
                    this.pendingSince = now;
                    if (!Hmi.post(this, JOB_ROUND) && !this.fallbackNoted) {
                        this.fallbackNoted = true;
                        log("HMI thread not reached: rounds run on this thread instead");
                    }
                }
                Thread.sleep(!busy ? IDLE : this.scrolling ? Scroller.STEP : ROUND);
            } catch (Throwable t) {
                note("round failed: ", t);
                try {
                    Thread.sleep(10000L);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /* The features on now: none while the off file is there. */
    private static int effectiveFeatures() {
        if (features == 0) {
            return 0;
        }
        return new File(OFF).exists() ? 0 : features;
    }

    /** On the HMI thread (Hmi): one round. Never throws. */
    public void hmiRun(int job) {
        try {
            round();
        } catch (Throwable t) {
            note("round failed: ", t);
        } finally {
            this.roundPending = false;
        }
    }

    /* ---- one round -------------------------------------------------------- */

    private void round() throws Exception {
        int f = effectiveFeatures();
        boolean watch = f != 0 || logOnly;
        if (!watch && this.widgets == null && this.radioTab == null) {
            this.scrolling = false;
            return; // nothing of ours on any screen: no work at all
        }
        Object[] shown = activeCombiScreens();
        Object media = null, radio = null;
        int radioScreenId = 0;
        StringBuffer ids = new StringBuffer();
        if (shown != null) {
            for (int i = 0; i < shown.length; i++) {
                if (shown[i] == null) {
                    continue;
                }
                int id = intOf(call(shown[i], "getID"));
                ids.append(id).append(' ');
                if (id == SCREEN) {
                    media = shown[i];
                } else if (id == SCREEN_FM || id == SCREEN_DAB || id == SCREEN_DAB_D4) {
                    radio = shown[i];
                    radioScreenId = id;
                }
            }
        }
        if (watch && !ids.toString().equals(this.lastScreens)) {
            this.lastScreens = ids.toString();
            log(new StringBuffer("cockpit screens: ").append(this.lastScreens.length() == 0 ? "none" : this.lastScreens).toString());
        }
        try {
            radioRound(radio, radioScreenId, f);
        } catch (Throwable t) {
            note("radio tab: ", t);
        }
        this.scrolling = this.radioOwn.shown != null && this.radioOwn.scroll.busy();
        if (media == null) {
            // Not shown. The stock HMI may show this same screen again: its
            // tab goes back to stock now (release), not just forgotten.
            this.screen = null;
            this.widgets = null;
            release(this.mediaOwn);
            return;
        }
        if (media != this.screen) {
            this.screen = media;
            release(this.mediaOwn); // the last screen's tab, if any
            this.widgets = find(media);
            if (this.widgets == null) {
                if (!this.badLayoutNoted) {
                    this.badLayoutNoted = true;
                    log("media screen 190222: not the layout this was written for, left as stock");
                }
                return;
            }
            log("media screen 190222 shown");
        }
        if (this.widgets == null) {
            return;
        }
        if (watch && CallLog.callStatus == 0 && this.saved == null) { // no caller names in the log
            logTexts(this.widgets);
        }
        apply(this.widgets, f);
        this.scrolling = this.scrolling || this.mediaOwn.shown != null && this.mediaOwn.scroll.busy();
    }

    /* ---- the screen's widgets -------------------------------------------- */

    static final class Widgets {
        Object tab, header, row1, row2, row3;
        Object[] titleSlot;      // the stock widgets model 1140 updates
        int titleIndex;          // its index in the screen's replacementWidgets
        Object[][] slots;        // the screen's replacementWidgets
        boolean headerRouted;
        boolean headerFailed;    // the header part threw once on this screen
    }

    /* The widgets of a kombiTerminalModePlay screen, through the stock
     * screen's own routing tables. Null when it is not the expected layout. */
    private Widgets find(Object screen) {
        try {
            int[] rIds = (int[]) get(screen, "replacementIDs");
            Object[][] rW = (Object[][]) get(screen, "replacementWidgets");
            int[] vIds = (int[]) get(screen, "viewModelIDs");
            Object[][] views = (Object[][]) get(screen, "views");
            if (rIds == null || rW == null || vIds == null || views == null) {
                return null;
            }
            Widgets w = new Widgets();
            w.slots = rW;
            int t = indexOf(rIds, M_TITLE), a = indexOf(rIds, M_ARTIST), b = indexOf(rIds, M_ALBUM);
            int s = indexOf(vIds, M_SOURCE);
            if (t < 0 || a < 0 || b < 0 || s < 0 || t >= rW.length || a >= rW.length || b >= rW.length
                    || s >= views.length || rW[t] == null || rW[a] == null || rW[b] == null || views[s] == null) {
                return null;
            }
            w.titleIndex = t;
            w.titleSlot = rW[t];
            for (int i = 0; i < rW[t].length; i++) {
                Object o = rW[t][i];
                if (is(o, LABEL)) w.tab = o;
                else if (is(o, ROW)) w.row1 = o;
            }
            w.row2 = first(rW[a], ROW);
            w.row3 = first(rW[b], ROW);
            w.header = first(views[s], CHOICE);
            if (w.tab == null || w.row1 == null || w.row2 == null || w.row3 == null || w.header == null) {
                return null;
            }
            // Only the stock texts, or ours from an earlier round.
            if (!oneOf(textId(w.tab), TXT_MEDIA, TXT_PLAIN) || !oneOf(textId(w.row1), TXT_TRACK, TXT_PLAIN)
                    || !oneOf(textId(w.row2), TXT_ARTIST, TXT_PLAIN) || !oneOf(textId(w.row3), TXT_ALBUM, TXT_PLAIN)) {
                return null;
            }
            int[] h = (int[]) get(w.header, "textIds");
            if (!same(h, HEADER_STOCK) && !same(h, HEADER_BLANK)) {
                return null;
            }
            return w;
        } catch (Throwable t) {
            note("media screen not read: ", t);
            return null;
        }
    }

    /* ---- what the screen should show -------------------------------------- */

    private void apply(Widgets w, int f) {
        boolean call = (f & F_CALL) != 0 && CallLog.callStatus != 0;
        if (!call) {
            endCall(); // before the title is read: the track text is back
        }
        boolean plainRows = (f & F_ROWS) != 0 || call, blankHeader = (f & F_HEADER) != 0;
        String title = modelText(M_TITLE);
        int tab = call || (f & F_TAB) != 0 && title != null && title.trim().length() > 0 ? TXT_PLAIN : TXT_MEDIA;
        int r1 = plainRows ? TXT_PLAIN : TXT_TRACK;
        int r2 = plainRows ? TXT_PLAIN : TXT_ARTIST;
        int r3 = plainRows ? TXT_PLAIN : TXT_ALBUM;
        int[] header = blankHeader ? HEADER_BLANK : HEADER_STOCK;

        // Each part on its own, and the models written back whatever failed:
        // a header that can't be changed must not keep the rows from showing.
        boolean title1 = false, artist = false, album = false, set = false;
        try {
            try {
                if (this.mediaOwn.held && this.mediaOwn.tab == w.tab) {
                    // Our text holds the tab (no text id): the stock text id
                    // it gets back when ours goes is the one to change.
                    this.mediaOwn.stockTextId = tab;
                } else if (textId(w.tab) != tab) {
                    setInt(w.tab, "setTextId", tab);
                    title1 = set = true;
                }
                if (textId(w.row1) != r1) {
                    setInt(w.row1, "setTextId", r1);
                    title1 = set = true;
                }
                if (textId(w.row2) != r2) {
                    setInt(w.row2, "setTextId", r2);
                    artist = set = true;
                }
                if (textId(w.row3) != r3) {
                    setInt(w.row3, "setTextId", r3);
                    album = set = true;
                }
            } catch (Throwable t) {
                note("tab or rows not changed: ", t);
            }
            if (!w.headerFailed) {
                try {
                    if (!same((int[]) get(w.header, "textIds"), header)) {
                        // The header is updated only by model 1122, which hardly
                        // ever changes. Routed once with model 1140 as well (the
                        // stock tab and row 1 stay in that list), so the title's
                        // update refreshes it.
                        if (!w.headerRouted) {
                            route(w);
                        }
                        call(w.header, "setContent", new Class[] {Class.forName("[I")}, new Object[] {copy(header)});
                        title1 = set = true;
                    }
                } catch (Throwable t) {
                    w.headerFailed = true;
                    note("header not changed (left as it is on this screen): ", t);
                }
            }
            if (set) {
                log(new StringBuffer("set: tab ").append(tab == TXT_PLAIN ? "title" : "Media")
                        .append(", rows ").append(plainRows ? "plain" : "stock")
                        .append(", header ").append(blankHeader ? "blank" : "stock").toString());
            }
        } finally {
            if (title1) nudge(M_TITLE);
            if (artist) nudge(M_ARTIST);
            if (album) nudge(M_ALBUM);
        }
        if (call) {
            showCall();
        }
        // "Artist - Title" in the tab: only while the tab shows the title.
        String full = null;
        if ((f & F_FULL) != 0 && !call && tab == TXT_PLAIN) {
            full = join(null, cased(modelText(M_ARTIST)), cased(title));
        }
        this.mediaOwn.screen = this.screen;
        this.mediaOwn.tab = w.tab;
        if (!this.mediaOwn.signNoted) {
            this.mediaOwn.sign = icon < 0 ? SIGN_MEDIA : icon;
        }
        showOwn(this.mediaOwn, full);
        w.titleSlot = w.slots[w.titleIndex]; // the tab may have left or rejoined it
        if (f == 0 && !logOnly && !set) {
            // Back to stock and nothing left to undo on this screen.
            this.widgets = null;
            this.screen = null;
        }
    }

    /* ---- a call on the media rows ----------------------------------------- */

    /* The caller's name (the tab and row 1 both show it), the number on row 2,
     * "Incoming call" / "Calling" or the call's time on row 3. Rewritten each
     * round: stock's track updates and our timer both change it. */
    private void showCall() {
        int st = CallLog.callStatus;
        String name = CallLog.callName, number = CallLog.callNumber;
        boolean hasName = name != null && name.trim().length() > 0;
        boolean hasNumber = number != null && number.trim().length() > 0;
        if (this.saved == null) {
            this.saved = new String[] {modelText(M_TITLE), modelText(M_ARTIST), modelText(M_ALBUM)};
        }
        if (st != this.lastCall) {
            this.lastCall = st;
            log(new StringBuffer("call text: status ").append(st).toString()); // never the caller
        }
        long since = CallLog.callSince;
        String time = "";
        if (since > 0) {
            long s = Math.max(0L, (System.currentTimeMillis() - since) / 1000L);
            time = new StringBuffer().append(s / 60).append(s % 60 < 10 ? ":0" : ":").append(s % 60).toString();
        }
        String state = st != 3 ? (st == 2 ? new StringBuffer("On hold ").append(time).toString() : time)
                : CallLog.callDirection == 1 ? "Calling" : "Incoming call";
        put(0, M_TITLE, hasName ? name : hasNumber ? number : "Unknown caller");
        put(1, M_ARTIST, hasName && hasNumber ? number : "");
        put(2, M_ALBUM, state);
    }

    /* A new stock text (a track change during the call) is the one to put back. */
    private void put(int i, int id, String text) {
        String now = modelText(id);
        if (this.wrote[i] != null && now != null && !now.equals(this.wrote[i])) {
            this.saved[i] = now;
        }
        setModelText(id, text);
        this.wrote[i] = text;
    }

    /* The call is over (or the feature was turned off): the texts from before. */
    private void endCall() {
        if (this.saved == null) {
            return;
        }
        setModelText(M_TITLE, this.saved[0]);
        setModelText(M_ARTIST, this.saved[1]);
        setModelText(M_ALBUM, this.saved[2]);
        this.saved = null;
        this.wrote = new String[3];
        this.lastCall = 0;
        log("call text: ended, track text back");
    }

    /* Written only when it differs: setText makes the HMI redraw the widgets. */
    private void setModelText(int id, String text) {
        try {
            Object model = labelModel(id);
            if (model == null) {
                return;
            }
            String now = String.valueOf(call(model, "getText"));
            String want = text == null ? "" : text;
            if (!want.equals(now)) {
                call(model, "setText", new Class[] {Class.forName("java.lang.String")}, new Object[] {want});
            }
        } catch (Throwable t) {
            note(new StringBuffer("model ").append(id).append(" text not set: ").toString(), t);
        }
    }

    /* ---- the radio's tab -------------------------------------------------- */

    /* The radio screen shown now (null: none) and its id. With F_RADIO and a
     * title from RT+, the tab shows "Station: Artist - Title"; otherwise it is
     * left to stock (and put back if we wrote it). */
    private void radioRound(Object screen, int id, int f) throws Exception {
        if (screen == null) {
            // Not shown. The stock HMI shows this same screen object again
            // later (second car test: a tab left out of its slots stayed on
            // the old text), so its tab goes back to stock now.
            this.radioScreen = null;
            this.radioTab = null;
            release(this.radioOwn);
            return;
        }
        if (screen != this.radioScreen) {
            if ((f & F_RADIO) == 0) {
                return; // a stock screen: looked at when the feature is on
            }
            Object tab = stationTab(screen);
            this.radioScreen = screen;
            this.radioId = id;
            this.radioTab = tab;
            release(this.radioOwn); // the last screen's tab, if any
            this.radioOwn.screen = screen;
            this.radioOwn.tab = tab;
            if (tab == null) {
                if (!this.radioBadNoted) {
                    this.radioBadNoted = true;
                    log(new StringBuffer("radio screen ").append(id)
                            .append(": not the layout this was written for, left as stock").toString());
                }
                return;
            }
            log(new StringBuffer("radio screen ").append(id).append(" shown").toString());
        }
        Object tab = this.radioTab;
        if (tab == null) {
            return;
        }
        String full = null;
        if ((f & F_RADIO) != 0) {
            boolean fm = this.radioId == SCREEN_FM;
            String title = modelText(fm ? M_FM_TITLE : M_DAB_TITLE);
            if (title != null && title.trim().length() > 0) {
                full = join(cased(modelText(M_STATION)), cased(modelText(fm ? M_FM_ARTIST : M_DAB_ARTIST)),
                        cased(title));
            }
        }
        showOwn(this.radioOwn, full);
        if ((f & F_RADIO) == 0 && this.radioOwn.shown == null) {
            this.radioTab = null; // back to stock: nothing left to undo
            this.radioScreen = null;
            this.radioOwn.forget();
        }
    }

    /* The orange tab of a radio screen: the stock CombiLabel with logical
     * widget 0 that model 10023 (the station name) updates. Null when the
     * screen is not the layout this was written for. */
    private Object stationTab(Object screen) {
        try {
            int[] rIds = (int[]) get(screen, "replacementIDs");
            Object[][] rW = (Object[][]) get(screen, "replacementWidgets");
            int s = rIds == null || rW == null ? -1 : indexOf(rIds, M_STATION);
            if (s < 0 || s >= rW.length || rW[s] == null) {
                return null;
            }
            for (int i = 0; i < rW[s].length; i++) {
                Object o = rW[s][i];
                if (is(o, LABEL) && intOf(get(o, "logicalID")) == 0) {
                    return o;
                }
            }
        } catch (Throwable t) {
            note("radio screen not read: ", t);
        }
        return null;
    }

    /* A part of the tab's text, in title case when it is all capitals and
     * CLUSTERMAP_MEDIA_TEXT_CASE is not 0. */
    private static String cased(String s) {
        return titleCase ? TitleCase.fix(s) : s;
    }

    /* "Station: Artist - Title", leaving out what is empty; the artist also
     * when it only repeats the station name (no RT+ artist on that line). */
    static String join(String station, String artist, String title) {
        StringBuffer b = new StringBuffer(96);
        boolean hasStation = station != null && station.trim().length() > 0;
        if (hasStation) {
            b.append(station.trim()).append(": ");
        }
        if (artist != null && artist.trim().length() > 0
                && !(hasStation && artist.trim().equals(station.trim()))) {
            b.append(artist.trim()).append(SEPARATOR);
        }
        if (title != null) {
            b.append(title.trim());
        }
        return b.toString();
    }

    /* A stock tab that shows our own text: its screen, the scroller, what
     * it shows of ours (null: stock), and the screen's routing slots the tab
     * was taken out of. */
    static final class Own {
        final String what;
        final Scroller scroll = new Scroller();
        Object screen, tab;
        String shown;
        int[] detached;
        /* The icon (CombiLabel.signID) wanted with our text, -1: the stock
         * one left as it is; the stock value while ours is set, -1: none
         * set. */
        int sign = -1, stockSign = -1;
        boolean signNoted;
        /* While ours shows (held): the tab's stock text id and replacement
         * models, put back when ours goes. */
        boolean held, holdFailed;
        int stockTextId;
        int[] stockReplacements;

        Own(String what) {
            this.what = what;
        }

        /* The screen went away (the next one is built new, as stock). */
        void forget() {
            this.screen = null;
            this.tab = null;
            this.shown = null;
            this.detached = null;
            this.stockSign = -1;
            this.held = false;
            this.stockReplacements = null;
            this.scroll.reset();
        }
    }

    /* Our own text on a stock tab, the scroller's window of full; with full
     * null, a tab we wrote gets its stock text back.
     *
     * The stock screen sends a changed label to the cockpit only after a
     * model update (CombiScreen.processModelUpdateEvent -> triggerRepaint ->
     * paint -> refreshTerminal), so after writing, this asks the screen to
     * repaint the same way. And while our text shows, the tab is taken out of
     * the screen's routing (replacementWidgets): the stock models (the
     * title, the station name) are written again and again, and each write
     * would put the stock text back on the cockpit. It rejoins them, and gets
     * its stock text, when ours goes. */
    private void showOwn(Own o, String full) {
        try {
            if (full == null || full.length() == 0) {
                if (o.shown != null) {
                    unhold(o);
                    attach(o);
                    unsign(o);
                    call(o.tab, "updateText"); // the stock text again, marked as changed
                    call(o.screen, "triggerRepaint");
                    log(new StringBuffer(o.what).append(": stock text back").toString());
                }
                o.shown = null;
                o.scroll.reset();
                return;
            }
            if (o.detached == null) {
                detach(o);
            }
            if (!o.held && !o.holdFailed) {
                try {
                    hold(o);
                } catch (Throwable t) {
                    // Only costs the hold: the stock text may show for a
                    // round on a tab switch, as before. Noted once.
                    o.holdFailed = true;
                    note(new StringBuffer(o.what).append(" text not held: ").toString(), t);
                }
            }
            boolean fresh = !full.equals(o.scroll.text());
            String win = o.scroll.window(full, width, scrollMode, words, System.currentTimeMillis());
            boolean signed = sign(o);
            if (signed || !win.equals(text(o.tab))) {
                call(o.tab, "setText", new Class[] {Class.forName("java.lang.String")}, new Object[] {win});
                call(o.tab, "setInvalid", new Class[] {Boolean.TYPE}, new Object[] {Boolean.TRUE});
                call(o.screen, "triggerRepaint");
            }
            if (fresh) {
                log(new StringBuffer(o.what).append(": own text, ").append(full.length())
                        .append(" characters").toString()); // never the text itself
            }
            o.shown = win;
        } catch (Throwable t) {
            note(new StringBuffer(o.what).append(" not written: ").toString(), t);
        }
    }

    /* A tab whose screen left the cockpit (or was replaced): back in its
     * routing slots, with its stock icon and text, then forgotten. No
     * repaint: the screen is not shown, and paints itself when it is. */
    private void release(Own o) {
        if (o.tab != null && (o.shown != null || o.detached != null || o.stockSign >= 0 || o.held)) {
            try {
                unhold(o);
                attach(o);
                unsign(o);
                call(o.tab, "updateText");
                log(new StringBuffer(o.what).append(": stock again (screen left)").toString());
            } catch (Throwable t) {
                note(new StringBuffer(o.what).append(" not put back: ").toString(), t);
            }
        }
        o.forget();
    }

    /* The tab keeps the text we write: no text id and no replacement models,
     * so the stock updateText leaves its text as it is. The stock values are
     * kept first, so unhold puts them back even if the second store fails. */
    private void hold(Own o) throws Exception {
        o.stockTextId = textId(o.tab);
        o.stockReplacements = (int[]) get(o.tab, "replacementIDs");
        o.held = true;
        setInt(o.tab, "setTextId", -1);
        call(o.tab, "setReplacementIDs", new Class[] {Class.forName("[I")}, new Object[] {null});
    }

    /* The tab's stock text id and replacement models back, if hold took
     * them: before updateText, which then works the stock text out. */
    private void unhold(Own o) throws Exception {
        if (!o.held) {
            return;
        }
        setInt(o.tab, "setTextId", o.stockTextId);
        call(o.tab, "setReplacementIDs", new Class[] {Class.forName("[I")}, new Object[] {o.stockReplacements});
        o.held = false;
        o.stockReplacements = null;
    }

    /* The icon o wants on its tab; true when it changed (the tab is then
     * sent again). A failure only costs the icon: noted once, text goes on. */
    private boolean sign(Own o) {
        if (o.sign < 0) {
            return false;
        }
        try {
            int now = intOf(get(o.tab, "signID"));
            if (o.stockSign < 0) {
                o.stockSign = now;
            }
            if (now == o.sign) {
                return false;
            }
            put(o.tab, "signID", o.sign);
            return true;
        } catch (Throwable t) {
            if (!o.signNoted) {
                o.signNoted = true;
                note(new StringBuffer(o.what).append(" icon not set: ").toString(), t);
            }
            o.sign = -1;
            return false;
        }
    }

    /* The tab's stock icon back, if ours was set. */
    private void unsign(Own o) {
        if (o.stockSign < 0) {
            return;
        }
        try {
            put(o.tab, "signID", o.stockSign);
        } catch (Throwable t) {
            note(new StringBuffer(o.what).append(" icon not put back: ").toString(), t);
        }
        o.stockSign = -1;
    }

    /* The tab out of every routing slot of its screen that has it: a new,
     * shorter array for each, put in the screen's table in one store (as
     * route does). The slots' indexes are kept for attach. */
    private void detach(Own o) throws Exception {
        Object[][] rW = (Object[][]) get(o.screen, "replacementWidgets");
        int[] found = new int[rW.length];
        int n = 0;
        for (int i = 0; i < rW.length; i++) {
            Object[] slot = rW[i];
            int at = slot == null ? -1 : indexOfRef(slot, o.tab);
            if (at < 0) {
                continue;
            }
            Object[] less = (Object[]) Array.newInstance(slot.getClass().getComponentType(), slot.length - 1);
            System.arraycopy(slot, 0, less, 0, at);
            System.arraycopy(slot, at + 1, less, at, slot.length - at - 1);
            rW[i] = less;
            found[n++] = i;
        }
        int[] kept = new int[n];
        System.arraycopy(found, 0, kept, 0, n);
        o.detached = kept;
        log(new StringBuffer(o.what).append(": out of ").append(n).append(" stock update slot(s)").toString());
    }

    /* The tab back into the slots detach took it out of. */
    private void attach(Own o) throws Exception {
        if (o.detached == null) {
            return;
        }
        Object[][] rW = (Object[][]) get(o.screen, "replacementWidgets");
        for (int k = 0; k < o.detached.length; k++) {
            int i = o.detached[k];
            Object[] slot = i < rW.length ? rW[i] : null;
            if (slot == null || indexOfRef(slot, o.tab) >= 0) {
                continue;
            }
            Object[] more = (Object[]) Array.newInstance(slot.getClass().getComponentType(), slot.length + 1);
            System.arraycopy(slot, 0, more, 0, slot.length);
            more[slot.length] = o.tab;
            rW[i] = more;
        }
        o.detached = null;
    }

    private static int indexOfRef(Object[] a, Object o) {
        for (int i = 0; i < a.length; i++) {
            if (a[i] == o) return i;
        }
        return -1;
    }

    /* The header joins the widgets model 1140 updates: a new array with the
     * stock ones and the header, put in the screen's table in one store. */
    private void route(Widgets w) throws Exception {
        Object[] old = w.titleSlot;
        Object[] grown = (Object[]) Array.newInstance(Class.forName(WIDGET), old.length + 1);
        System.arraycopy(old, 0, grown, 0, old.length);
        grown[old.length] = w.header;
        call(w.header, "setReplacementIDs", new Class[] {Class.forName("[I")}, new Object[] {new int[] {M_TITLE}});
        w.slots[w.titleIndex] = grown;
        w.titleSlot = grown;
        w.headerRouted = true;
    }

    /* The model written back with the text it holds: the HMI then updates
     * the widgets that show it, on its own thread, as for a new track. */
    private void nudge(int id) {
        try {
            Object model = labelModel(id);
            if (model == null) {
                return;
            }
            Object text = call(model, "getText");
            call(model, "setText", new Class[] {Class.forName("java.lang.String")}, new Object[] {text});
        } catch (Throwable t) {
            note(new StringBuffer("model ").append(id).append(" not refreshed: ").toString(), t);
        }
    }

    private void logTexts(Widgets w) {
        try {
            // Our own tab text whole, not the scrolled window: one line per
            // text, not one per step.
            String tab = this.mediaOwn.shown != null ? this.mediaOwn.scroll.text() : text(w.tab);
            StringBuffer b = new StringBuffer(160);
            b.append("texts: tab \"").append(tab).append("\" header \"").append(text(w.header))
                    .append("\" rows \"").append(text(w.row1)).append("\" \"").append(text(w.row2))
                    .append("\" \"").append(text(w.row3)).append("\" source ");
            Object c = choiceModel(M_SOURCE);
            b.append(c == null ? "?" : String.valueOf(intOf(call(c, "getValue"))));
            String s = b.toString();
            if (!s.equals(this.lastTexts)) {
                this.lastTexts = s;
                log(s);
            }
        } catch (Throwable t) {
            note("texts not read: ", t);
        }
    }

    /* ---- the stock HMI ------------------------------------------------------ */

    /* FwHMI.getCurrentlyActiveCombiScreens(): package access, so through
     * reflection with setAccessible, as WheelZoom calls the stock map. */
    private Object[] activeCombiScreens() throws Exception {
        if (this.activeScreens == null) {
            Object fw = framework();
            if (fw == null) {
                return null;
            }
            Object[] sources = {
                Class.forName("de.audi.atip.base.IFrameworkAccess").getMethod("getHMIService", NONE).invoke(fw, NO_ARGS),
                hmi()
            };
            for (int i = 0; i < sources.length && this.activeScreens == null; i++) {
                if (sources[i] == null) continue;
                Method m = method(sources[i].getClass(), "getCurrentlyActiveCombiScreens", NONE);
                if (m != null) {
                    this.activeScreens = m;
                    this.screenSource = sources[i];
                }
            }
            if (this.activeScreens == null) {
                if (!this.noScreensNoted) {
                    this.noScreensNoted = true;
                    log("no getCurrentlyActiveCombiScreens in the HMI service: nothing changed");
                }
                return null;
            }
        }
        Object r = this.activeScreens.invoke(this.screenSource, NO_ARGS);
        return r instanceof Object[] ? (Object[]) r : null;
    }

    private Object labelModel(int id) throws Exception {
        Object h = hmi();
        return h == null ? null : Class.forName("de.audi.atip.hmi.IHMIServiceApp")
                .getMethod("getLabelModel", new Class[] {Integer.TYPE}).invoke(h, new Object[] {new Integer(id)});
    }

    private Object choiceModel(int id) throws Exception {
        Object h = hmi();
        return h == null ? null : Class.forName("de.audi.atip.hmi.IHMIServiceApp")
                .getMethod("getChoiceModel", new Class[] {Integer.TYPE}).invoke(h, new Object[] {new Integer(id)});
    }

    private String modelText(int id) {
        try {
            Object m = labelModel(id);
            Object t = m == null ? null : call(m, "getText");
            return t instanceof String ? (String) t : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object framework() throws Exception {
        return Class.forName("de.audi.tghu.navi.app.Navigation").getMethod("getFramework", NONE).invoke(null, NO_ARGS);
    }

    private Object hmi() throws Exception {
        if (this.hmi == null) {
            Object fw = framework();
            if (fw == null) {
                return null;
            }
            this.hmi = Class.forName("de.audi.atip.base.IFrameworkAccess")
                    .getMethod("getHmiServiceApp", NONE).invoke(fw, NO_ARGS);
        }
        return this.hmi;
    }

    /* ---- reflection --------------------------------------------------------- */

    private static int textId(Object widget) throws Exception {
        return intOf(get(widget, "textId"));
    }

    private static String text(Object widget) throws Exception {
        Object t = get(widget, "text");
        return t == null ? "" : String.valueOf(t);
    }

    private static void setInt(Object target, String name, int value) throws Exception {
        call(target, name, new Class[] {Integer.TYPE}, new Object[] {new Integer(value)});
    }

    private static Object call(Object target, String name) throws Exception {
        return call(target, name, NONE, NO_ARGS);
    }

    private static Object call(Object target, String name, Class[] types, Object[] args) throws Exception {
        Method m = method(target.getClass(), name, types);
        if (m == null) {
            throw new NoSuchMethodException(name);
        }
        return m.invoke(target, args);
    }

    private static Method method(Class c, String name, Class[] types) {
        for (; c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name, types);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException e) {
                // try the superclass
            }
        }
        return null;
    }

    private static Object get(Object target, String name) throws Exception {
        for (Class c = target.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (NoSuchFieldException e) {
                // try the superclass
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static void put(Object target, String name, int value) throws Exception {
        for (Class c = target.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.setInt(target, value);
                return;
            } catch (NoSuchFieldException e) {
                // try the superclass
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static boolean is(Object o, String className) {
        return o != null && o.getClass().getName().equals(className);
    }

    private static Object first(Object[] a, String className) {
        for (int i = 0; i < a.length; i++) {
            if (is(a[i], className)) return a[i];
        }
        return null;
    }

    private static int indexOf(int[] a, int v) {
        for (int i = 0; i < a.length; i++) {
            if (a[i] == v) return i;
        }
        return -1;
    }

    private static boolean oneOf(int v, int a, int b) {
        return v == a || v == b;
    }

    private static int[] copy(int[] a) {
        int[] b = new int[a.length];
        System.arraycopy(a, 0, b, 0, a.length);
        return b;
    }

    private static boolean same(int[] a, int[] b) {
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) return false;
        }
        return true;
    }

    private static int intOf(Object r) {
        return r instanceof Integer ? ((Integer) r).intValue() : Integer.MIN_VALUE;
    }

    /* ---- settings ------------------------------------------------------- */

    private static void reload() {
        File f = new File(CONF);
        long stamp = f.exists() ? f.lastModified() ^ f.length() : 0;
        if (stamp == confStamp) {
            return;
        }
        confStamp = stamp;
        int legacy = 0;                       // features from CLUSTERMAP_MEDIA_TEXT
        boolean legacyLog = false;
        int on = 0, given = 0;                // from the three feature lines
        boolean haveLegacy = false;
        int newWidth = WIDTH_DEFAULT, newScroll = Scroller.OFF, newIcon = -1;
        boolean haveWidth = false, haveScroll = false, haveIcon = false, haveStep = false, newWords = false;
        boolean haveFormat = false, artistTitle = false;
        boolean haveCase = false, newCase = true;
        FileInputStream in = null;
        try {
            if (f.exists()) {
                in = new FileInputStream(f);
                byte[] b = new byte[(int) Math.min(f.length(), 262144L)];
                int n = 0;
                while (n < b.length) {
                    int r = in.read(b, n, b.length - n);
                    if (r <= 0) break;
                    n += r;
                }
                String text = new String(b, 0, n);
                int pos = 0;
                while (pos < text.length()) {
                    int end = pos;
                    while (end < text.length() && text.charAt(end) != '\n') end++;
                    String line = text.substring(pos, end).trim();
                    pos = end + 1;
                    // The first active line of each key counts, as for the hook.
                    if (!haveLegacy && line.startsWith("CLUSTERMAP_MEDIA_TEXT=")) {
                        haveLegacy = true;
                        String v = line.substring(22).trim();
                        legacy = v.equals("layout") ? F_ALL : v.equals("tab") ? F_TAB : 0;
                        legacyLog = v.equals("log");
                    } else if (!haveWidth && line.startsWith("CLUSTERMAP_MEDIA_TEXT_WIDTH=")) {
                        haveWidth = true;
                        try {
                            newWidth = Integer.parseInt(line.substring(28).trim());
                        } catch (NumberFormatException e) {
                            newWidth = WIDTH_DEFAULT;
                        }
                        newWidth = Math.max(WIDTH_MIN, Math.min(WIDTH_MAX, newWidth));
                    } else if (!haveIcon && line.startsWith("CLUSTERMAP_MEDIA_TEXT_ICON=")) {
                        haveIcon = true;
                        try {
                            newIcon = Integer.parseInt(line.substring(27).trim());
                        } catch (NumberFormatException e) {
                            newIcon = -1;
                        }
                        if (newIcon < 0 || newIcon > SIGN_LAST) {
                            newIcon = -1; // not a sign: the default
                        }
                    } else if (!haveCase && line.startsWith("CLUSTERMAP_MEDIA_TEXT_CASE=")) {
                        haveCase = true;
                        newCase = !line.substring(27).trim().equals("0");
                    } else if (!haveStep && line.startsWith("CLUSTERMAP_MEDIA_TEXT_STEP=")) {
                        haveStep = true;
                        newWords = line.substring(27).trim().equals("word");
                    } else if (!haveScroll && line.startsWith("CLUSTERMAP_MEDIA_TEXT_SCROLL=")) {
                        haveScroll = true;
                        String v = line.substring(29).trim();
                        newScroll = v.equals("loop") ? Scroller.LOOP : v.equals("once") ? Scroller.ONCE : Scroller.OFF;
                    } else if (!haveFormat && line.startsWith("CLUSTERMAP_MEDIA_TEXT_FORMAT=")) {
                        haveFormat = true;
                        artistTitle = line.substring(29).trim().equals("artist_title");
                    } else {
                        int bit = line.startsWith("CLUSTERMAP_MEDIA_TEXT_CALL=") ? F_CALL
                                : line.startsWith("CLUSTERMAP_MEDIA_TEXT_TAB=") ? F_TAB
                                : line.startsWith("CLUSTERMAP_MEDIA_TEXT_ROWS=") ? F_ROWS
                                : line.startsWith("CLUSTERMAP_MEDIA_TEXT_HEADER=") ? F_HEADER
                                : line.startsWith("CLUSTERMAP_MEDIA_TEXT_RADIO=") ? F_RADIO : 0;
                        if (bit != 0 && (given & bit) == 0) {
                            given |= bit;
                            String v = line.substring(line.indexOf('=') + 1).trim();
                            if (v.equals("1")) {
                                on |= bit;
                            }
                        }
                    }
                }
            }
        } catch (Throwable t) {
            note("settings unreadable, media screen as stock: ", t);
            legacy = on = 0;
            given = F_ALL;
            legacyLog = false;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
        // A feature's own line wins; the old line counts for the others; with
        // neither, off (opt-in until a second car of the train confirms it).
        int base = haveLegacy ? legacy : 0;
        int newFeatures = (on & given) | (base & ~given & F_ALL);
        if (artistTitle && (newFeatures & F_TAB) != 0) {
            newFeatures |= F_FULL; // the tab's format: the title alone unless asked
        }
        boolean changed = newFeatures != features || legacyLog != logOnly
                || newWidth != width || newScroll != scrollMode || newWords != words || newIcon != icon
                || newCase != titleCase;
        features = newFeatures;
        logOnly = legacyLog;
        width = newWidth;
        scrollMode = newScroll;
        words = newWords;
        icon = newIcon;
        titleCase = newCase;
        if (changed) {
            log(new StringBuffer(128).append("media text (mib-cluster-map): tab ")
                    .append((newFeatures & F_FULL) != 0 ? "artist - title" : (newFeatures & F_TAB) != 0 ? "on" : "off")
                    .append(", rows ").append((newFeatures & F_ROWS) != 0 ? "plain" : "stock")
                    .append(", header ").append((newFeatures & F_HEADER) != 0 ? "blank" : "stock")
                    .append(", radio ").append((newFeatures & F_RADIO) != 0 ? "on" : "off")
                    .append(", width ").append(newWidth)
                    .append(", scroll ").append(newScroll == Scroller.LOOP ? "loop" : newScroll == Scroller.OFF ? "off" : "once")
                    .append(newWords ? " by word" : " by character")
                    .append(", icon ").append(newIcon < 0 ? SIGN_MEDIA : newIcon)
                    .append(newCase ? ", capitals in title case" : ", case as sent")
                    .append(legacyLog ? ", texts logged" : "").toString());
        }
    }

    /* ---- log ------------------------------------------------------------ */

    static void log(String what) {
        FileOutputStream out = null;
        try {
            File f = new File(LOG);
            out = new FileOutputStream(LOG, f.length() < LOG_MAX);
            out.write(new StringBuffer(what.length() + 16).append(System.currentTimeMillis()).append(' ')
                    .append(what).append('\n').toString().getBytes());
        } catch (Throwable ignored) {
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    static void note(String what, Throwable t) {
        Throwable c = t;
        if (t instanceof java.lang.reflect.InvocationTargetException) {
            Throwable x = ((java.lang.reflect.InvocationTargetException) t).getTargetException();
            if (x != null) {
                c = x;
            }
        }
        log(new StringBuffer(what).append(String.valueOf(c)).toString());
    }
}
