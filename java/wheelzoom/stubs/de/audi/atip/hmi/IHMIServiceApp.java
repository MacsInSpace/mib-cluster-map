package de.audi.atip.hmi;

import de.audi.atip.hmi.modelaccess.ChoiceModelApp;
import de.audi.atip.hmi.modelaccess.VirtualButtonModelApp;

/** Compile-only stub for the stock interface in lsd.jxe. */
public interface IHMIServiceApp {
    ChoiceModelApp getChoiceModel(int id);

    VirtualButtonModelApp getVirtualButtonModel(int id);
}
