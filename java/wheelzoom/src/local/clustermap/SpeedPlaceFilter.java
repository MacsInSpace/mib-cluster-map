package local.clustermap;

import de.esolutions.fw.util.commons.job.IJobFilter;
import de.esolutions.fw.util.commons.job.Job;

/**
 * mib-cluster-map: SpeedPlace's link in the HMI event queue's filter chain.
 * While the green menu places the speed badge, it keeps the MMI knob's turns
 * and the press that finishes from the HMI (SpeedPlace.decide says which)
 * and hands everything else on unchanged. Anything that goes wrong passes
 * the job on.
 */
final class SpeedPlaceFilter implements IJobFilter {
    private volatile IJobFilter next;

    public IJobFilter getNext() {
        return this.next;
    }

    public void setNext(IJobFilter n) {
        this.next = n;
    }

    public void enqueue(Job job, int prio) {
        boolean pass = true;
        if (SpeedPlace.active || SpeedPlace.holding) {
            try {
                pass = SpeedPlace.decide(job == null ? null : job.getPayload());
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
            out.println("ClusterMapSpeedPlaceFilter");
        }
        IJobFilter n = this.next;
        if (n != null) {
            n.dump(out);
        }
    }
}
