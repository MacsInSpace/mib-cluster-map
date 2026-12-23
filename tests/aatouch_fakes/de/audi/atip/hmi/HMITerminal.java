package de.audi.atip.hmi;

import de.audi.atip.hmi.view.IGUIManager;

/* Test stand-in for the stock interface. */
public interface HMITerminal {
    KbdService getKbdService();

    IGUIManager getGUIManager();
}
