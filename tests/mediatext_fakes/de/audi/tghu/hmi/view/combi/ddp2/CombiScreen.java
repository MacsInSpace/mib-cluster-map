package de.audi.tghu.hmi.view.combi.ddp2;

import de.audi.atip.hmi.view.HMIView;
import de.audi.tghu.hmi.view.AbstractWidget;

/* Stand-in: CombiScreenFactory.kombiTerminalModePlay's widgets and routing
 * (lsd.jar MU1425), built the stock way and shown with the stock texts. */
public class CombiScreen extends de.audi.tghu.hmi.view.ScreenWidget {
    public CombiLabel tab = new CombiLabel();
    public CombiChoiceLabel header = new CombiChoiceLabel();
    public CombiMultiline row1 = new CombiMultiline(), row2 = new CombiMultiline(), row3 = new CombiMultiline();
    /* Radio screens: another label the station name updates (not the tab). */
    public CombiLabel other = new CombiLabel();
    /* What the cockpit was last sent for the tab, and how many repaints. */
    public String cockpit;
    public int repaints;

    public CombiScreen(int id) { super(id); }

    public static CombiScreen mediaPlay() {
        CombiScreen s = new CombiScreen(190222);
        s.tab.setTextId(190961); s.tab.setReplacementIDs(new int[] {1140});
        s.header.setContent(new int[] {190978, 190979, 190980});
        s.row1.setTextId(190962); s.row1.setReplacementIDs(new int[] {1140});
        s.row2.setTextId(190963); s.row2.setReplacementIDs(new int[] {1137});
        s.row3.setTextId(190964); s.row3.setReplacementIDs(new int[] {1136});
        s.setViews(new int[] {67, 69, 72, 223, 1122}, new HMIView[][] {{}, {}, {}, {}, {s.header}});
        s.setReplacementWidgets(new int[] {63, 70, 71, 73, 74, 269, 1136, 1137, 1140},
            new AbstractWidget[][] {{}, {}, {}, {}, {}, {}, {s.row3}, {s.row2}, {s.tab, s.row1}});
        // connected(): every label works its text out once.
        s.tab.processTextReplacementUpdateEvent(); s.header.processTextReplacementUpdateEvent();
        s.header.forceUpdate(); s.row1.processTextReplacementUpdateEvent();
        s.row2.processTextReplacementUpdateEvent(); s.row3.processTextReplacementUpdateEvent();
        s.triggerRepaint();
        return s;
    }

    /* kombiTunSelectFM (190191, tab text 190233) or kombiTunSelectDAB
     * (190110, tab text 190004): the tab is the CombiLabel with logical
     * widget 0 that model 10023, the station name, updates; another label
     * of that model comes first in its slot. */
    public static CombiScreen radio(int id, int tabText) {
        CombiScreen s = new CombiScreen(id);
        s.other.setLogicalWidgetID(4); s.other.setTextId(190004); s.other.setReplacementIDs(new int[] {10023});
        s.tab.setLogicalWidgetID(0); s.tab.setTextId(tabText); s.tab.setReplacementIDs(new int[] {10023});
        s.setViews(new int[] {223}, new HMIView[][] {{}});
        s.setReplacementWidgets(new int[] {269, 10017, 10023, 10078},
            new AbstractWidget[][] {{}, {}, {s.other, s.tab}, {}});
        s.other.processTextReplacementUpdateEvent(); s.tab.processTextReplacementUpdateEvent();
        s.triggerRepaint();
        return s;
    }

    /* The stock CombiScreen.connected: shown again on the cockpit, every
     * label works its text out again (AbstractLabelWidget.connected ->
     * updateText), not through the routing tables, then the screen is sent. */
    public void reconnect() {
        de.audi.atip.hmi.event.TestHmiThread.check("connected");
        tab.connected(); header.connected(); row1.connected(); row2.connected(); row3.connected();
        other.connected();
        triggerRepaint();
    }

    /* CombiScreen.paint -> refreshTerminal: the cockpit gets a label's text
     * only here, and only when the label is marked invalid. */
    public void triggerRepaint() {
        de.audi.atip.hmi.event.TestHmiThread.check("repaint");
        this.repaints++;
        if (this.tab.invalid) {
            this.cockpit = this.tab.shown();
            this.tab.invalid = false;
        }
    }

    public String texts() {
        return "[" + tab.shown() + "] {" + header.shown() + "} " + row1.shown() + " | " + row2.shown() + " | " + row3.shown();
    }
}
