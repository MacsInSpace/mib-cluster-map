package carkeytest;

import de.audi.atip.base.IFrameworkAccess;
import de.audi.atip.hmi.HMIService;
import de.audi.atip.hmi.IHMIServiceApp;
import de.audi.atip.hmi.KbdService;
import de.audi.atip.hmi.event.EventDispatcherAdmin;
import de.audi.atip.hmi.event.KeyEvent;
import de.audi.atip.hmi.modelaccess.ButtonModelApp;
import de.audi.atip.hmi.modelaccess.ChoiceModelApp;
import de.audi.atip.hmi.modelaccess.LabelModelApp;
import de.esolutions.fw.util.commons.job.IJobFilter;
import de.esolutions.fw.util.commons.job.Job;
import java.io.FileWriter;

/**
 * Drives CarKey against a fake HMI: a key queue at the end of the filter
 * chain records what reaches stock; button model 60122 behaves as the stock
 * lift button (it toggles 60121 while 60036 is 0) and counts its presses.
 * Prints per step what stock got, the presses and the state.
 *   Driver <conf file>
 */
public final class Driver {
    static final StringBuffer stock = new StringBuffer();
    static volatile int available = 0, raised = 0, presses = 0;
    static IJobFilter chain;
    /* System label models 371 / 372; popups records what was shown and
     * removed, with the labels' texts at that moment. */
    static volatile String line1 = "stock 1", line2 = "stock 2";
    static final StringBuffer popups = new StringBuffer();

    static final class Queue implements IJobFilter {
        public IJobFilter getNext() { return null; }
        public void setNext(IJobFilter n) { }
        public void enqueue(Job j, int p) {
            Object o = j == null ? null : j.getPayload();
            synchronized (stock) { stock.append(o).append("; "); }
        }
        public void dump(java.io.PrintStream o) { }
    }

    /* The car moves for MOVE_MS after a lift press (the lift animation, 60107),
     * starting MOVE_DELAY later; 0 = it never shows movement. */
    static volatile long moveFrom, moveTo;
    static volatile long MOVE_DELAY = 300, MOVE_MS = 1500;
    /* What the key panel was asked: "key:mode; ". */
    static final StringBuffer panel = new StringBuffer();
    static volatile int lit = 5;

    /* The stock keyboard handler, with its private key panel. */
    public static final class Kbd implements KbdService {
        private final org.dsi.ifc.keypanel.DSIKeyPanel dsiKeyPanel = new org.dsi.ifc.keypanel.DSIKeyPanel() {
            public void setIllumination(int kbd, int key, int mode) {
                de.audi.atip.hmi.event.TestHmiThread.check("light");
                synchronized (panel) { panel.append(kbd).append('/').append(key).append(':').append(mode).append("; "); }
            }
        };
        public int getActiveHK() { return lit; }
        public void setHKIlluminationExclusive(int t, int key, boolean on) { }
    }

    static String panel() {
        synchronized (panel) {
            String r = panel.toString().trim();
            panel.setLength(0);
            return r.length() == 0 ? "(nothing)" : r;
        }
    }

    public static final class Button implements ButtonModelApp {
        public void keyPressed(int a, int b) {
            de.audi.atip.hmi.event.TestHmiThread.check("lift press");
            presses++;
            if (available == 0) {
                raised = 1 - raised;
                long now = System.currentTimeMillis();
                moveFrom = MOVE_MS == 0 ? 0 : now + MOVE_DELAY;
                moveTo = MOVE_MS == 0 ? 0 : now + MOVE_DELAY + MOVE_MS;
            }
        }
    }

