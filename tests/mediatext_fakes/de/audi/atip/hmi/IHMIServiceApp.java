package de.audi.atip.hmi;
public interface IHMIServiceApp {
    de.audi.atip.hmi.modelaccess.LabelModelApp getLabelModel(int id);
    de.audi.atip.hmi.modelaccess.ChoiceModelApp getChoiceModel(int id);
}
