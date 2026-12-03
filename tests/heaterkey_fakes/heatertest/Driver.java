package heatertest;

import de.audi.atip.base.IFrameworkAccess;
import de.audi.atip.hmi.HMIService;
import de.audi.atip.hmi.IHMIServiceApp;
import de.audi.atip.hmi.KbdService;
import de.audi.atip.hmi.event.EventDispatcherAdmin;
import de.audi.atip.hmi.event.KeyEvent;
import de.audi.atip.hmi.modelaccess.ButtonModelApp;
import de.audi.atip.hmi.modelaccess.ChoiceModelApp;
import de.audi.tghu.car.aircon.AuxHeaterCoolerProcessor;
import de.esolutions.fw.util.commons.job.IJobFilter;
import de.esolutions.fw.util.commons.job.Job;
import java.io.FileWriter;

/**
 * Drives HeaterKey against a fake HMI: a key queue at the end of the filter
 * chain records what reaches stock; button model 60229 has a listener (the
 * joker key processor) whose field app holds a processor array with the
 * aux heater processor at 20, which counts toggles.
 *   Driver <conf file>
 */
public final class Driver {
    static final StringBuffer stock = new StringBuffer();
    static IJobFilter chain;
    static volatile boolean reachable = true, direct = false;
    static volatile int fault = 0;
    static volatile String line1 = "stock 1", line2 = "stock 2";
    static void say(String s) { synchronized (Driver.class) { System.out.println("popup: " + s); } }

    static final class Queue implements IJobFilter {
        public IJobFilter getNext() { return null; }
        public void setNext(IJobFilter n) { }
        public void enqueue(Job j, int p) {
            Object o = j == null ? null : j.getPayload();
            synchronized (stock) { stock.append(o).append("; "); }
        }
        public void dump(java.io.PrintStream o) { }
    }

    public static final class ProcessorApp {
        public Object[] processor = new Object[40];
    }

    public static final class JokerKeyProcessor {
        public ProcessorApp app = new ProcessorApp();
    }

    public static final class Button implements ButtonModelApp {
        private Object buttonListener = new JokerKeyProcessor();

        Button() {
            ((JokerKeyProcessor) buttonListener).app.processor[20] = new AuxHeaterCoolerProcessor();
            ((JokerKeyProcessor) buttonListener).app.processor[3] = new Object();
        }
    }

    /* Button model 60050: the heater processor itself is its listener. */
    public static final class OffButton implements ButtonModelApp {
        private Object buttonListener = new AuxHeaterCoolerProcessor();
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
                say("show " + t + "/" + id + " " + line1 + " | " + line2);
            }
            public void removePartialPopup(int t, int id) {
                de.audi.atip.hmi.event.TestHmiThread.check("banner down");
                say("remove " + t + "/" + id + " labels " + line1 + " | " + line2);
            }
        };
        final IHMIServiceApp app = new IHMIServiceApp() {
            public ChoiceModelApp getChoiceModel(final int id) {
                if (id == 60047) throw new IllegalStateException("a range model");
                return new ChoiceModelApp() {
                    public int getValue() { return id == 60041 ? fault : id == 60052 ? AuxHeaterCoolerProcessor.running : id == 60048 ? 20 : 7; }
                    public int getHints() { return 0; }
                    public void setValue(int v) { throw new IllegalStateException("never written"); }
                };
            }
            public ButtonModelApp getButtonModel(int id) { if (id == 60050) return direct ? new OffButton() : null; return id == 60229 && reachable ? new Button() : null; }
        };
        de.audi.tghu.navi.app.Navigation.fw = new IFrameworkAccess() {
            public HMIService getHMIService() { return s; }
            public IHMIServiceApp getHmiServiceApp() { return app; }
            public KbdService getKbdService() { return null; }
            public de.audi.atip.sysapp.ISysApp getSysApp() {
                return new de.audi.atip.sysapp.ISysApp() {
                    public Object getSystemModel(final int id) {
                        if (id != 371 && id != 372) return null;
                        return new de.audi.atip.hmi.modelaccess.LabelModelApp() {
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
        local.clustermap.HeaterKey.start();
        Thread.sleep(1200);

        step("short", 1, 300);
        step("under", 1, 700);                       // hold time 800: not reached
        step("long", 1, 1300);
        step("long-again", 1, 2600);                 // once per press, however long
        step("other-key", 2, 1300);
        press(10401, 1); Thread.sleep(500); press(10401, 1); Thread.sleep(600); press(10402, 1);
        Thread.sleep(200);
        report("repeated-press");                    // the first press's time counts
        press(10402, 1); Thread.sleep(300);
        report("lone-release");
        chain.enqueue(new Job("not a key"), 0);
        chain.enqueue(new Job(null), 0);
        chain.enqueue(null, 0);
        System.out.println("odd jobs: " + take());
        reachable = false;
        step("unreachable", 1, 1300);
        Thread.sleep(5600);                          // no flip in 5 s: "did not switch"
        direct = true;
        reachable = false;
        step("direct", 1, 1300);                     // via the processor's own button
        Thread.sleep(600);
        direct = false;
        reachable = true;
        fault = 3;
        step("fault", 1, 1300);                      // flips, but a fault: stock message only
        fault = 0;
        AuxHeaterCoolerProcessor.flip = false;
        step("noflip", 1, 1300);
        Thread.sleep(5600);                          // "did not switch"
        AuxHeaterCoolerProcessor.flip = true;
        write(conf, "CLUSTERMAP_HEATER_KEY=toggle\nCLUSTERMAP_HEATER_KEY_HOLD_MS=800\nCLUSTERMAP_HEATER_KEY_POPUP=0\n");
        step("popup-off", 1, 1300);                  // flips, no banner
        Thread.sleep(10600);                         // no hold for over 10 s ...
        AuxHeaterCoolerProcessor.running = 1 - AuxHeaterCoolerProcessor.running; // ... the timer ends it
        Thread.sleep(800);
        System.out.println("state timer-end: running " + AuxHeaterCoolerProcessor.running);
        write(conf, "CLUSTERMAP_HEATER_KEY=log\nCLUSTERMAP_HEATER_KEY_HOLD_MS=800\n");
        step("logmode", 1, 1300);
        write(conf, "CLUSTERMAP_HEATER_KEY=0\n");
        step("off", 1, 1300);
        Thread.sleep(3200);                          // the 3 s line
        System.out.println("labels after: " + line1 + " | " + line2);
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
        Thread.sleep(500);
        report(name);
    }

    static void report(String name) {
        System.out.println(name + ": " + take());
        System.out.println("state " + name + ": toggles " + AuxHeaterCoolerProcessor.toggles);
    }

    static String take() {
        synchronized (stock) {
            String r = stock.toString().trim();
            stock.setLength(0);
            return r.length() == 0 ? "(nothing)" : r;
        }
    }
}
