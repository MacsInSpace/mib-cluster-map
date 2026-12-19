package de.audi.app.terminalmode.keyevents;

/** Compile-only stub for the stock interface in lsd.jxe. */
public interface ITerminalModeDSIKeyEventsController {
    void updateKey(Key key, KeyState state);

    void updateRotary(int steps);
}
