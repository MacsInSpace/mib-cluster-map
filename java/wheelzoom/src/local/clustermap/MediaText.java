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

    /* The features, as bits. */
    static final int F_TAB = 1, F_ROWS = 2, F_HEADER = 4, F_ALL = 7;
    /* Not part of F_ALL (the old "layout" line): a call is shown on the rows. */
    static final int F_CALL = 8;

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
                boolean busy = effectiveFeatures() != 0 || logOnly || this.widgets != null;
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
                Thread.sleep(busy ? ROUND : IDLE);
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
        if (!watch && this.widgets == null) {
            return; // nothing of ours on any screen: no work at all
        }
        Object[] shown = activeCombiScreens();
        Object media = null;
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
                }
            }
        }
        if (watch && !ids.toString().equals(this.lastScreens)) {
            this.lastScreens = ids.toString();
            log(new StringBuffer("cockpit screens: ").append(this.lastScreens.length() == 0 ? "none" : this.lastScreens).toString());
        }
        if (media == null) {
            // Not shown. If ours went away, the next one is a new stock one.
            this.screen = null;
            this.widgets = null;
            return;
        }
        if (media != this.screen) {
            this.screen = media;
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
                if (textId(w.tab) != tab) {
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
            StringBuffer b = new StringBuffer(160);
            b.append("texts: tab \"").append(text(w.tab)).append("\" header \"").append(text(w.header))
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
                    } else {
                        int bit = line.startsWith("CLUSTERMAP_MEDIA_TEXT_CALL=") ? F_CALL
                                : line.startsWith("CLUSTERMAP_MEDIA_TEXT_TAB=") ? F_TAB
                                : line.startsWith("CLUSTERMAP_MEDIA_TEXT_ROWS=") ? F_ROWS
                                : line.startsWith("CLUSTERMAP_MEDIA_TEXT_HEADER=") ? F_HEADER : 0;
                        if (bit != 0 && (given & bit) == 0) {
                            given |= bit;
                            if (line.substring(line.indexOf('=') + 1).trim().equals("1")) {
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
        boolean changed = newFeatures != features || legacyLog != logOnly;
        features = newFeatures;
        logOnly = legacyLog;
        if (changed) {
            log(new StringBuffer(96).append("media text (mib-cluster-map): tab ")
                    .append((newFeatures & F_TAB) != 0 ? "on" : "off")
                    .append(", rows ").append((newFeatures & F_ROWS) != 0 ? "plain" : "stock")
                    .append(", header ").append((newFeatures & F_HEADER) != 0 ? "blank" : "stock")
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
