package de.audi.tghu.hmi.view.combi.ddp2;

/* Stand-in: the text is textIds[model 1122's value], then "%1" replaced
 * when replacement models are set, as the stock updateText does. */
public class CombiChoiceLabel extends AbstractCombiLabel {
    private int[] textIds;
    public void setContent(int[] ids) { de.audi.atip.hmi.event.TestHmiThread.check("header"); this.textIds = ids; }
    public void forceUpdate() { updateText(); }
    protected void updateText() {
        int v = de.audi.tghu.fwhmi.FwHMI.source;
        if (this.textIds != null) this.textId = this.textIds[v]; // a radio screen's: no content
        super.updateText();
    }
}
