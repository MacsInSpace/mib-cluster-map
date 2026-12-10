package de.audi.tghu.hmi.view.combi.ddp2;

/* Stand-in: the stock CombiLabel keeps its place on the cockpit screen in a
 * private logicalID (setLogicalWidgetID); the tab is widget 0. */
public class CombiLabel extends AbstractCombiLabel {
    private int logicalID;
    public void setLogicalWidgetID(int id) { this.logicalID = id; }
}
