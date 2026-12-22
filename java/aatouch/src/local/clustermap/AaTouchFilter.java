package local.clustermap;

import de.esolutions.fw.util.commons.job.IJobFilter;
import de.esolutions.fw.util.commons.job.Job;

/**
 * mib-cluster-map: AaTouch's link in the HMI event queue's filter chain.
 * While the touchpad cursor is on and the Android Auto screen shows, it
 * keeps the touchpad's events from the HMI (AaTouch.decide says which) and
 * hands the rest on unchanged. Anything that goes wrong passes the job on.
 */
final class AaTouchFilter implements IJobFilter {
    private volatile IJobFilter next;

    public IJobFilter getNext() {
        return this.next;
    }

    public void setNext(IJobFilter n) {
        this.next = n;
    }

    public void enqueue(Job job, int prio) {
        boolean pass = true;
        if (AaTouch.on) {
            try {
                pass = AaTouch.decide(job == null ? null : job.getPayload());
            } catch (Throwable ignored) {
                pass = true; // never keep a job from the HMI by mistake
            }
        }
        IJobFilter n = this.next;
        if (pass && n != null) {
            n.enqueue(job, prio);
        }
    }

    public void dump(java.io.PrintStream out) {
        if (out != null) {
            out.println("ClusterMapAaTouchFilter");
        }
        IJobFilter n = this.next;
        if (n != null) {
            n.dump(out);
        }
    }
}
