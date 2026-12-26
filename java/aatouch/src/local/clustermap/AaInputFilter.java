package local.clustermap;

import de.esolutions.fw.util.commons.job.IJobFilter;
import de.esolutions.fw.util.commons.job.Job;

/**
 * mib-cluster-map: AaInputLog's link in the HMI event queue's filter chain.
 * Log only: every job is handed on at once and unchanged, also when noting
 * it fails.
 */
final class AaInputFilter implements IJobFilter {
    private volatile IJobFilter next;

    public IJobFilter getNext() {
        return this.next;
    }

    public void setNext(IJobFilter n) {
        this.next = n;
    }

    public void enqueue(Job job, int prio) {
        try {
            if (AaInputLog.recording) {
                AaInputLog.note(job == null ? null : job.getPayload());
            }
        } catch (Throwable ignored) {
            // never keep a job from the HMI
        }
        IJobFilter n = this.next;
        if (n != null) {
            n.enqueue(job, prio);
        }
    }

    public void dump(java.io.PrintStream out) {
        if (out != null) {
            out.println("ClusterMapAaInputFilter");
        }
        IJobFilter n = this.next;
        if (n != null) {
            n.dump(out);
        }
    }
}
