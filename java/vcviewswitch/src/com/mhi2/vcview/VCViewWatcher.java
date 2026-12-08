package com.mhi2.vcview;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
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
        boolean sport = false;
        boolean sportValueRead = false;
        String sportReadError = null;
        if (largeMapView) {
            view = "large";
        } else {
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
                        if (value instanceof Boolean) {
                            sport = ((Boolean) value).booleanValue();
                            sportValueRead = true;
                        }
                    }
                }
            } catch (Throwable t) {
                sport = false;
                sportReadError = t.toString();
            }
            view = sport ? "sport" : "classic";
        }
        StringBuffer sample = new StringBuffer("onFct54: largeMapView=");
        sample.append(largeMapView);
        sample.append(" sport=");
        sample.append(sport);
        sample.append(" sportValueRead=");
        sample.append(sportValueRead);
        if (sportReadError != null) {
            sample.append(" sportReadError=");
            sample.append(sportReadError);
        }
        sample.append(" selected=");
        sample.append(view);
        debugLog(sample.toString());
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
            StringBuffer message = new StringBuffer("writeGalView: wrote view=");
            message.append(view);
            debugLog(message.toString());
        } catch (Throwable t) {
            StringBuffer error = new StringBuffer("writeGalView failed: ");
            error.append(t);
            debugLog(error.toString());
        }
    }

    public static void debugLog(String msg) {
        if (!new File("/tmp/aa_debug").exists()) return;
        FileWriter fw = null;
        try {
            File log = new File("/tmp/vcviewswitch.log");
            if (log.length() > 65536L && !log.delete()) {
                throw new java.io.IOException("could not reset oversized vcviewswitch.log");
            }
            fw = new FileWriter(log, true);
            fw.write(msg);
            fw.write('\n');
            fw.close();
            fw = null;
        } catch (Throwable t) {
            StringBuffer error = new StringBuffer("VCViewWatcher log write failed: ");
            error.append(t);
            System.err.println(error.toString());
        } finally {
            if (fw != null) {
                try {
                    fw.close();
                } catch (Throwable t) {
                    StringBuffer error = new StringBuffer("VCViewWatcher log close failed: ");
                    error.append(t);
                    System.err.println(error.toString());
                }
            }
        }
    }
}
