package org.dsi.ifc.androidauto2;

import org.dsi.ifc.base.DSIBase;
import org.dsi.ifc.base.DSIListener;

/** Compile-only stub for the stock interface in the unit's DSI jar. */
public interface DSIAndroidAuto2 extends DSIBase {
    void videoFocusNotification(int a, boolean b);

    void audioFocusNotification(int a, boolean b);

    void microphoneNotification(int a, boolean b);

    void navFocusNotification(int a, boolean b);

    void startService(ServiceConfiguration config);

    void postButtonEvent(int key, int state);

    void postTouchEvent(int source, TouchEvent[] events, int action, int pointer);

    void postRotaryEvent(int ticks);

    void setNightMode(boolean night);

    void bluetoothPairingResponse(boolean accepted);

    void bluetoothAuthenticationData(String data);

    void setNotification(int[] attrs, DSIListener listener);

    void setNotification(DSIListener listener);

    void clearNotification(int[] attrs, DSIListener listener);

    void clearNotification(int attr, DSIListener listener);

    void clearNotification(DSIListener listener);
}
