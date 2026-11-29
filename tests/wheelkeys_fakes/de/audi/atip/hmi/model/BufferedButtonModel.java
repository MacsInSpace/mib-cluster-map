package de.audi.atip.hmi.model;

/* Stand-in: the listener lives in the wrapped model (stock field buttonModel). */
public class BufferedButtonModel {
    private final ButtonModel buttonModel;

    public BufferedButtonModel(int id) {
        this.buttonModel = new ButtonModel(id);
    }

    public void setButtonListener(ButtonListener l) {
        buttonModel.setButtonListener(l);
    }

    public void keyPressed(int a, int b) {
        buttonModel.keyPressed(a, b);
    }

    public void keyReleased(int a, int b) {
        buttonModel.keyReleased(a, b);
    }

    public void keyTyped(int a, int b) {
        buttonModel.keyTyped(a, b);
    }
}
