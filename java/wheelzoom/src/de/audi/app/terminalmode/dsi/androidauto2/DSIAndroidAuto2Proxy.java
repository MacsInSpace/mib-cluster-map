package de.audi.app.terminalmode.dsi.androidauto2;

import de.audi.atip.log.LogChannel;
import de.audi.atip.util.Util;
import de.audi.atip.utils.generics.GCopyOnWriteArrayList;
import de.audi.atip.utils.generics.GIterator;
import de.audi.atip.utils.generics.Generics;
import local.clustermap.AaTouch;
import org.dsi.ifc.androidauto2.DSIAndroidAuto2;
import org.dsi.ifc.androidauto2.DSIAndroidAuto2Listener;
import org.dsi.ifc.androidauto2.ServiceConfiguration;
import org.dsi.ifc.androidauto2.TouchEvent;
import org.dsi.ifc.base.DSIListener;

/**
 * Replacement of the firmware's DSIAndroidAuto2Proxy (AU57x K3341).
 *
 * Same as stock, plus for the touchpad cursor (AATOUCH):
 * - attach(this) to AaTouch, so the cursor can send touchscreen taps through
 *   this proxy to the Android Auto DSI service.
 * - startService changes the ServiceConfiguration the stock
 *   AndroidAuto2DSIManager builds (touchscreen off, touchpad on) to advertise
 *   an 800x480 touchscreen and no touchpad, so the phone accepts touchscreen
 *   touch events (the same way MIB2-Patcher's TOUCHCURSOR adds the touchscreen
 *   bit for CarPlay). The D-pad, rotary and button keys are unchanged.
 */
public class DSIAndroidAuto2Proxy implements DSIAndroidAuto2 {
    private final NullDSIAndroidAuto2 nullService;
    private volatile DSIAndroidAuto2 dsi;
    private final DSIAndroidAuto2Listener dsiListener;
    private final GCopyOnWriteArrayList attributeList;

    public DSIAndroidAuto2Proxy(LogChannel logChannel, DSIAndroidAuto2Listener listener) {
        this.dsiListener = listener;
        this.nullService = new NullDSIAndroidAuto2(logChannel);
        this.dsi = this.nullService;
        this.attributeList = Generics.newCopyOnWriteArrayList();
        AaTouch.attach(this);
    }

    protected synchronized void addDSIService(DSIAndroidAuto2 service) {
        this.dsi = service;
        int[] attrs = this.getArrayFromList(this.attributeList);
        this.dsi.setNotification(attrs, this.dsiListener);
    }

    protected synchronized void removeDSIService() {
        this.dsi = this.nullService;
    }

    private int[] getArrayFromList(GCopyOnWriteArrayList list) {
        int[] result = new int[list.size()];
        int n = 0;
        for (GIterator it = list.iterator(); it.hasNext();) {
            Object v = it.next();
            if (v == null) {
                continue;
            }
            result[n++] = ((Integer) v).intValue();
        }
        return result;
    }

    public void setNotification(int[] attrs, DSIListener listener) {
        for (int i = 0; i < attrs.length; ++i) {
            this.attributeList.addIfAbsent(Util.createInteger(attrs[i]));
        }
        this.dsi.setNotification(this.getArrayFromList(this.attributeList), this.dsiListener);
    }

    public void setNotification(int attr, DSIListener listener) {
        this.attributeList.addIfAbsent(Util.createInteger(attr));
        this.dsi.setNotification(this.getArrayFromList(this.attributeList), this.dsiListener);
    }

    public void setNotification(DSIListener listener) {
        this.dsi.setNotification(this.dsiListener);
    }

    public void clearNotification(int[] attrs, DSIListener listener) {
        for (int i = 0; i < attrs.length; ++i) {
            this.attributeList.remove(Util.createInteger(attrs[i]));
        }
        this.dsi.clearNotification(attrs, this.dsiListener);
    }

    public void clearNotification(int attr, DSIListener listener) {
        this.attributeList.remove(Util.createInteger(attr));
        this.dsi.clearNotification(attr, this.dsiListener);
    }

    public void clearNotification(DSIListener listener) {
        this.attributeList.clear();
        this.dsi.clearNotification(this.dsiListener);
    }

    public void videoFocusNotification(int a, boolean b) {
        this.dsi.videoFocusNotification(a, b);
    }

    public void audioFocusNotification(int a, boolean b) {
        this.dsi.audioFocusNotification(a, b);
    }

    public void microphoneNotification(int a, boolean b) {
        this.dsi.microphoneNotification(a, b);
    }

    public void navFocusNotification(int a, boolean b) {
        this.dsi.navFocusNotification(a, b);
    }

    public void startService(ServiceConfiguration config) {
        try {
            if (AaTouch.touchCursorEnabled()) {
                // Android Auto 2: touchscreen instead of the unused touchpad input.
                config.touchscreenAvailable = true;
                config.touchpadAvailable = false;
                if (config.touchscreenResolutionX <= 0) {
                    config.touchscreenResolutionX = 800;
                }
                if (config.touchscreenResolutionY <= 0) {
                    config.touchscreenResolutionY = 480;
                }
            }
            AaTouch.attach(this);
        } catch (Throwable ignored) {
            // Start Android Auto as configured
        }
        this.dsi.startService(config);
    }

    public void postButtonEvent(int key, int state) {
        this.dsi.postButtonEvent(key, state);
    }

    public void postTouchEvent(int source, TouchEvent[] events, int action, int pointer) {
        this.dsi.postTouchEvent(source, events, action, pointer);
    }

    public void postRotaryEvent(int ticks) {
        this.dsi.postRotaryEvent(ticks);
    }

    public void setNightMode(boolean night) {
        AaTouch.setNightMode(night);
        this.dsi.setNightMode(night);
    }

    public void bluetoothPairingResponse(boolean accepted) {
        this.dsi.bluetoothPairingResponse(accepted);
    }

    public void bluetoothAuthenticationData(String data) {
        this.dsi.bluetoothAuthenticationData(data);
    }
}
