package de.audi.atip.hmi.modelaccess;

/* Test stand-in for the stock interface. */
public interface ChoiceModelApp {
    void setValue(int v);

    int getValue();

    int getHints();
}
