package de.audi.tghu.hmi.view.combi.ddp2;

import de.audi.atip.hmi.view.HMIView;
import de.audi.tghu.hmi.view.AbstractWidget;

/* Stand-in: CombiScreenFactory.kombiTerminalModePlay's widgets and routing
 * (lsd.jar MU1425), built the stock way and shown with the stock texts. */
public class CombiScreen extends de.audi.tghu.hmi.view.ScreenWidget {
    public CombiLabel tab = new CombiLabel();
    public CombiChoiceLabel header = new CombiChoiceLabel();
    public CombiMultiline row1 = new CombiMultiline(), row2 = new CombiMultiline(), row3 = new CombiMultiline();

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
        return s;
    }

    public String texts() {
        return "[" + tab.shown() + "] {" + header.shown() + "} " + row1.shown() + " | " + row2.shown() + " | " + row3.shown();
    }
}
