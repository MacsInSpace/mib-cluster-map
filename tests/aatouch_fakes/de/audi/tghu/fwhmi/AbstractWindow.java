package de.audi.tghu.fwhmi;

import de.audi.atip.base.IFrameworkAccess;
import de.audi.atip.hmi.IRootWindow;
import de.audi.atip.hmi.event.ATIPEvent;
import de.audi.atip.hmi.view.Screen;

/* Test stand-in for the stock abstract class. */
public class AbstractWindow implements IRootWindow {
    public IFrameworkAccess getFramework() {
        return null;
    }

    public int getTerminalID() {
        return 0;
    }

    public Screen getCurrentScreen() {
        return null;
    }

    public void repaint() {
    }

    public void processEvent(ATIPEvent event) {
    }
}
