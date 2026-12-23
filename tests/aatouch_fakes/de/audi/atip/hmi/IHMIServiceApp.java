package de.audi.atip.hmi;

import de.audi.atip.hmi.modelaccess.ChoiceModelApp;

/* Test stand-in for the stock interface. */
public interface IHMIServiceApp {
    ChoiceModelApp getChoiceModel(int id);
}
