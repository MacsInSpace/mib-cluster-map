package de.audi.app.terminalmode.keyevents;

/* Test stand-in for the stock enum-like Key class. */
public class Key {
    public static final Key DDS_SELECT = new Key("DDS_SELECT");
    public static final Key BACK = new Key("BACK");
    public static final Key SOFTKEY_EAST = new Key("SOFTKEY_EAST");
    public static final Key SOFTKEY_WEST = new Key("SOFTKEY_WEST");
    public static final Key JS_NORTH = new Key("JS_NORTH");
    public static final Key JS_SOUTH = new Key("JS_SOUTH");
    public static final Key JS_WEST = new Key("JS_WEST");
    public static final Key JS_EAST = new Key("JS_EAST");
    public static final Key JS_MIDDLE = new Key("JS_MIDDLE");
    private final String name;

    public Key(String name) {
        this.name = name;
    }

    public String toString() {
        return this.name;
    }
}
