package de.audi.atip.hmi.model;

/* Test stand-in for the stock model: the listener field is the protected
 * volatile buttonListener of ButtonModel, here on the class itself. */
public class VirtualButtonModel {
    protected volatile ButtonListener buttonListener = new FallbackListener();

    public void setVirtualButtonListener(VirtualButtonListener l) {
        this.buttonListener = l;
    }

    public VirtualButtonListener listener() {
        return (VirtualButtonListener) this.buttonListener;
    }

    public void setButtonListener(ButtonListener l) {
        this.buttonListener = l;
    }
}
