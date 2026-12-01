package de.audi.tghu.fwhmi;

import de.audi.atip.hmi.modelaccess.ChoiceModelApp;
import de.audi.atip.hmi.modelaccess.LabelModelApp;
import de.audi.atip.hmi.view.Screen;
import de.audi.tghu.hmi.view.ScreenWidget;

/* Stand-in: the HMI service, its models, and the cockpit's shown screens.
 * A model change goes straight to the shown screens, as the stock window
 * passes it on (there on the HMI thread). */
public final class FwHMI implements de.audi.atip.hmi.HMIService, de.audi.atip.base.IFrameworkAccess {
    public static final FwHMI INSTANCE = new FwHMI();
    public static volatile Screen[] shown = new Screen[4];
    public static final java.util.Map<Integer, String> labels = new java.util.HashMap<Integer, String>();
    public static int source = 1;

    Screen[] getCurrentlyActiveCombiScreens() {
        return shown.clone();
    }

    public de.audi.atip.hmi.HMIService getHMIService() { return this; }
    public de.audi.atip.hmi.event.EventDispatcher getEventDispatcher() {
        return de.audi.atip.hmi.event.TestHmiThread.INSTANCE;
    }
    public de.audi.atip.hmi.IHMIServiceApp getHmiServiceApp() { return this; }

    public LabelModelApp getLabelModel(final int id) {
        return new LabelModelApp() {
            public void setText(String s) { set(id, s); }
            public String getText() { synchronized (labels) { return labels.get(id); } }
        };
    }

    public ChoiceModelApp getChoiceModel(int id) {
        return new ChoiceModelApp() {
            public void setValue(int v) { source = v; }
            public int getValue() { return source; }
        };
    }

    public static synchronized void set(int id, String s) {
        de.audi.atip.hmi.event.TestHmiThread.check("model " + id);
        synchronized (labels) { labels.put(id, s); }
        Screen[] now = shown;
        for (int i = 0; i < now.length; i++) {
            if (now[i] != null) ((ScreenWidget) now[i]).modelUpdate(id);
        }
    }

    public static String label(int id) {
        synchronized (labels) { String s = labels.get(id); return s == null ? "" : s; }
    }
}
