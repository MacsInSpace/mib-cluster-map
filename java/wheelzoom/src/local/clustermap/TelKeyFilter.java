package local.clustermap;

import de.audi.atip.hmi.event.KeyEvent;
import de.esolutions.fw.util.commons.job.IJobFilter;
import de.esolutions.fw.util.commons.job.Job;

/**
 * mib-cluster-map: the TEL key probe's link in the HMI event queue's filter
 * chain (TelKey). The stock queue calls the first filter with every job it
 * is given; each filter hands the job to the next one (stock BaseJobFilter
 * does exactly that, and HMIEventQueue's own HKFilter reads the KeyEvent
 * from Job.getPayload(), and drops a hard key by not passing it on). This
 * one notes key presses and releases and hands the job on, except a TEL
 * press TelKey takes for the smartphone screen and that press's release.
 * Anything that goes wrong passes the job on. Roller turns and joystick
 * moves (10403, 10404) are not noted.
 */
final class TelKeyFilter implements IJobFilter {
    private static final int KEY_PRESSED = 10401, KEY_RELEASED = 10402;

    private volatile IJobFilter next;
    /* The last TEL press was held back, so its release is held back too. */
    private volatile boolean telHeld;

    public IJobFilter getNext() {
        return this.next;
    }

    public void setNext(IJobFilter n) {
        this.next = n;
    }

    public void enqueue(Job job, int prio) {
        boolean pass = true;
        if (TelKey.recording) {
            try {
                pass = note(job);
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
            out.println("ClusterMapTelKeyFilter (log only)");
        }
        IJobFilter n = this.next;
        if (n != null) {
            n.dump(out);
        }
    }

    /* Notes a key event; false when it is held back. */
    private boolean note(Job job) {
        Object p = job == null ? null : job.getPayload();
        if (!(p instanceof KeyEvent)) {
            return true;
        }
        KeyEvent e = (KeyEvent) p;
        int type = e.getID();
        if (type != KEY_PRESSED && type != KEY_RELEASED) {
            return true;
        }
        int code = e.getKeyCode();
        boolean hard = KeyEvent.isHardKey(e);
        boolean held = false;
        if (code == TelKey.KEY_TEL && hard) {
            if (type == KEY_PRESSED) {
                held = TelKey.takesTel();
                this.telHeld = held;
            } else if (this.telHeld) {
                this.telHeld = false;
                held = true;
                TelKey.wantFlip();
            }
        }
        TelKey.record(new StringBuffer(112).append("key ").append(code)
                .append(type == KEY_PRESSED ? " pressed" : " released")
                .append(hard ? " hard" : " soft")
                .append(" source ").append(e.getKeySource())
                .append(" terminal ").append(e.getTerminalID())
                .append(" class ").append(p.getClass().getName())
                .append(" at ").append(System.currentTimeMillis())
                .append(held ? " -> held back (smartphone)" : "").toString());
        return !held;
    }
}
