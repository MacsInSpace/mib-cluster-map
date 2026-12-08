package telkeytest;

import de.audi.atip.base.IFrameworkAccess;
import de.audi.atip.hmi.HMIService;
import de.audi.atip.hmi.IHMIServiceApp;
import de.audi.atip.hmi.KbdService;
import de.audi.atip.hmi.event.EventDispatcherAdmin;
import de.audi.atip.hmi.event.KeyEvent;
import de.audi.atip.hmi.modelaccess.ChoiceModelApp;
import de.esolutions.fw.util.commons.job.IJobFilter;
import de.esolutions.fw.util.commons.job.Job;
import java.io.FileWriter;

/**
 * Drives TelKey against a fake HMI: a key queue at the end of the filter
 * chain records what reaches stock; model 1126 changing puts the screen on
 * 240000 (the smartphone screen), unless the phone is set not to answer.
 * The fake keyboard service records which hard key is lit.
 *   Driver <conf file> [switch]   switch: ends by setting the conf to log
 *   Driver <conf file> live       the green menu's switches on a running
 *       unit: the conf is rewritten as menu_switch.sh does (one line per key)
 * Prints what stock got per step; the script compares it.
 */
public final class Driver {
    static final StringBuffer stock = new StringBuffer();
    static volatile int screen = 40149, phone = 1, sw = 1;
    static volatile boolean answers = true;
    static volatile int lit = 2;   // MEDIA lit at start
    static final StringBuffer leds = new StringBuffer();
    static IJobFilter chain;

    static final class Queue implements IJobFilter {
        public IJobFilter getNext() { return null; }
        public void setNext(IJobFilter n) { }
        public void enqueue(Job j, int p) {
            Object o = j == null ? null : j.getPayload();
            synchronized (stock) { stock.append(o).append("; "); }
        }
        public void dump(java.io.PrintStream o) { }
    }

    static final class Model implements ChoiceModelApp {
        final int id;
        Model(int id) { this.id = id; }
        public int getValue() { return id == 1122 ? phone : id == 1126 ? sw : 0; }
        public void setValue(int v) {
            de.audi.atip.hmi.event.TestHmiThread.check("model " + id);
            if (id == 1126) {
                if (v != sw && answers) screen = 240000;
                sw = v;
            }
        }
    }

    public static void main(String[] a) throws Exception {
        final String conf = a[0];
        chain = new Queue();
        final EventDispatcherAdmin admin = new EventDispatcherAdmin() {
            public void addEventFilter(IJobFilter f) {
                if (f.getNext() != null) throw new IllegalArgumentException("already added");
                f.setNext(chain);
                chain = f;
            }
        };
        final HMIService s = new HMIService() {
            public EventDispatcherAdmin getEventDispatcherAdmin() { return admin; }
            public int getCurrentScreenID() { return screen; }
            public de.audi.atip.hmi.event.EventDispatcher getEventDispatcher() {
                return de.audi.atip.hmi.event.TestHmiThread.INSTANCE;
            }
        };
        final KbdService kbd = new KbdService() {
            public int getActiveHK() { return lit; }
            public void setHKIlluminationExclusive(int t, int key, boolean on) {
                de.audi.atip.hmi.event.TestHmiThread.check("light");
                lit = key;
                synchronized (leds) { leds.append(key).append(' '); }
            }
        };
        final IHMIServiceApp app = new IHMIServiceApp() {
            public ChoiceModelApp getChoiceModel(int id) { return new Model(id); }
        };
        de.audi.tghu.navi.app.Navigation.fw = new IFrameworkAccess() {
            public HMIService getHMIService() { return s; }
            public IHMIServiceApp getHmiServiceApp() { return app; }
            public KbdService getKbdService() { return kbd; }
        };
        local.clustermap.TelKey.start();
        Thread.sleep(1200);
        if (a.length > 1 && a[1].equals("live")) {
            live(conf);
            return;
        }

        step("tel-nav", 4);                         // CarPlay, on a nav screen: held, 1126 flipped
        System.out.println("screen after tel-nav: " + screen + ", 1126 = " + sw);
        System.out.println("led after tel-nav: " + leds());
        step("tel-smartphone", 4);                  // already on 240000: stock
        screen = 40149; phone = 0; Thread.sleep(400);
        step("tel-nophone", 4);                     // no phone: stock
        phone = 1; Thread.sleep(400);
        step("nav-key", 5);                         // another key: stock
        answers = false; Thread.sleep(100);
        step("tel-noanswer", 4);                    // held; the screen never comes
        Thread.sleep(2600);
        System.out.println("led after tel-noanswer: " + leds());
        screen = 40149; Thread.sleep(400); leds();
        screen = 240000; Thread.sleep(600);         // CarPlay up by another route
        System.out.println("led other route: " + leds());
        screen = 40149; Thread.sleep(400);
        chain.enqueue(new Job("not a key"), 0);
        chain.enqueue(new Job(null), 0);
        chain.enqueue(null, 0);
        System.out.println("odd jobs: " + take());
        if (a.length > 1) {
            FileWriter w = new FileWriter(conf);
            w.write("CLUSTERMAP_TEL_KEY=log\n");
            w.close();
            Thread.sleep(2600);
            step("tel-logmode", 4);                 // log only: stock
        }
        System.out.println("end: screen " + screen + ", 1126 = " + sw);
        System.out.println("off HMI thread: " + de.audi.atip.hmi.event.TestHmiThread.offThread());
        System.out.println("posted: " + (de.audi.atip.hmi.event.TestHmiThread.posted() > 0));
    }

