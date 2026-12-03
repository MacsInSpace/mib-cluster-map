package local.clustermap;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import org.dsi.ifc.carplay.CallState;

/**
 * mib-cluster-map: log-only test of CarPlay's call state on the AU57x K3663.
 * Stock never subscribes to it (DSICarplaySafeProxy asks for attributes 3, 4,
 * 5, 7, 9, 10, 12, not 8), so this adds its own listener for attribute 8
 * (ATTR_CALLSTATE) on the stock DSICarplay service and writes what arrives to
 * /tmp/clustermap-calllog.log. Nothing is sent and nothing on screen changes.
 * It answers whether ringing / active / ended arrive, before the steering
 * wheel's voice and nav-info keys are made to answer calls.
 *
 * The service is the one the stock lifecycle controller uses, found in the
 * OSGi registry under org.dsi.ifc.carplay.DSICarplay through the framework's
 * own BundleContext; DSIBase.setNotification(int, DSIListener) adds us to the
 * provider's listeners for that attribute alone.
 *
 * Caller name and number are logged only as "given" plus the number's last
 * three digits: Save-logs folders end up attached to public issues.
 *
 * CLUSTERMAP_AUDIO_FIX=1 (with the call log on) also puts CarPlay music back
 * on the speakers when a call leaves it routed away (see fixRoute).
 *
 * Settings: CLUSTERMAP_CALL_LOG=1 in gal_dualscreen.conf (off without it),
 * checked every 10 s until subscribed. Log at most 64 KiB.
 */
public final class CallLog implements Runnable, org.dsi.ifc.carplay.DSICarplayListener {
    private static final String CONF = System.getProperty("clustermap.calllog.conf",
            "/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf");
    private static final String LOG = System.getProperty("clustermap.calllog.log",
            "/tmp/clustermap-calllog.log");
    private static final int ATTR_CALLSTATE = 8, LOG_MAX = 65536;
    /* Call state, and (log only) who has CarPlay's audio: playback 4, mode 9,
     * main audio type 12. For the sound lost after a call refused from the
     * wheel or the phone, not from the MMI (run 33). */
    private static final int[] ATTRS = {ATTR_CALLSTATE, 4, 9, 12};
    private static final Object LOCK = new Object();
    private static Thread worker;
    /* The DSICarplay service once subscribed, for end(). */
    private static volatile Object dsi;
    private static String lastLine;
    /* The call to show on the cockpit (MediaText, CLUSTERMAP_MEDIA_TEXT_CALL):
     * status 0 none / 1 active / 2 held / 3 ringing or dialing, its caller and
     * the time the active call began (0 until then). callStatus is written last. */
    static volatile int callStatus, callDirection;
    static volatile String callName, callNumber;
    static volatile long callSince;
    private static String sinceId;

    private CallLog() {
    }

    /** From the wheel-zoom timer's constructor; only the first call counts. */
    public static void start() {
        try {
            synchronized (LOCK) {
                if (worker != null) {
                    return;
                }
                worker = new Thread(new CallLog(), "ClusterMapCallLog");
                worker.setDaemon(true);
                worker.setPriority(Thread.MIN_PRIORITY);
                worker.start();
            }
        } catch (Throwable t) {
            log(cat("start failed: ", t));
        }
    }

