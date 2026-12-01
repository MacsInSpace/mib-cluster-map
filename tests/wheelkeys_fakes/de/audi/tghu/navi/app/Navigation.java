package de.audi.tghu.navi.app;

/* Stand-in: the stock static getFramework(). */
public class Navigation {
    public static de.audi.atip.base.IFrameworkAccess fw = new de.audi.atip.base.IFrameworkAccess();

    public static de.audi.atip.base.IFrameworkAccess getFramework() {
        return fw;
    }
}
