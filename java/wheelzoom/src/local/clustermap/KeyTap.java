package local.clustermap;

import de.audi.atip.hmi.model.ButtonListener;

/**
 * mib-cluster-map: stands in front of one stock button listener (WheelKeys).
 * Every event is logged; a remapped button becomes a press and release of the
 * stock next/previous key instead, and a held-back one goes nowhere. Anything
 * else is passed on to the stock listener unchanged.
 *
 * Double tap (CLUSTERMAP_WHEEL_KEYS_DOUBLE_NEXT / _PREV, on by default): a
 * second tap of a remapped key soon after a short first one gives the key its
 * stock job instead (the voice key: Siri / speech dialog; the nav-info key:
 * repeat the last announcement). The first tap's skip is still waiting then:
 * the stock HardKeyDSIListener counts taps and skips only after 350 ms
 * without another one, by the sum (+1 next, -1 previous; nothing for 0). So
 * one tap of the opposite stock key cancels it, as long as the second tap
 * comes within CANCEL_MS of the first release. The voice key's second tap
 * arrives as the separate double-click model 140003 (seen on the car), which
 * hands it to the voice key's own KeyTap (WheelKeys.voiceTap).
 */
final class KeyTap implements ButtonListener {
    /* The stock skip waits 350 ms after the last tap; keep a margin. */
    static final long CANCEL_MS = 300L;
    /* A first tap longer than this was a seek, not a tap. */
    private static final long SHORT_MS = 500L;
    private static final int PTT_DOUBLE = 140003;

    private final int id;
    private final ButtonListener stock;
    /* The target a press went to, so its release goes there too even if the
     * mode changed in between; 0 when the last press was passed on. */
    private int pressedTo;
    private long pressedAt;
    /* When the last short remapped tap was released (0: none to pair with),
     * and that press's arguments, which the stock listener gets again. */
    private long tapReleasedAt;
    private int lastA, lastB;
    /* A double tap is under way: this press and its release go to stock. */
    private boolean doubling;

    KeyTap(int id, Object stock) {
        this.id = id;
        this.stock = stock instanceof ButtonListener ? (ButtonListener) stock : null;
    }

    int id() {
        return this.id;
    }

    public void keyPressed(int model, int a, int b) {
        long now = System.currentTimeMillis();
        this.doubling = false;
        int to = WheelKeys.target(this.id);
        if (to != 0 && WheelKeys.doubleTap(this.id) && now - this.tapReleasedAt < CANCEL_MS) {
            startDouble(to, a, b);
            return;
        }
        if (this.id == PTT_DOUBLE && WheelKeys.voiceDoubleTap()) {
            KeyTap voice = WheelKeys.voiceTap();
            if (voice != null && voice.pairs(now)) {
                line("pressed (voice key double tap)", a, b, 0, true);
                voice.startDouble(WheelKeys.target(voice.id), voice.lastA, voice.lastB);
                return;
            }
        }
        boolean held = to == 0 && WheelKeys.swallowed(this.id);
        line("pressed", a, b, to, held);
        this.pressedAt = now;
        this.pressedTo = to;
        this.tapReleasedAt = 0;
        if (to != 0) {
            this.lastA = a;
            this.lastB = b;
            WheelKeys.send(to, true);
        } else if (!held && this.stock != null) {
            this.stock.keyPressed(model, a, b);
        }
    }

    public void keyReleased(int model, int a, int b) {
        long now = System.currentTimeMillis();
        if (this.doubling) {
            this.doubling = false;
            this.tapReleasedAt = 0;
            line("released (double tap, stock)", a, b, 0, false);
            if (this.stock != null) {
                this.stock.keyReleased(this.id, a, b);
            }
            return;
        }
        int to = this.pressedTo;
        // A release with no remapped press before it (seen on the car after a
        // double press of the voice key, whose second press went to the held
        // back double-click model): it must not reach the stock listener
        // either, or the speech dialog sees a lone PTT release.
        boolean held = to == 0 && (WheelKeys.swallowed(this.id) || WheelKeys.target(this.id) != 0);
        line("released", a, b, to, held);
        this.pressedTo = 0;
        if (to != 0) {
            WheelKeys.send(to, false);
            this.tapReleasedAt = now - this.pressedAt < SHORT_MS ? now : 0;
        } else if (!held && this.stock != null) {
            this.stock.keyReleased(model, a, b);
        }
    }

    public void keyTyped(int model, int a, int b) {
        if (this.doubling) {
            line("typed (double tap, stock)", a, b, 0, false);
            if (this.stock != null) {
                this.stock.keyTyped(this.id, a, b);
            }
            return;
        }
        if (this.id == PTT_DOUBLE) {
            KeyTap voice = WheelKeys.voiceTap();
            if (voice != null && voice.doubling) {
                voice.keyTyped(voice.id, voice.lastA, voice.lastB);
                return;
            }
        }
        int to = WheelKeys.target(this.id);
        boolean held = to == 0 && WheelKeys.swallowed(this.id);
        // A model that only reports "typed" (no press/release of its own):
        // one short press of the target. After a press/release pair the
        // skip has already been sent, so nothing more.
        boolean alone = System.currentTimeMillis() - this.pressedAt > 1500L;
        line(to != 0 && !alone ? "typed, after its press" : "typed", a, b, alone ? to : 0, held || to != 0 && !alone);
        if (to != 0) {
            if (alone) {
                WheelKeys.send(to, true);
                WheelKeys.send(to, false);
            }
        } else if (!held && this.stock != null) {
            this.stock.keyTyped(model, a, b);
        }
    }

    /* True when a second tap now still pairs with this key's last short tap. */
    boolean pairs(long now) {
        return this.tapReleasedAt != 0 && now - this.tapReleasedAt < CANCEL_MS;
    }

    /* The second tap of a double: cancel the first tap's skip with one tap
     * of the opposite stock key, then give this press to the stock listener;
     * its release (and typed) follow it there. */
    void startDouble(int to, int a, int b) {
        StringBuffer s = new StringBuffer(80).append("key ").append(this.id)
                .append(" double tap -> stock (first tap's skip cancelled)");
        WheelKeys.log(s.toString());
        int opposite = to == WheelKeys.NEXT ? WheelKeys.PREV : WheelKeys.NEXT;
        WheelKeys.send(opposite, true);
        WheelKeys.send(opposite, false);
        this.doubling = true;
        this.pressedTo = 0;
        this.tapReleasedAt = 0;
        if (this.stock != null) {
            this.stock.keyPressed(this.id, a, b);
        }
    }

    private void line(String what, int a, int b, int to, boolean held) {
        if (WheelKeys.mode == WheelKeys.OFF_MODE) {
            return; // switched off in the menu: quiet as well as stock
        }
        StringBuffer s = new StringBuffer(80).append("key ").append(this.id).append(' ').append(what)
                .append(" (").append(a).append(',').append(b).append(')');
        if (to == WheelKeys.NEXT) s.append(" -> next track");
        else if (to == WheelKeys.PREV) s.append(" -> previous track");
        else if (to == WheelKeys.PHONE) s.append(" -> phone button (answer / hang up)");
        else if (to == WheelKeys.END_CALL) s.append(" -> end call (refuse)");
        else if (held) s.append(" -> held back");
        WheelKeys.log(s.toString());
    }
}
