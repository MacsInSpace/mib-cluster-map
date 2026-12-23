package org.dsi.ifc.androidauto2;

/* Test stand-in: stock's answers, touchpad yes and touchscreen no, with the
   newer interface's display size. */
public class ServiceConfiguration {
    public ServiceConfiguration() { }
    public boolean isTouchpadAvailable() { return true; }
    public boolean isTouchscreenAvailable() { return false; }
    public int getTouchscreenResolutionX() { return 1024; }
    public int getTouchscreenResolutionY() { return 480; }
    public int getWindowOffsetX() { return 0; }
    public int getWindowOffsetY() { return 0; }
    public int getWindowResolutionX() { return 0; }
    public int getWindowResolutionY() { return 0; }
}
