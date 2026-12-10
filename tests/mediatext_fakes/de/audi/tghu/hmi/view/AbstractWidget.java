package de.audi.tghu.hmi.view;

/* Stand-in: the stock widget's invalid mark and repaint request (lsd.jar
 * AbstractWidget); a screen overrides triggerRepaint. */
public abstract class AbstractWidget {
    public boolean invalid;
    public void setInvalid(boolean b) { de.audi.atip.hmi.event.TestHmiThread.check("invalid"); this.invalid = b; }
    public void triggerRepaint() { }
}
