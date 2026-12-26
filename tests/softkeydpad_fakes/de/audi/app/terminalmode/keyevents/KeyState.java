package de.audi.app.terminalmode.keyevents;

/* Test stand-in for the stock enum-like KeyState class. */
public class KeyState {
    public static final KeyState PRESSED = new KeyState("PRESSED");
    public static final KeyState LONGPRESSED = new KeyState("LONGPRESSED");
    public static final KeyState RELEASED = new KeyState("RELEASED");
    private final String name;

    private KeyState(String name) {
        this.name = name;
    }

    public String toString() {
        return this.name;
    }
}
