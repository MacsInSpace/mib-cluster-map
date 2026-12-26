package local.clustermap;

import de.esolutions.fw.util.commons.job.IJobFilter;
import de.esolutions.fw.util.commons.job.Job;

/**
 * mib-cluster-map: AaTouchKnob's link in the HMI event queue's filter chain.
 * While the green menu sets the cursor's speed, it keeps the MMI knob's turns
 * and the press that finishes from the HMI (AaTouchKnob.decide says which)
 * and hands everything else on unchanged. Anything that goes wrong passes
 * the job on.
 */
final class AaTouchKnobFilter implements IJobFilter {
    private volatile IJobFilter next;

    public IJobFilter getNext() {
        return this.next;
    }

    public void setNext(IJobFilter n) {
        this.next = n;
    }

    public void enqueue(Job job, int prio) {
        boolean pass = true;
        if (AaTouchKnob.active || AaTouchKnob.holding) {
            try {
                pass = AaTouchKnob.decide(job == null ? null : job.getPayload());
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
            out.println("ClusterMapAaTouchKnobFilter");
        }
        IJobFilter n = this.next;
        if (n != null) {
            n.dump(out);
        }
    }
}
