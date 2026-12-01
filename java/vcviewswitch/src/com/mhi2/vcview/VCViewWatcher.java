package com.mhi2.vcview;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

public class VCViewWatcher {
    private static String lastView = "";

    public static void setAppClass(Class cls) {}

    public static void setBundleContext(Object bc) {}

    public static void setServiceObject(Object obj) {}

    public static void start() {}

    public static void onFct54(Object listener, boolean largeMapView) {
        String view;
        if (largeMapView) {
            view = "large";
        } else {
            boolean sport = false;
            try {
                Field field = null;
                Class cls = listener.getClass();
                while (cls != null && field == null) {
                    try {
                        field = cls.getDeclaredField("viewSizeManagerFPK");
                    } catch (NoSuchFieldException t) {
                        cls = cls.getSuperclass();
                    }
                }
                if (field != null) {
                    field.setAccessible(true);
                    Object manager = field.get(listener);
                    if (manager != null) {
                        Method method = manager.getClass().getMethod("isSportskinSmallStage", new Class[0]);
                        Object value = method.invoke(manager, new Object[0]);
                        if (value instanceof Boolean) sport = ((Boolean) value).booleanValue();
                    }
                }
            } catch (Throwable t) {
                sport = false;
            }
            view = sport ? "sport" : "classic";
        }
        writeGalView(view);
    }

    private static void writeGalView(String view) {
        if (view == null || view.equals(lastView)) return;
        try {
            File tmp = new File("/tmp/gal_view.tmp");
            File dst = new File("/tmp/gal_view");
            FileOutputStream fos = new FileOutputStream(tmp);
            StringBuffer line = new StringBuffer(view);
            line.append('\n');
            fos.write(line.toString().getBytes("US-ASCII"));
            fos.close();
            if (!tmp.renameTo(dst)) {
                FileOutputStream fos2 = new FileOutputStream(dst);
                fos2.write(line.toString().getBytes("US-ASCII"));
                fos2.close();
                tmp.delete();
            }
            lastView = view;
        } catch (Throwable t) {}
    }

    public static void debugLog(String msg) {
        if (!new File("/tmp/aa_debug").exists()) return;
        try {
            FileWriter fw = new FileWriter("/tmp/vcviewswitch.log", true);
            PrintWriter pw = new PrintWriter(fw);
            pw.println(msg);
            pw.close();
        } catch (Throwable t) {}
    }
}
