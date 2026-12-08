package de.audi.atip.hmi;

/* Test stand-in for the stock interface. */
public interface IHMIServiceApp {
    de.audi.atip.hmi.modelaccess.ChoiceModelApp getChoiceModel(int id);

    de.audi.atip.hmi.modelaccess.ButtonModelApp getButtonModel(int id);
}
