package org.dsi.ifc.base;

/* Test stand-in: records which attributes are subscribed and let go. */
public class DSIBase {
    public final StringBuffer calls = new StringBuffer();

    public void setNotification(int attribute, DSIListener listener) {
        calls.append("set ").append(attribute).append(' ');
    }

    public void clearNotification(int attribute, DSIListener listener) {
        calls.append("clear ").append(attribute).append(' ');
    }
}
