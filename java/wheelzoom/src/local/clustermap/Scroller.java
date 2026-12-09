package local.clustermap;

/**
 * mib-cluster-map: the part of a long text the cockpit's orange tab shows
 * now (MediaText). The cockpit cuts a text that does not fit with "...", and
 * none of its label types scrolls, so the head unit trims the text's start,
 * a little more each step, and sends the rest: the cockpit still cuts that
 * with "..." while more follows, and the end shows once it fits.
 *
 * width is how many characters the tab holds; it only says when the end is
 * reached (the rest is width characters or fewer). The cockpit's font is
 * proportional, so a width a little too small only stops the text later
 * than needed; a little too large stops it while "..." still shows.
 *
 * A new text, or the same text after a change of width, mode or words,
 * starts at its beginning and holds there for HOLD ms, then moves
 * one character (or, with words, to the next word) every STEP ms until its
 * end fits, holds for HOLD ms and goes back to the beginning. ONCE then
 * rests there until the text changes; LOOP holds and moves again. OFF, or a
 * text that fits in width characters, is shown whole (the cockpit cuts it as
 * stock).
 *
 * Plain logic, no stock classes: MediaText calls it on the HMI thread, one
 * Scroller per tab. Java 1.2 class library and language.
 */
final class Scroller {
    static final int OFF = 0, ONCE = 1, LOOP = 2;
    static final long HOLD = 2000L, STEP = 350L;

    private static final int START = 0, MOVING = 1, END = 2, RESTING = 3;

    private String full;
    private int pos;
    private int state;
    private long next;
    /* The settings the text started with: a change starts it again. */
    private int lastWidth, lastMode;
    private boolean lastWords;

    /** Forgets the text: the next one starts at its beginning. */
    void reset() {
        this.full = null;
    }

    /** The whole text the window is over (null: none yet). */
    String text() {
        return this.full;
    }

    /** True while the window still moves or holds before moving: the caller
     * then asks again every STEP ms, not at its slower idle pace. */
    boolean busy() {
        return this.full != null && this.state != RESTING;
    }

    /** The text to show at time now, moved a character at a time. */
    String window(String text, int width, int mode, long now) {
        return window(text, width, mode, false, now);
    }

    /** The text to show at time now: its start trimmed by the steps so far
     * (characters, or whole words with words). */
    String window(String text, int width, int mode, boolean words, long now) {
        if (!text.equals(this.full) || width != this.lastWidth || mode != this.lastMode
                || words != this.lastWords) {
            this.full = text;
            this.lastWidth = width;
            this.lastMode = mode;
            this.lastWords = words;
            this.pos = 0;
            this.state = START;
            this.next = now + HOLD;
        }
        int max = text.length() - width;
        if (mode == OFF || width <= 0 || max <= 0) {
            this.state = RESTING;
            return text;
        }
        if (now < this.next - HOLD - STEP) {
            this.next = now; // the clock went back: go on now
        }
        if (now >= this.next) {
            if (this.state == START) {
                this.state = MOVING;
                this.next = now + STEP;
                this.pos = step(text, 0, max, words);
            } else if (this.state == MOVING) {
                this.pos = step(text, this.pos, max, words);
                this.next = now + STEP;
            } else if (this.state == END) {
                this.pos = 0;
                this.state = mode == LOOP ? START : RESTING;
                this.next = now + HOLD;
            }
            if (this.state == MOVING && this.pos >= max) {
                this.state = END;
                this.next = now + HOLD;
            }
        }
        return text.substring(this.pos);
    }

    /* The next start: one character on, or the next word's first character
     * (past the spaces); max when no word starts before the end fits. */
    private static int step(String text, int pos, int max, boolean words) {
        if (!words) {
            return Math.min(pos + 1, max);
        }
        int i = pos;
        while (i < text.length() && text.charAt(i) != ' ') i++;
        while (i < text.length() && text.charAt(i) == ' ') i++;
        return i >= text.length() ? max : i;
    }
}
