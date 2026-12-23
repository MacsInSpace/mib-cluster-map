package local.clustermap;

/**
 * mib-cluster-map: runs a job on the HMI's event thread, the thread that owns
 * the models and widgets, as the stock FwHMI does for its own pop-ups: in
 * place when already on that thread, otherwise posted as a stock
 * de.audi.atip.hmi.event.RunnableEvent through
 * HMIService.getEventDispatcher().postEvent. The add-ons' own threads only
 * read settings, files and model values, and decide; every change to a stock
 * model, widget, pop-up or key light goes through here (review of #249).
 *
 * Both an HmiJob/int pair (the add-ons in this package) and a plain Runnable
 * (the touch cursor in de.audi.atip.hmi.event) can be posted.
 *
 * If the dispatcher can't be reached (an HMI this was not written for), the
 * job runs on the calling thread, as before this class, and that is logged
 * once by the caller's log. A job that throws is caught here: nothing of
 * ours may stop the HMI's thread.
 */
public final class Hmi implements Runnable {
    private final HmiJob target;
    private final int job;
    private final Runnable action;

    /* Whether posting failed once (then the job ran in place). */
    static volatile boolean fellBack;

    private Hmi(HmiJob target, int job) {
        this.target = target;
        this.job = job;
        this.action = null;
    }

    private Hmi(Runnable action) {
        this.target = null;
        this.job = 0;
        this.action = action;
    }

    public void run() {
        try {
            if (this.action != null) {
                this.action.run();
                return;
            }
            this.target.hmiRun(this.job);
        } catch (Throwable ignored) {
            // never let ours stop the HMI's thread
        }
    }

    /** Runs target.hmiRun(job) on the HMI thread. True when it was posted or
     * ran there; false when it ran on the calling thread instead. */
    static boolean post(HmiJob target, int job) {
        return postInternal(new Hmi(target, job));
    }

    /** Runs action on the HMI thread. True when it was posted or ran there;
     * false when it ran on the calling thread instead. */
    public static boolean post(Runnable action) {
        if (action == null) {
            return false;
        }
        return postInternal(new Hmi(action));
    }

    private static boolean postInternal(Hmi h) {
        try {
            Object fw = Class.forName("de.audi.tghu.navi.app.Navigation")
                    .getMethod("getFramework", new Class[0]).invoke(null, new Object[0]);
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
