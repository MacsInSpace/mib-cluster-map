package local.clustermap;

/**
 * mib-cluster-map: the part of a long text the cockpit's orange tab shows
 * now (MediaText). The cockpit cuts a text that does not fit with "...", and
 * none of its label types scrolls, so the head unit sends a window of the
 * text, moved one character at a time.
 *
 * A new text starts at its beginning and holds there for HOLD ms, then moves
 * one character every STEP ms until its end shows, holds for HOLD ms and goes
 * back to the beginning. ONCE then rests there until the text changes; LOOP
 * holds and moves again. OFF, or a text that fits in width characters, is
 * shown whole (the cockpit cuts it as stock).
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

    /** The window of text to show at time now. */
    String window(String text, int width, int mode, long now) {
        if (!text.equals(this.full)) {
            this.full = text;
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
                this.pos = 1;
            } else if (this.state == MOVING) {
                this.pos++;
                this.next = now + STEP;
            } else if (this.state == END) {
                this.pos = 0;
                this.state = mode == LOOP ? START : RESTING;
                this.next = now + HOLD;
            }
            if (this.state == MOVING && this.pos >= max) {
                this.pos = max;
                this.state = END;
                this.next = now + HOLD;
            }
        }
        return text.substring(this.pos, Math.min(text.length(), this.pos + width));
    }
}
