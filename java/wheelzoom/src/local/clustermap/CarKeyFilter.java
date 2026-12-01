package local.clustermap;

import de.audi.atip.hmi.event.KeyEvent;
import de.esolutions.fw.util.commons.job.IJobFilter;
import de.esolutions.fw.util.commons.job.Job;

/**
 * mib-cluster-map: CarKey's link in the HMI event queue's filter chain. It
 * notes presses and releases of the console CAR key. In lift mode a CAR press
 * is held back until its release: a short press is then handed on (press, then
 * release), a hold that fired is not, so the screen stays as it was. Every
 * other job, and everything in log mode, off, or when anything goes wrong, is
 * handed on at once.
 */
final class CarKeyFilter implements IJobFilter {
    private static final int KEY_PRESSED = 10401, KEY_RELEASED = 10402;

    private volatile IJobFilter next;
    /* A held-back CAR press and its priority (HMI posting threads). */
    private Job heldPress;
    private int heldPrio;

    public IJobFilter getNext() {
        return this.next;
    }

    public void setNext(IJobFilter n) {
        this.next = n;
    }

    public void enqueue(Job job, int prio) {
        Job before = null;
        int beforePrio = 0;
        boolean pass = true;
        synchronized (this) {
            try {
                int what = CarKey.recording ? note(job) : 0;
                if (what == 1 && CarKey.holdingBack()) {
                    if (heldPress == null) {
                        heldPress = job;
                        heldPrio = prio;
                    }
                    pass = false; // a repeated press while one is held: dropped
                } else if (what == 2 || what == 3) {
                    before = heldPress;
                    beforePrio = heldPrio;
                    heldPress = null;
                    if (what == 3 && before != null) {
                        before = null; // the hold fired: neither reaches stock
                        pass = false;
                    }
                } else if (heldPress != null && (what == 1 || !CarKey.recording)) {
                    before = heldPress; // mode changed while held: let it go
                    beforePrio = heldPrio;
                    heldPress = null;
                }
            } catch (Throwable ignored) {
                // never keep a job from the HMI
                pass = true;
            }
        }
        IJobFilter n = this.next;
        if (n != null) {
            if (before != null) {
                n.enqueue(before, beforePrio);
            }
            if (pass) {
                n.enqueue(job, prio);
            }
        }
    }

    public void dump(java.io.PrintStream out) {
        if (out != null) {
            out.println("ClusterMapCarKeyFilter");
        }
        IJobFilter n = this.next;
        if (n != null) {
            n.dump(out);
        }
    }

    /* 0: not a CAR press or release; 1: press; 2: release; 3: release of a
     * press whose hold fired. */
    private int note(Job job) {
        Object p = job == null ? null : job.getPayload();
        if (!(p instanceof KeyEvent)) {
            return 0;
        }
        KeyEvent e = (KeyEvent) p;
        int type = e.getID();
        if (type != KEY_PRESSED && type != KEY_RELEASED) {
            return 0;
        }
        int code = e.getKeyCode();
        if ((code == CarKey.KEY_CAR || code == CarKey.KEY_CAR_TRAFFIC) && KeyEvent.isHardKey(e)) {
            boolean fired = CarKey.key(code, type == KEY_PRESSED);
            return type == KEY_PRESSED ? 1 : fired ? 3 : 2;
        }
        return 0;
    }
}
