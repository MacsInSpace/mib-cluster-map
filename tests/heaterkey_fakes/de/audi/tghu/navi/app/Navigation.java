package de.audi.tghu.navi.app;

/* Test stand-in: hands out the fake framework the test sets. */
public class Navigation {
    public static de.audi.atip.base.IFrameworkAccess fw;

    public static de.audi.atip.base.IFrameworkAccess getFramework() {
        return fw;
    }
}
