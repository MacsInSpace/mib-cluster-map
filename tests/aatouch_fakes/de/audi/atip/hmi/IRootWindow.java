package de.audi.atip.hmi;

import de.audi.atip.hmi.event.ATIPEventListener;
import de.audi.atip.hmi.view.Screen;

/* Test stand-in for the stock interface. */
public interface IRootWindow extends ATIPEventListener {
    Screen getCurrentScreen();

    void repaint();
}
