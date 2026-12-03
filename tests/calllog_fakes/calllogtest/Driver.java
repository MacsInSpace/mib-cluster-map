package calllogtest;

import org.dsi.ifc.carplay.CallState;
import org.dsi.ifc.carplay.DSICarplayListener;

/* The stock DSICarplay service in the registry; it records the subscription,
 * then sends a ringing call and an empty list. Prints what was asked. */
public final class Driver {
    static volatile int attr = -1, sets, clears;
    static volatile DSICarplayListener listener;
    static final StringBuffer buttons = new StringBuffer(), subs = new StringBuffer();

    /* The stock media router: its live routes in the field CallLog reads; a call
     * has left speaker output 1 on input 1 (MPL1). */
    static final class Router implements de.audi.atip.interapp.audio.ATIPMediaRouterService {
        private volatile de.audi.atip.interapp.audio.ATIPAudioRoute[] activeAtipAudioRoutes = {
            new de.audi.atip.interapp.def.ATIPAudioRouteImpl(11, 3, 0),
            new de.audi.atip.interapp.def.ATIPAudioRouteImpl(1, 1, 0)};
        final StringBuffer set = new StringBuffer();
        public void setAudioRoutes(de.audi.atip.interapp.audio.ATIPAudioRoute[] r) {
            for (int i = 0; i < r.length; i++) {
                set.append(r[i].getRoutingInput()).append("->").append(r[i].getRoutingOutput()).append(' ');
            }
            activeAtipAudioRoutes = r;
        }
    }

    public static void main(String[] a) throws Exception {
        final org.dsi.ifc.carplay.DSICarplay dsi = new org.dsi.ifc.carplay.DSICarplay() {
            public void postButtonEvent(int b, int st) { buttons.append(b).append('/').append(st).append(' '); }
            public void setNotification(int at, org.dsi.ifc.base.DSIListener l) {
                if (sets < 4) subs.append(at).append(' ');
                attr = at;
                sets++;
                listener = (DSICarplayListener) l;
            }
            public void clearNotification(int at, org.dsi.ifc.base.DSIListener l) { clears++; }
        };
        final org.osgi.framework.ServiceReference ref = new org.osgi.framework.ServiceReference() { },
                aref = new org.osgi.framework.ServiceReference() { },
                rref = new org.osgi.framework.ServiceReference() { };
        final Router router = new Router();
        final de.audi.atip.audio.HMIAudioService audio = new de.audi.atip.audio.HMIAudioService() {
            public int getActiveConnection(int t) { return t == 0 ? 162 : -1; }
            public int getActiveEntertainmentConnection(int t) { return t == 0 ? 162 : -1; }
            public int getStatus(int c) { return c == 162 ? 4 : -1; }
            public boolean isActive(int c) { return c == 162; }
        };
        final org.osgi.framework.BundleContext bc = new org.osgi.framework.BundleContext() {
            public org.osgi.framework.ServiceReference getServiceReference(String n) {
                return "org.dsi.ifc.carplay.DSICarplay".equals(n) ? ref
                        : "de.audi.atip.audio.HMIAudioService".equals(n) ? aref
                        : "de.audi.atip.interapp.audio.ATIPMediaRouterService".equals(n) ? rref : null;
            }
            public Object getService(org.osgi.framework.ServiceReference r) {
                return r == ref ? (Object) dsi : r == aref ? (Object) audio : r == rref ? router : null;
            }
        };
        de.audi.tghu.navi.app.Navigation.fw = new de.audi.atip.base.IFrameworkAccess() {
            public org.osgi.framework.BundleContext getBundleCxt() { return bc; }
        };
        local.clustermap.CallLog.start();
        for (int i = 0; i < 40 && listener == null; i++) Thread.sleep(100);
        System.out.println("subscribed to: " + (attr < 0 ? "-1" : subs.toString().trim()));
        if (listener == null) return;
        CallState c = new CallState();
        c.callerName = "Jane Doe";
        c.phoneNumber = "+391234567890";
        c.status = 3;
        c.direction = 1;
        c.uniqueCallID = "A1";
        listener.updateCallState(new CallState[] {c}, 1);
        listener.updateCallState(new CallState[0], 1);
        listener.updateCallState(new CallState[0], 1); // as each new subscription repeats it
        // As each new subscription repeats them, interleaved; then media back after the call.
        listener.updateMainAudioType(3, 1);
        listener.updateMode(null, null, 1);
        listener.updateMainAudioType(3, 1);
        listener.updateMode(null, null, 1);
        listener.updateMainAudioType(2, 1);
        listener.updateMainAudioType(2, 1);
        org.dsi.ifc.carplay.PlaybackInfo pb = new org.dsi.ifc.carplay.PlaybackInfo();
        pb.status = 1;
        listener.updatePlaybackState(pb, 1);
        local.clustermap.CallLog.play("test");      // playing: nothing sent
        pb = new org.dsi.ifc.carplay.PlaybackInfo();
        pb.status = 2;
        listener.updatePlaybackState(pb, 1);
        local.clustermap.CallLog.play("test");      // paused: PLAY (19) pressed, released
        local.clustermap.CallLog.end(true);
        local.clustermap.CallLog.end(false);
        System.out.println("buttons: " + buttons.toString().trim());
        Thread.sleep(700); // refresh every 200 ms here; the audio checks at 50 and 200 ms
        System.out.println("routes set: " + (router.set.length() == 0 ? "none" : router.set.toString().trim()));
        System.out.println("again: " + (sets > 8 && clears == sets - 4 ? "yes, cleared first" : sets + "/" + clears));
    }
}
