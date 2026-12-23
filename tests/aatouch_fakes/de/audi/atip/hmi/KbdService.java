package de.audi.atip.hmi;

/* Test stand-in for the stock interface, only what TouchCursor calls. */
public interface KbdService {
    boolean setRecognizerMode(int mode, KbdGenericSettings settings);
}