    public static void main(String[] a) throws Exception {
        String conf = a[0];
        chain = new Queue();
        final EventDispatcherAdmin admin = new EventDispatcherAdmin() {
            public void addEventFilter(IJobFilter f) {
                f.setNext(chain);
                chain = f;
            }
        };
        final HMIService s = new HMIService() {
            public EventDispatcherAdmin getEventDispatcherAdmin() { return admin; }
            public int getCurrentScreenID() { return 40149; }
            public de.audi.atip.hmi.event.EventDispatcher getEventDispatcher() {
                return de.audi.atip.hmi.event.TestHmiThread.INSTANCE;
            }
            public void showPartialPopup(int t, int id) {
                de.audi.atip.hmi.event.TestHmiThread.check("banner up");
                synchronized (popups) {
                    popups.append("show ").append(t).append('/').append(id).append(' ').append(line1).append(" | ")
                            .append(line2).append("; ");
                }
            }
            public void removePartialPopup(int t, int id) {
                de.audi.atip.hmi.event.TestHmiThread.check("banner down");
                synchronized (popups) { popups.append("remove ").append(t).append('/').append(id).append("; "); }
            }
        };
        final IHMIServiceApp app = new IHMIServiceApp() {
            public ChoiceModelApp getChoiceModel(final int id) {
                return new ChoiceModelApp() {
                    public int getValue() {
                        long now = System.currentTimeMillis();
                        if (id == 60107) return moveFrom != 0 && now >= moveFrom && now < moveTo ? 1 : 0;
                        return id == 60036 ? available : id == 60121 ? raised : -1;
                    }
                    public int getHints() { return 0; }
                    public void setValue(int v) { throw new IllegalStateException("never written"); }
                };
            }
            public ButtonModelApp getButtonModel(int id) { return id == 60122 ? new Button() : null; }
        };
        final Kbd kbd = new Kbd();
        de.audi.tghu.navi.app.Navigation.fw = new IFrameworkAccess() {
            public HMIService getHMIService() { return s; }
            public IHMIServiceApp getHmiServiceApp() { return app; }
            public KbdService getKbdService() { return kbd; }
            public de.audi.atip.sysapp.ISysApp getSysApp() {
                return new de.audi.atip.sysapp.ISysApp() {
                    public Object getSystemModel(final int id) {
                        if (id != 371 && id != 372) return null;
                        return new LabelModelApp() {
                            public void setText(String t) {
                                de.audi.atip.hmi.event.TestHmiThread.check("banner text");
                                if (id == 371) line1 = t; else line2 = t;
                            }
                            public String getText() { return id == 371 ? line1 : line2; }
                        };
                    }
                };
            }
        };
        local.clustermap.CarKey.start();
        Thread.sleep(1200);

        step("short", 7, 300);
        step("under", 7, 700);                       // hold time 800: not reached
        step("long", 7, 1300);
        Thread.sleep(3300);                          // the pop-up comes down
        report("popup-down");
        System.out.println("labels after: " + line1 + " | " + line2);
        step("long-again", 7, 2600);                 // once per press, however long
        Thread.sleep(3300);
        report("popup-down-2");
        step("other-key", 5, 1300);
        press(10401, 7); Thread.sleep(500); press(10401, 7); Thread.sleep(600); press(10402, 7);
        Thread.sleep(200);
        report("repeated-press");                    // the first press's time counts
        press(10402, 7); Thread.sleep(1100);
        report("lone-release");
        available = 1;
        step("unavailable", 7, 1300);
        available = 0;
        chain.enqueue(new Job("not a key"), 0);
        chain.enqueue(new Job(null), 0);
        chain.enqueue(null, 0);
        System.out.println("odd jobs: " + take());
        Thread.sleep(3300);
        report("popup-down-3");
        write(conf, "CLUSTERMAP_CAR_KEY=lift\nCLUSTERMAP_CAR_KEY_HOLD_MS=800\nCLUSTERMAP_CAR_KEY_POPUP=0\nCLUSTERMAP_CAR_KEY_FLASH=0\n");
        step("popup-off", 7, 1300);
        step("short-again", 7, 300);                 // lift mode: a tap still reaches stock
        write(conf, "CLUSTERMAP_CAR_KEY=log\nCLUSTERMAP_CAR_KEY_HOLD_MS=800\n");
        step("logmode", 7, 1300);
        write(conf, "CLUSTERMAP_CAR_KEY=0\n");
        step("off", 7, 1300);
        Thread.sleep(3200);                          // the 3 s line
        // A car that never shows movement, with CAR lit: flashing for 5 s,
        // then back on.
        write(conf, "CLUSTERMAP_CAR_KEY=lift\nCLUSTERMAP_CAR_KEY_HOLD_MS=800\n");
        MOVE_MS = 0;
        lit = 7;
        step("still", 7, 1300);
        Thread.sleep(5200);
        report("still-end");
        System.out.println("off HMI thread: " + de.audi.atip.hmi.event.TestHmiThread.offThread());
        System.out.println("posted: " + (de.audi.atip.hmi.event.TestHmiThread.posted() > 0));
    }

    static void write(String conf, String text) throws Exception {
        FileWriter w = new FileWriter(conf);
        w.write(text);
        w.close();
        Thread.sleep(2600);
    }

    static void press(int type, int code) {
        chain.enqueue(new Job(new KeyEvent(type, code)), 0);
    }

    static void step(String name, int code, long ms) throws Exception {
        press(10401, code);
        Thread.sleep(ms);
        press(10402, code);
        Thread.sleep(200);
        report(name);
    }

    static void report(String name) {
        System.out.println(name + ": " + take());
        synchronized (popups) {
            System.out.println("popups " + name + ": " + (popups.length() == 0 ? "(nothing)" : popups.toString().trim()));
            popups.setLength(0);
        }
        System.out.println("panel " + name + ": " + panel());
        System.out.println("state " + name + ": presses " + presses + ", raised " + raised);
    }

    static String take() {
        synchronized (stock) {
            String r = stock.toString().trim();
            stock.setLength(0);
            return r.length() == 0 ? "(nothing)" : r;
        }
    }
}
