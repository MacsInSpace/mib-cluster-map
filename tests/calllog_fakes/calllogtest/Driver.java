package calllogtest;

import org.dsi.ifc.carplay.CallState;
import org.dsi.ifc.carplay.DSICarplayListener;

/* The stock DSICarplay service in the registry; it records the subscription,
 * then sends a ringing call and an empty list. Prints what was asked. */
public final class Driver {
    static volatile int attr = -1, sets, clears;
    static volatile DSICarplayListener listener;
    static final StringBuffer buttons = new StringBuffer(), subs = new StringBuffer();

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
        final org.osgi.framework.ServiceReference ref = new org.osgi.framework.ServiceReference() { };
        final org.osgi.framework.BundleContext bc = new org.osgi.framework.BundleContext() {
            public org.osgi.framework.ServiceReference getServiceReference(String n) {
                return "org.dsi.ifc.carplay.DSICarplay".equals(n) ? ref : null;
            }
            public Object getService(org.osgi.framework.ServiceReference r) { return r == ref ? dsi : null; }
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
        listener.updateMainAudioType(3, 1);
        listener.updateMainAudioType(3, 1);
        listener.updateMode(null, null, 1);
        local.clustermap.CallLog.end(true);
        local.clustermap.CallLog.end(false);
        System.out.println("buttons: " + buttons.toString().trim());
        Thread.sleep(700); // refresh every 200 ms here
        System.out.println("again: " + (sets > 8 && clears == sets - 4 ? "yes, cleared first" : sets + "/" + clears));
    }
}
