package de.audi.tghu.hmi.view;

/* Stand-in for the combi language texts MediaText uses (lang_data.zip). */
public final class Texts {
    public static String text(int id) {
        switch (id) {
            case 190002: return " ";
            case 190004: return "%1";
            case 190233: return "%1";
            case 190961: return "Media";
            case 190962: return "Track: %1";
            case 190963: return "Artist: %1";
            case 190964: return "Album: %1";
            case 190978: return "Audi smartphone interface";
            case 190979: return "Apple CarPlay";
            case 190980: return "Android Auto";
            default: return "?" + id;
        }
    }
    public static String format(int id, int[] replacements) {
        return replace(text(id), replacements);
    }
    public static String replace(String t, int[] replacements) {
        if (t == null) return null;
        String r = replacements == null || replacements.length == 0 ? "" : de.audi.tghu.fwhmi.FwHMI.label(replacements[0]);
        int p = t.indexOf("%1");
        return p < 0 ? t : t.substring(0, p) + r + t.substring(p + 2);
    }
}
