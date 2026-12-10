package de.audi.tghu.hmi.view;

import de.audi.atip.hmi.view.HMIView;

/* Stand-in: the stock screen's routing tables, field names as in lsd.jar. */
public class ScreenWidget extends AbstractWidget implements de.audi.atip.hmi.view.Screen {
    protected int id;
    protected int[] replacementIDs;
    protected AbstractWidget[][] replacementWidgets;
    private int[] viewModelIDs;
    protected HMIView[][] views;

    public ScreenWidget(int id) { this.id = id; }
    public int getID() { return this.id; }
    public void setReplacementWidgets(int[] ids, AbstractWidget[][] w) { this.replacementIDs = ids; this.replacementWidgets = w; }
    public void setViews(int[] ids, HMIView[][] v) { this.viewModelIDs = ids; this.views = v; }

    /* A model update, as ScreenWidget.propagateModelUpdateEvent routes it,
     * then the repaint CombiScreen.processModelUpdateEvent asks for. */
    public void modelUpdate(int model) {
        for (int i = 0; i < this.viewModelIDs.length; i++) {
            if (this.viewModelIDs[i] == model) {
                for (int j = 0; j < this.views[i].length; j++) ((AbstractLabelWidget) this.views[i][j]).updateText();
            }
        }
        for (int i = 0; i < this.replacementIDs.length; i++) {
            if (this.replacementIDs[i] == model) {
                AbstractWidget[] w = this.replacementWidgets[i];
                for (int j = 0; j < w.length; j++) ((AbstractLabelWidget) w[j]).processTextReplacementUpdateEvent();
            }
        }
        triggerRepaint();
    }
}
