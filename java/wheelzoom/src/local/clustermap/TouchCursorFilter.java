package local.clustermap;

import de.audi.atip.hmi.event.ATIPEvent;
import de.audi.atip.hmi.event.KeyEvent;
import de.audi.atip.hmi.event.TouchEvent;
import de.audi.atip.hmi.event.TouchCursor;
import de.esolutions.fw.util.commons.job.IJobFilter;
import de.esolutions.fw.util.commons.job.Job;

/**
 * mib-cluster-map: the Android Auto touch cursor's link in the HMI event
 * queue's filter chain (TouchCursor). The stock queue calls the first filter
 * with every job it is given; each filter hands the job to the next one.
 * This one asks TouchCursor about each event: a swallowed touchpad/key event
 * is dropped by not passing it on, everything else goes on unchanged.
 * Anything that goes wrong passes the job on.
 *
 * The filter runs on the posting thread while the stock JobQueue holds its
 * monitor. TouchCursor therefore only decides and queues the work; every
 * change to the keypanel, cursor or phone touch runs on the HMI thread.
 */
public final class TouchCursorFilter implements IJobFilter {
    private volatile IJobFilter next;

    public IJobFilter getNext() {
        return this.next;
    }

    public void setNext(IJobFilter n) {
        this.next = n;
    }

    public void enqueue(Job job, int prio) {
        boolean pass = true;
        try {
            Object p = job == null ? null : job.getPayload();
            if (p instanceof ATIPEvent) {
                pass = !TouchCursor.intercept((ATIPEvent) p);
            }
        } catch (Throwable ignored) {
            pass = true; // never keep a job from the HMI by mistake
        }
        IJobFilter n = this.next;
        if (pass && n != null) {
            n.enqueue(job, prio);
        }
    }

    public void dump(java.io.PrintStream out) {
        if (out != null) {
            out.println("ClusterMapTouchCursorFilter");
        }
        IJobFilter n = this.next;
        if (n != null) {
            n.dump(out);
        }
    }
}
