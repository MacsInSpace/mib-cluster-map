package local.clustermap;

/**
 * mib-cluster-map (the soft-key D-pad's own copy of the wheel-zoom jar's Hmi,
 * so ClusterMapSoftkeys.jar needs no other jar): runs a job on the HMI's event thread, the thread that owns
 * the models and widgets, as the stock FwHMI does for its own pop-ups: in
 * place when already on that thread, otherwise posted as a stock
 * de.audi.atip.hmi.event.RunnableEvent through
 * HMIService.getEventDispatcher().postEvent. The add-ons' own threads only
 * read settings, files and model values, and decide; every change to a stock
 * model, widget, pop-up or key light goes through here (review of #249).
 *
 * If the dispatcher can't be reached (an HMI this was not written for), the
 * job runs on the calling thread, as before this class, and that is logged
 * once by the caller's log. A job that throws is caught here: nothing of
 * ours may stop the HMI's thread.
 */
final class SoftkeyHmi implements Runnable {
    private final SoftkeyHmiJob target;
    private final int job;

    /* Whether posting failed once (then the job ran in place). */
    static volatile boolean fellBack;

    private SoftkeyHmi(SoftkeyHmiJob target, int job) {
        this.target = target;
        this.job = job;
    }

    public void run() {
        try {
            this.target.hmiRun(this.job);
        } catch (Throwable ignored) {
            // never let ours stop the HMI's thread
        }
    }

    /** The A6/A7 C7.5's interface: its navigation hands out the framework. */
    static boolean oldInterface() {
        try {
            Class.forName("de.audi.tghu.navi.app.Navigation").getMethod("getFramework", new Class[0]);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The newer Audi interface (EALManager): there the widgets keep the framework. */
    static boolean newInterface() {
        try {
            Class.forName("de.esolutions.hmi.widgets.audi.base.AbstractWidget").getField("framework");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The interface's framework, null while it is not up (as AaUnit.framework). */
    static Object framework() throws Exception {
        if (!oldInterface()) {
            return Class.forName("de.esolutions.hmi.widgets.audi.base.AbstractWidget").getField("framework")
                    .get(null);
        }
        return Class.forName("de.audi.tghu.navi.app.Navigation")
                .getMethod("getFramework", new Class[0]).invoke(null, new Object[0]);
    }

    /** Runs target.hmiRun(job) on the HMI thread. True when it was posted or
     * ran there; false when it ran on the calling thread instead. */
    static boolean post(SoftkeyHmiJob target, int job) {
        SoftkeyHmi h = new SoftkeyHmi(target, job);
        try {
            Object fw = framework();
            Object s = fw == null ? null : Class.forName("de.audi.atip.base.IFrameworkAccess")
                    .getMethod("getHMIService", new Class[0]).invoke(fw, new Object[0]);
            Object d = s == null ? null : Class.forName("de.audi.atip.hmi.HMIService")
                    .getMethod("getEventDispatcher", new Class[0]).invoke(s, new Object[0]);
            if (d != null) {
                Class dc = Class.forName("de.audi.atip.hmi.event.EventDispatcher");
                if (((Boolean) dc.getMethod("isDispatchThread", new Class[0]).invoke(d, new Object[0]))
                        .booleanValue()) {
                    h.run();
                    return true;
                }
                Class ec = Class.forName("de.audi.atip.hmi.event.RunnableEvent");
                Object e = ec.getConstructor(new Class[] {Class.forName("java.lang.Runnable")})
                        .newInstance(new Object[] {h});
                dc.getMethod("postEvent", new Class[] {Class.forName("de.audi.atip.hmi.event.ATIPEvent")})
                        .invoke(d, new Object[] {e});
                return true;
            }
        } catch (Throwable ignored) {
            // below: in place, as before
        }
        fellBack = true;
        h.run();
        return false;
    }
}
