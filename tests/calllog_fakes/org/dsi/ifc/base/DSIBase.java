package org.dsi.ifc.base;
public interface DSIBase {
    void setNotification(int attr, DSIListener l);
    void clearNotification(int attr, DSIListener l);
}