    /* Starts with the line at 0 (nothing installed), then switches as the
     * menu does, with no restart: ON, light OFF, light ON (any), OFF. */
    static void live(String conf) throws Exception {
        step("live-off", 4);
        write(conf, "CLUSTERMAP_TEL_KEY=smartphone\n");
        step("live-on", 4);
        System.out.println("live-on led: " + leds());
        screen = 40149; Thread.sleep(400);
        write(conf, "CLUSTERMAP_TEL_KEY=smartphone\nCLUSTERMAP_TEL_KEY_LED=0\n");
        step("live-ledoff", 4);
        System.out.println("live-ledoff led: " + leds());
        screen = 40149; Thread.sleep(400);
        write(conf, "CLUSTERMAP_TEL_KEY=smartphone\nCLUSTERMAP_TEL_KEY_LED=any\n");
        screen = 240000; Thread.sleep(600);
        System.out.println("live-ledany led: " + leds());
        screen = 40149; Thread.sleep(400);
        write(conf, "CLUSTERMAP_TEL_KEY_LED=any\nCLUSTERMAP_TEL_KEY=0\n");
        step("live-off-again", 4);
        screen = 240000; Thread.sleep(600);
        System.out.println("live-off-again led: " + leds());
    }

    /* As menu_switch.sh: the file replaced, then 2.2 s for TelKey to read it. */
    static void write(String conf, String text) throws Exception {
        FileWriter w = new FileWriter(conf + ".new");
        w.write("# settings\n#CLUSTERMAP_TEL_KEY=0\n" + text);
        w.close();
        new java.io.File(conf + ".new").renameTo(new java.io.File(conf));
        Thread.sleep(2200);
    }

    static void step(String name, int code) throws Exception {
        chain.enqueue(new Job(new KeyEvent(10401, code)), 0);
        Thread.sleep(80);
        chain.enqueue(new Job(new KeyEvent(10402, code)), 0);
        Thread.sleep(500);
        System.out.println(name + ": " + take());
    }

    static String leds() {
        synchronized (leds) {
            String r = leds.toString().trim();
            leds.setLength(0);
            return r.length() == 0 ? "(none)" : r;
        }
    }

    static String take() {
        synchronized (stock) {
            String r = stock.toString().trim();
            stock.setLength(0);
            return r.length() == 0 ? "(nothing)" : r;
        }
    }
}
