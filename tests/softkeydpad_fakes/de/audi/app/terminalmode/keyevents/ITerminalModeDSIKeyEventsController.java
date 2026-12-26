package de.audi.app.terminalmode.keyevents;

/* Test stand-in for the stock interface. */
public interface ITerminalModeDSIKeyEventsController {
    void updateKey(Key key, KeyState state);

    void updateRotary(int steps);
}
