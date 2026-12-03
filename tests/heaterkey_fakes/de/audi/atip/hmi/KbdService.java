package de.audi.atip.hmi;

/* Test stand-in for the stock interface: only what TelKey calls. */
public interface KbdService {
    int getActiveHK();

    void setHKIlluminationExclusive(int terminal, int key, boolean on);
}