    public void run() {
        try {
            Thread.sleep(Long.parseLong(System.getProperty("clustermap.calllog.delay", "20000")));
        } catch (Throwable ignored) {
        }
        int tries = 0;
        long refresh = Long.parseLong(System.getProperty("clustermap.calllog.refresh", "30000"));
        while (true) {
            try {
                // Subscribed again every 30 s: a CarPlay restart (cable <-> wireless
                // adapter, run 32) drops the subscription and sends no more calls.
                boolean ok = on("CLUSTERMAP_CALL_LOG=1") && subscribe(++tries <= 3);
                Thread.sleep(ok ? refresh : 10000L);
            } catch (Throwable t) {
                log(cat("round failed: ", t));
                try {
                    Thread.sleep(10000L);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static boolean on(String line) {
        File f = new File(CONF);
        if (!f.exists()) {
            return false;
        }
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            byte[] b = new byte[(int) Math.min(f.length(), 262144L)];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) {
                n += r;
            }
            String text = new String(b, 0, n);
            return text.startsWith(line) || text.indexOf(cat("\n", line)) >= 0;
        } catch (Throwable t) {
            return false;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /* A stock OSGi service by interface name, through the framework's own BundleContext. */
    private static Object service(String name) throws Exception {
        Object fw = Class.forName("de.audi.tghu.navi.app.Navigation")
                .getMethod("getFramework", new Class[0]).invoke(null, new Object[0]);
        Object bc = fw == null ? null : Class.forName("de.audi.atip.base.IFrameworkAccess")
                .getMethod("getBundleCxt", new Class[0]).invoke(fw, new Object[0]);
        Class bcc = Class.forName("org.osgi.framework.BundleContext");
        Object ref = bc == null ? null : bcc.getMethod("getServiceReference",
                new Class[] {Class.forName("java.lang.String")}).invoke(bc, new Object[] {name});
        return ref == null ? null : bcc.getMethod("getService",
                new Class[] {Class.forName("org.osgi.framework.ServiceReference")}).invoke(bc, new Object[] {ref});
    }

    /* Finds the stock DSICarplay service and asks it for attribute 8. */
    private boolean subscribe(boolean report) throws Exception {
        Object dsi = service("org.dsi.ifc.carplay.DSICarplay");
        if (dsi == null) {
            if (report) log("no DSICarplay service yet");
            return false;
        }
        Class base = Class.forName("org.dsi.ifc.base.DSIBase");
        Class[] sig = new Class[] {Integer.TYPE, Class.forName("org.dsi.ifc.base.DSIListener")};
        for (int i = 0; i < ATTRS.length; i++) {
            Object[] args = new Object[] {new Integer(ATTRS[i]), this};
            if (dsi == CallLog.dsi) {
                base.getMethod("clearNotification", sig).invoke(dsi, args); // no second copy of us
            }
            base.getMethod("setNotification", sig).invoke(dsi, args);
        }
        if (dsi != CallLog.dsi) {
            log(cat("call log (mib-cluster-map): subscribed to CarPlay call state on ", dsi.getClass().getName()));
        }
        CallLog.dsi = dsi;
        return true;
    }

    /** CarPlay's END_CALL key (DSICarplay.BUTTON_END_CALL 14): refuses a
     *  ringing call, which the one FLASH_CALL key can't. Stock sends it only
     *  on cars coded with both phone keys. */
    public static void end(boolean down) {
        if (button(14, down)) {
            log(down ? "end call key pressed" : "end call key released");
        }
    }

    /** CarPlay's PLAY key (BUTTON_PLAY 19, as stock CarPlayDSIManager.resume
     *  sends it), pressed and released, unless music is already playing or a
     *  call is on. For the TEL key's switch to CarPlay. */
    public static void play(String why) {
        if (callStatus != 0 || playback == 1) {
            log(cat(cat("play (", why), callStatus != 0 ? "): not sent, call on" : "): not sent, already playing"));
            return;
        }
        if (button(19, true) && button(19, false)) {
            log(cat(cat("play (", why), "): sent"));
        }
    }

    private static boolean button(int id, boolean down) {
        Object d = dsi;
        if (d == null) {
            log("CarPlay key: no DSICarplay service yet");
            return false;
        }
        try {
            Class.forName("org.dsi.ifc.carplay.DSICarplay").getMethod("postButtonEvent",
                    new Class[] {Integer.TYPE, Integer.TYPE})
                    .invoke(d, new Object[] {new Integer(id), new Integer(down ? 0 : 1)});
            return true;
        } catch (Throwable t) {
            log(cat(cat(cat("CarPlay key ", new Integer(id)), " failed: "), t));
            return false;
        }
    }

    /* ---- the one callback that matters ------------------------------------ */

    public void updateCallState(CallState[] calls, int valid) {
        // For the wheel keys: ringing / dialing first, then active or held.
        int st = 0;
        CallState pick = null;
        for (int i = 0; calls != null && i < calls.length; i++) {
            int s = calls[i] == null ? 0 : calls[i].status;
            if (s == 3 || s != 0 && st == 0) {
                st = s;
                pick = calls[i];
            }
        }
        WheelKeys.callStatus = st;
        // The timer runs from the first "active" of a call id; hold keeps it.
        String id = String.valueOf(pick == null ? null : pick.uniqueCallID);
        if (st == 0 || st == 3 || !id.equals(sinceId)) {
            callSince = 0;
            sinceId = null;
        }
        if (st == 1 && callSince == 0) {
            callSince = System.currentTimeMillis();
            sinceId = id;
        }
        callName = pick == null ? null : pick.callerName;
        callNumber = pick == null ? null : pick.phoneNumber;
        callDirection = pick == null ? 2 : pick.direction; // 0 incoming, 1 outgoing
        callStatus = st;
        StringBuffer b = new StringBuffer(96).append("call state (valid ").append(valid).append("): ");
        if (calls == null || calls.length == 0) {
            b.append("no calls");
        } else {
            for (int i = 0; i < calls.length; i++) {
                CallState c = calls[i];
                if (c == null) continue;
                b.append(i == 0 ? "" : " | ").append("status ").append(c.status)
                        .append(" direction ").append(c.direction)
                        .append(" name ").append(given(c.callerName))
                        .append(" number ").append(tail(c.phoneNumber))
                        .append(" id ").append(c.uniqueCallID);
            }
        }
        String line = b.append(st == 0 ? "" : st == 3 ? " -> wheel: voice answers, nav-info refuses" : " -> wheel: voice / nav-info hang up")
                .toString();
        if (!line.equals(lastLine)) { // each 30-s subscription repeats the state
            lastLine = line;
            log(line);
        }
    }

    private static String given(String s) {
        return s == null || s.length() == 0 ? "none" : "given";
    }

    private static String tail(String s) {
        return s == null || s.length() == 0 ? "none" : cat("...", s.substring(Math.max(0, s.length() - 3)));
    }

    public void asyncException(int code, String message, int requestType) {
        log(new StringBuffer(64).append("DSI exception ").append(code).append(' ').append(message)
                .append(" (request ").append(requestType).append(')').toString());
    }

    /* Audio ownership callbacks (log only); the rest are not subscribed to. */
    public void updateMode(org.dsi.ifc.carplay.Resource[] r, org.dsi.ifc.carplay.AppState[] a, int v) {
        audio(0, cat(cat(cat("mode: resources ", list(r)), " apps "), list(a)));
    }
    public void responseModeChange(org.dsi.ifc.carplay.Resource[] r, org.dsi.ifc.carplay.AppState[] a, int v) {
        audio(1, cat(cat(cat("mode change answer: resources ", list(r)), " apps "), list(a)));
    }
    public void requestBTDeactivation(String s, int v) { }
    public void updateDeviceInfo(org.dsi.ifc.carplay.DeviceInfo d, int v) { }
    public void updateTelephonyState(org.dsi.ifc.carplay.TelephonyState t, int v) { }
    public void updateNowPlayingData(org.dsi.ifc.carplay.TrackData t, int v) { }
    /* CarPlay playback: 0 stopped, 1 playing, 2 paused, -1 not known yet. */
    static volatile int playback = -1;
    public void updatePlaybackState(org.dsi.ifc.carplay.PlaybackInfo p, int v) {
        playback = p == null ? -1 : p.status;
        audio(2, cat("playback: ", p));
    }
    public void updatePlayposition(int p, int v) { }
    public void updateCoverArtUrl(org.dsi.ifc.global.ResourceLocator r, int v) { }
    public void updateTextInputState(int s, int v) { }
    public void duckAudio(int a, double d) {
        audio(4, cat("duck ", new Integer(a)));
    }
    public void unduckAudio(int a) {
        audio(4, cat("unduck ", new Integer(a)));
    }
    public void oemAppSelected() { }
    private static volatile int mainType = -1;
    public void updateMainAudioType(int t, int v) {
        audio(3, cat("main audio type ", new Integer(t)));
        int was = mainType;
        mainType = t;
        if (t == 2 && was != 2 && was != -1) { // media back after an alert / call / speech
            new Thread(new Runnable() {
                public void run() {
                    try {
                        long wait = Long.parseLong(System.getProperty("clustermap.calllog.audiocheck", "1000"));
                        // Twice: the ringtone's late "stopped" can land after the first look.
                        for (int i = 0; i < 2; i++) {
                            Thread.sleep(i == 0 ? wait : 3 * wait);
                            log(speakers());
                            if (on("CLUSTERMAP_AUDIO_FIX=1") && fixRoute()) {
                                return;
                            }
                        }
                    } catch (Throwable x) {
                        log(cat("audio check failed: ", x));
                    }
                }
            }, "ClusterMapAudioCheck").start();
        }
    }

    /* What the car's audio manager thinks is on the speakers (front unit, terminal 0).
     * 162 is CarPlay media (DIOAudioConnection); stock restores it with
     * HMIAudioService.requestConnection(162, 0, 0) when CarPlay gets the speakers back.
     * Log only: tells whether that call would re-route the sound after an alert. */
    static String speakers() throws Exception {
        Object a = service("de.audi.atip.audio.HMIAudioService");
        if (a == null) {
            return "audio check: no HMIAudioService";
        }
        Class c = Class.forName("de.audi.atip.audio.HMIAudioService");
        Class[] one = new Class[] {Integer.TYPE};
        Object[] zero = new Object[] {new Integer(0)}, cp = new Object[] {new Integer(162)};
        return new StringBuffer(96).append("audio check: active ")
                .append(c.getMethod("getActiveConnection", one).invoke(a, zero))
                .append(", entertainment ").append(c.getMethod("getActiveEntertainmentConnection", one).invoke(a, zero))
                .append(", CarPlay media 162 status ").append(c.getMethod("getStatus", one).invoke(a, cp))
                .append(" active ").append(c.getMethod("isActive", one).invoke(a, cp))
                .append(", speaker route ").append(input(routes(router()), 1)).toString();
    }

    /* Stock DIOAudioConnection routes CarPlay media and the ringtone to speaker
     * output 1: from input 4 (the iPhone's MPL5) while audible, from input 1
     * (MPL1) once stopped. A refused call's ringtone "stopped" can land after the
     * music's "started" and leave output 1 on input 1: silence until a source
     * switch (runs 34-37). When CarPlay media is active and output 1 is on input 1,
     * this asks the media router for the music's own route 4 -> 1, as stock does
     * when the music starts. True when it did. */
    static boolean fixRoute() throws Exception {
        Object r = router();
        Object a = service("de.audi.atip.audio.HMIAudioService");
        if (r == null || a == null || input(routes(r), 1) != 1 || !((Boolean) Class.forName(
                "de.audi.atip.audio.HMIAudioService").getMethod("isActive", new Class[] {Integer.TYPE})
                .invoke(a, new Object[] {new Integer(162)})).booleanValue()) {
            return false;
        }
        Class ri = Class.forName("de.audi.atip.interapp.audio.ATIPAudioRoute");
        Object[] set = (Object[]) java.lang.reflect.Array.newInstance(ri, 1);
        set[0] = Class.forName("de.audi.atip.interapp.def.ATIPAudioRouteImpl")
                .getConstructor(new Class[] {Integer.TYPE, Integer.TYPE, Integer.TYPE})
                .newInstance(new Object[] {new Integer(4), new Integer(1), new Integer(0)});
        Class.forName("de.audi.atip.interapp.audio.ATIPMediaRouterService")
                .getMethod("setAudioRoutes", new Class[] {set.getClass()}).invoke(r, new Object[] {set});
        log("audio fix: CarPlay music was routed away after the call, speaker route set back to input 4");
        return true;
    }

    private static Object router() throws Exception {
        return service("de.audi.atip.interapp.audio.ATIPMediaRouterService");
    }

    /* The router's live routes (ATIPMediaRouterServiceImpl keeps them in a private field). */
    private static Object[] routes(Object router) throws Exception {
        if (router == null) {
            return null;
        }
        java.lang.reflect.Field f = router.getClass().getDeclaredField("activeAtipAudioRoutes");
        f.setAccessible(true);
        return (Object[]) f.get(router);
    }

    /* The input routed to an output, -1 if none. */
    private static int input(Object[] routes, int output) throws Exception {
        Class ri = Class.forName("de.audi.atip.interapp.audio.ATIPAudioRoute");
        for (int i = 0; routes != null && i < routes.length; i++) {
            if (routes[i] != null && ((Integer) ri.getMethod("getRoutingOutput", new Class[0])
                    .invoke(routes[i], new Object[0])).intValue() == output) {
                return ((Integer) ri.getMethod("getRoutingInput", new Class[0])
                        .invoke(routes[i], new Object[0])).intValue();
            }
        }
        return -1;
    }

    /* Audio lines: logged when they differ from the last of their kind (each
     * subscription repeats them, interleaved). Kinds: 0 mode, 1 answer, 2 playback, 3 type, 4 duck. */
    private static final String[] lastAudio = new String[5];
    private static void audio(int kind, String line) {
        synchronized (lastAudio) {
            if (line.equals(lastAudio[kind])) {
                return;
            }
            lastAudio[kind] = line;
        }
        log(line);
    }

    private static String list(Object[] o) {
        StringBuffer b = new StringBuffer("[");
        for (int i = 0; o != null && i < o.length; i++) {
            b.append(i == 0 ? "" : ", ").append(o[i]);
        }
        return b.append(']').toString();
    }

    private static String cat(String a, Object b) {
        return new StringBuffer(a).append(b).toString();
    }

    static void log(String what) {
        FileOutputStream out = null;
        try {
            if (new File(LOG).length() >= LOG_MAX) {
                return;
            }
            out = new FileOutputStream(LOG, true);
            out.write(new StringBuffer(what.length() + 16).append(System.currentTimeMillis()).append(' ')
                    .append(what).append('\n').toString().getBytes());
        } catch (Throwable ignored) {
        } finally {
            try {
                if (out != null) out.close();
            } catch (Throwable ignored) {
            }
        }
    }
}
