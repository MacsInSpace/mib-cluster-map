package local.clustermap;

/**
 * mib-cluster-map: an all-capitals radio or media text in title case for the
 * cockpit's tab (MediaText). Many stations send RadioText+ artists, titles and
 * station names in capitals ("THE WAR ON DRUGS"); this gives "The War on
 * Drugs". A text with any lower-case letter is the sender's own case and is
 * returned as it is.
 *
 * Each word: first letter capital, the rest lower case ("SUM 41" -> "Sum 41",
 * "BLINK-182" -> "Blink-182", "JAY-Z" -> "Jay-Z", "MCCARTNEY" -> "McCartney",
 * "O'CONNOR" -> "O'Connor", "DON'T" -> "Don't"). Short words (SMALL: "a",
 * "the", "of", "and"...) are lower case except as the first or last word, or
 * the first after " - ", ":" or an opening bracket. Capitals lose which
 * letters were capitals, so these stay as they are: words with no vowel
 * (TLC, MGMT, DJ, XTC), with a dot between letters (R.E.M.), Roman numerals
 * of I, V and X (II, IV, XII), and the names in KEEP (AC/DC, ABBA...).
 *
 * Plain logic, no stock classes. Java 1.2 class library and language (no
 * regular expressions, no String.split).
 */
final class TitleCase {
    /* Lower case inside a name (the usual title-case short words). */
    private static final String[] SMALL = {"a", "an", "and", "as", "at", "but", "by", "for", "from", "in",
        "n'", "nor", "of", "on", "or", "the", "to", "via", "vs", "vs.", "with"};
    /* Names that stay as written here (acronyms with vowels). */
    private static final String[] KEEP = {"AC/DC", "ABBA", "UB40", "INXS", "KISS", "U2", "UK", "USA",
        "OK", "TV", "EP", "LP", "BTS", "ATB", "ELO", "AOA", "BAP", "EXO"};

    /* No vowel, but words, not acronyms (Mr. Big, Dr. Dre). */
    private static final String[] WORDS = {"mr", "mrs", "ms", "dr", "st", "jr", "sr"};

    private TitleCase() {
    }

    /** text in title case when it has capitals and no lower-case letter;
     * otherwise, or null, as it is. */
    static String fix(String text) {
        if (text == null || !allCaps(text)) {
            return text;
        }
        StringBuffer out = new StringBuffer(text.length());
        int n = text.length();
        int i = 0;
        boolean first = true; // the next word starts a name or a part
        while (i < n) {
            char c = text.charAt(i);
            if (c == ' ') {
                out.append(c);
                i++;
                continue;
            }
            int end = i;
            while (end < n && text.charAt(end) != ' ') end++;
            String word = text.substring(i, end);
            boolean last = isLast(text, end);
            out.append(word(word, first || last));
            // The next word starts a part after " - ", ":" or "(".
            char tail = word.charAt(word.length() - 1);
            first = word.equals("-") || tail == ':' || word.equals("(") || word.equals("[");
            i = end;
        }
        return out.toString();
    }

    /* Capitals and no lower-case letter. */
    private static boolean allCaps(String s) {
        boolean upper = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLowerCase(c)) {
                return false;
            }
            if (Character.isUpperCase(c)) {
                upper = true;
            }
        }
        return upper;
    }

    /* No other word after end. */
    private static boolean isLast(String s, int end) {
        for (int i = end; i < s.length(); i++) {
            if (s.charAt(i) != ' ') return false;
        }
        return true;
    }

    /* One word, its leading and trailing punctuation kept around the core. */
    private static String word(String w, boolean edge) {
        int a = 0, b = w.length();
        while (a < b && !Character.isLetterOrDigit(w.charAt(a))) a++;
        while (b > a && !Character.isLetterOrDigit(w.charAt(b - 1)) && w.charAt(b - 1) != '\'') b--;
        if (a >= b) {
            return w; // punctuation only ("-", "&")
        }
        String core = w.substring(a, b);
        boolean opens = a > 0 && (w.charAt(a - 1) == '(' || w.charAt(a - 1) == '[');
        return new StringBuffer(w.length()).append(w.substring(0, a))
                .append(core(core, edge || opens)).append(w.substring(b)).toString();
    }

    private static String core(String core, boolean edge) {
        for (int i = 0; i < KEEP.length; i++) {
            if (KEEP[i].equals(core)) return core;
        }
        String lower = core.toLowerCase();
        if (!edge) {
            for (int i = 0; i < SMALL.length; i++) {
                if (SMALL[i].equals(lower)) return lower;
            }
        }
        boolean word = false;
        for (int i = 0; i < WORDS.length; i++) {
            if (WORDS[i].equals(lower)) word = true;
        }
        if (!word && keepCaps(core)) {
            return core;
        }
        StringBuffer b = new StringBuffer(core.length());
        boolean up = true;
        for (int i = 0; i < core.length(); i++) {
            char c = lower.charAt(i);
            if (up && Character.isLetter(c)) {
                b.append(Character.toUpperCase(c));
                up = false;
            } else {
                b.append(c);
            }
            if (c == '-' || c == '/') {
                up = true; // Blink-182, Jay-Z
            } else if (c == '\'' && i == 1 && core.length() - i > 3) {
                up = true; // O'Connor, D'Angelo; not Don't, I'm
            }
            if (i == 1 && lower.startsWith("mc") && core.length() > 3 && Character.isLetter(lower.charAt(2))) {
                up = true; // McCartney
            }
        }
        return b.toString();
    }

    /* Words whose capitals are kept: no vowel (with Y as a vowel), a dot
     * between letters, or a Roman numeral of I, V and X. */
    private static boolean keepCaps(String core) {
        boolean letter = false, vowel = false, roman = core.length() >= 2;
        for (int i = 0; i < core.length(); i++) {
            char c = core.charAt(i);
            if (Character.isLetter(c)) {
                letter = true;
                if ("AEIOUY".indexOf(c) >= 0) vowel = true;
            }
            if ("IVX".indexOf(c) < 0) roman = false;
            if (c == '.' && i > 0 && i < core.length() - 1) return true; // R.E.M.
        }
        return roman || letter && !vowel && core.length() >= 2;
    }
}
