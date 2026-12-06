package de.audi.tghu.hmi.view.combi.ddp2;
public abstract class AbstractCombiLabel extends de.audi.tghu.hmi.view.AbstractLabelWidget implements de.audi.atip.hmi.view.HMIView {
    /* The cockpit sign before the text (CombiSign), 0: none. */
    protected int signID;
    public void setFontIndex(int f) { this.fontIndex = f; }
    public void setCombiSignID(int id) { this.signID = id; }
}
