package de.audi.atip.hmi.model;

/* Stand-in with the stock field name and dispatch: keyPressed(a, b) calls
 * buttonListener.keyPressed(id, a, b). */
public class ButtonModel {
    public static final StringBuffer LOG = new StringBuffer();
    final int id;
    protected volatile ButtonListener buttonListener;

    public ButtonModel(int id) {
        this.id = id;
    }

    public void setButtonListener(ButtonListener l) {
        this.buttonListener = l;
    }

    public void keyPressed(int a, int b) {
        if (buttonListener != null) buttonListener.keyPressed(id, a, b);
    }

    public void keyReleased(int a, int b) {
        if (buttonListener != null) buttonListener.keyReleased(id, a, b);
    }

    public void keyTyped(int a, int b) {
        if (buttonListener != null) buttonListener.keyTyped(id, a, b);
    }
}
