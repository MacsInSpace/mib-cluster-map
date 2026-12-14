package de.audi.tghu.hmi.view;

/* Stand-in: the text of a label is its text id's text with "%1" replaced by
 * the first replacement model's text, worked out again on each update. As
 * the stock AbstractCombiLabel.updateText (lsd.jar MU1425), a text id below 0
 * keeps the text the label holds, and with no replacement models nothing is
 * replaced: MediaText holds its own tab text that way. */
public abstract class AbstractLabelWidget extends AbstractWidget {
    protected String text;
    protected int textId = -1;
    protected int[] replacementIDs;
    protected int fontIndex;

    public void setTextId(int id) { de.audi.atip.hmi.event.TestHmiThread.check("text id"); this.textId = id; }
    public void setReplacementIDs(int[] ids) { this.replacementIDs = ids; }
    public void setText(String s) { de.audi.atip.hmi.event.TestHmiThread.check("text"); this.text = s; }
    public void processTextReplacementUpdateEvent() {
        if (this.replacementIDs != null) updateText();
    }
    protected void updateText() {
        this.invalid = true;
        String t = this.textId >= 0 ? Texts.text(this.textId) : this.text;
        this.text = this.replacementIDs == null ? t : Texts.replace(t, this.replacementIDs);
    }
    /* The stock connected(InitializationContext): each label works its text
     * out again when its screen is connected, as the cockpit switches tabs. */
    public void connected() { updateText(); }
    public String shown() { return this.text; }
    public int font() { return this.fontIndex; }
}
