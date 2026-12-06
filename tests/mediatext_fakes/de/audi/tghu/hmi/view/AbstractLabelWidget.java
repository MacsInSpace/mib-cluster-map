package de.audi.tghu.hmi.view;

/* Stand-in: the text of a label is its text id's text with "%1" replaced by
 * the first replacement model's text, worked out again on each update. */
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
        this.text = Texts.format(this.textId, this.replacementIDs);
    }
    public String shown() { return this.text; }
    public int font() { return this.fontIndex; }
}
