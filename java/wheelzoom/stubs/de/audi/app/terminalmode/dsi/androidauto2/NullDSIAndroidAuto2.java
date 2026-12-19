package de.audi.app.terminalmode.dsi.androidauto2;

import de.audi.atip.log.LogChannel;
import org.dsi.ifc.androidauto2.DSIAndroidAuto2;
import org.dsi.ifc.androidauto2.ServiceConfiguration;
import org.dsi.ifc.androidauto2.TouchEvent;
import org.dsi.ifc.base.DSIListener;

/** Compile-only stub for the stock class in lsd.jxe. */
public class NullDSIAndroidAuto2 implements DSIAndroidAuto2 {
    public NullDSIAndroidAuto2(LogChannel logger) {
    }

    public void videoFocusNotification(int a, boolean b) {
    }

    public void audioFocusNotification(int a, boolean b) {
    }

    public void microphoneNotification(int a, boolean b) {
    }

    public void navFocusNotification(int a, boolean b) {
    }

    public void startService(ServiceConfiguration config) {
    }

    public void postButtonEvent(int key, int state) {
    }

    public void postTouchEvent(int source, TouchEvent[] events, int action, int pointer) {
    }

    public void postRotaryEvent(int ticks) {
    }

    public void setNightMode(boolean night) {
    }

    public void bluetoothPairingResponse(boolean accepted) {
    }

    public void bluetoothAuthenticationData(String data) {
    }

    public void setNotification(int[] attrs, DSIListener listener) {
    }

    public void setNotification(DSIListener listener) {
    }

    public void clearNotification(int[] attrs, DSIListener listener) {
    }

    public void clearNotification(int attr, DSIListener listener) {
    }

    public void clearNotification(DSIListener listener) {
    }
}
