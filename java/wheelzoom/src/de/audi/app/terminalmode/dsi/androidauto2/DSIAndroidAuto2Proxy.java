/*
 * Replacement for the firmware's de.audi.app.terminalmode.dsi.androidauto2.DSIAndroidAuto2Proxy
 * (AU57x K3341), written from scratch for this project against the public
 * DSIAndroidAuto2 interface; no stock or decompiled member is copied.
 *
 * It passes every call to the DSI Android Auto service that is currently
 * attached and keeps the notification attributes the terminal mode asks for.
 * Three small hooks are added for the touchpad cursor: AaTouch gets this
 * proxy handle so taps can be posted, startService lets AaTouch advertise an
 * 800x480 touchscreen instead of the touchpad, and setNightMode passes the
 * day/night state on to AaTouch. Nothing else is changed; with
 * CLUSTERMAP_AA_TOUCH_CURSOR off the configuration and all calls are as before.
 *
 * The unit's J9 runs Java 1.2-level class files. Calls into AaTouch are caught
 * so a missing jar cannot stop Android Auto from starting.
 */
package de.audi.app.terminalmode.dsi.androidauto2;

import org.dsi.ifc.androidauto2.DSIAndroidAuto2;
import org.dsi.ifc.androidauto2.DSIAndroidAuto2Listener;
import org.dsi.ifc.androidauto2.ServiceConfiguration;
import org.dsi.ifc.androidauto2.TouchEvent;
import org.dsi.ifc.base.DSIListener;
import de.audi.atip.log.LogChannel;
import local.clustermap.AaTouch;

public class DSIAndroidAuto2Proxy implements DSIAndroidAuto2 {
    private final DSIAndroidAuto2Listener listener;
    private DSIAndroidAuto2 service;
    private int[] attributes = new int[0];

    public DSIAndroidAuto2Proxy(LogChannel logChannel, DSIAndroidAuto2Listener listener) {
        this.listener = listener;
        try {
            AaTouch.attach(this);
        } catch (Throwable ignored) {
            // the cursor is optional
        }
    }

    protected synchronized void addDSIService(DSIAndroidAuto2 next) {
        this.service = next;
        if (next != null) {
            next.setNotification(this.attributes, this.listener);
        }
    }

    protected synchronized void removeDSIService() {
        this.service = null;
    }

    private synchronized boolean hasAttribute(int attr) {
        for (int i = 0; i < this.attributes.length; i++) {
            if (this.attributes[i] == attr) {
                return true;
            }
        }
        return false;
    }

    private synchronized void remember(int attr) {
        if (hasAttribute(attr)) {
            return;
        }
        int[] grown = new int[this.attributes.length + 1];
        System.arraycopy(this.attributes, 0, grown, 0, this.attributes.length);
        grown[this.attributes.length] = attr;
        this.attributes = grown;
    }

    private synchronized void forget(int attr) {
        int at = -1;
        for (int i = 0; i < this.attributes.length; i++) {
            if (this.attributes[i] == attr) {
                at = i;
                break;
            }
        }
        if (at < 0) {
            return;
        }
        int[] smaller = new int[this.attributes.length - 1];
        System.arraycopy(this.attributes, 0, smaller, 0, at);
        System.arraycopy(this.attributes, at + 1, smaller, at, this.attributes.length - at - 1);
        this.attributes = smaller;
    }

    private synchronized int[] attributeArray() {
        int[] copy = new int[this.attributes.length];
        System.arraycopy(this.attributes, 0, copy, 0, copy.length);
        return copy;
    }

    private synchronized DSIAndroidAuto2 current() {
        return this.service;
    }

    public void setNotification(int[] attrs, DSIListener unused) {
        if (attrs != null) {
            for (int i = 0; i < attrs.length; i++) {
                remember(attrs[i]);
            }
        }
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.setNotification(attributeArray(), this.listener);
        }
    }

    public void setNotification(int attr, DSIListener unused) {
        remember(attr);
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.setNotification(attributeArray(), this.listener);
        }
    }

    public void setNotification(DSIListener unused) {
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.setNotification(this.listener);
        }
    }

    public void clearNotification(int[] attrs, DSIListener unused) {
        if (attrs != null) {
            for (int i = 0; i < attrs.length; i++) {
                forget(attrs[i]);
            }
        }
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.clearNotification(attrs, this.listener);
        }
    }

    public void clearNotification(int attr, DSIListener unused) {
        forget(attr);
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.clearNotification(attr, this.listener);
        }
    }

    public void clearNotification(DSIListener unused) {
        synchronized (this) {
            this.attributes = new int[0];
        }
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.clearNotification(this.listener);
        }
    }

    public void videoFocusNotification(int focus, boolean available) {
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.videoFocusNotification(focus, available);
        }
    }

    public void audioFocusNotification(int focus, boolean available) {
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.audioFocusNotification(focus, available);
        }
    }

    public void microphoneNotification(int focus, boolean available) {
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.microphoneNotification(focus, available);
        }
    }

    public void navFocusNotification(int focus, boolean available) {
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.navFocusNotification(focus, available);
        }
    }

    public void startService(ServiceConfiguration config) {
        try {
            AaTouch.attach(this);
            if (config != null && AaTouch.touchCursorEnabled()) {
                config.touchscreenAvailable = true;
                config.touchpadAvailable = false;
                if (config.touchscreenResolutionX <= 0) {
                    config.touchscreenResolutionX = 800;
                }
                if (config.touchscreenResolutionY <= 0) {
                    config.touchscreenResolutionY = 480;
                }
            }
        } catch (Throwable ignored) {
            // start Android Auto as configured
        }
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.startService(config);
        }
    }

    public void postButtonEvent(int key, int state) {
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.postButtonEvent(key, state);
        }
    }

    public void postTouchEvent(int source, TouchEvent[] events, int action, int pointer) {
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.postTouchEvent(source, events, action, pointer);
        }
    }

    public void postRotaryEvent(int ticks) {
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.postRotaryEvent(ticks);
        }
    }

    public void setNightMode(boolean night) {
        try {
            AaTouch.setNightMode(night);
        } catch (Throwable ignored) {
            // the cursor is optional
        }
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.setNightMode(night);
        }
    }

    public void bluetoothPairingResponse(boolean accepted) {
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.bluetoothPairingResponse(accepted);
        }
    }

    public void bluetoothAuthenticationData(String data) {
        DSIAndroidAuto2 s = current();
        if (s != null) {
            s.bluetoothAuthenticationData(data);
        }
    }
}
