package calllogtest;

import org.dsi.ifc.carplay.CallState;
import org.dsi.ifc.carplay.DSICarplayListener;

/* The stock DSICarplay service in the registry; it records the subscription,
 * then sends a ringing call and an empty list. Prints what was asked. */
public final class Driver {
    static volatile int attr = -1;
    static volatile DSICarplayListener listener;

    public static void main(String[] a) throws Exception {
        final org.dsi.ifc.base.DSIBase dsi = new org.dsi.ifc.base.DSIBase() {
            public void setNotification(int at, org.dsi.ifc.base.DSIListener l) {
                attr = at;
                listener = (DSICarplayListener) l;
            }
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
        System.out.println("subscribed to: " + attr);
        if (listener == null) return;
        CallState c = new CallState();
        c.callerName = "Jane Doe";
        c.phoneNumber = "+391234567890";
        c.status = 3;
        c.direction = 1;
        c.uniqueCallID = "A1";
        listener.updateCallState(new CallState[] {c}, 1);
        listener.updateCallState(new CallState[0], 1);
    }
}
