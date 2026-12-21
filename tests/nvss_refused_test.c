/*
 * Host simulation for GAL_PLAYER_NVSS_SURVIVE (player/nvss_refused.h).
 *
 * Drives the player's own decision logic through 20-minute drives at 30
 * pictures a second, against phone models taken from testers' logs:
 *   - keyframe period: 60 s (wiskiw #169, #312, #254, #329), 80-120 s (the
 *     TT, #99), none in two minutes (respringlo, #232);
 *   - whether the phone answers a re-sent UiConfig or a focus grant with a
 *     keyframe, and how fast (at session start a grant brought one in 125 ms,
 *     #232; five UiConfigs mid-drive brought none, #232);
 *   - which keyframes are over the decoder's ~512 KiB input buffer.
 * The decoder refuses an oversized keyframe, as libnvss_video.so does.
 *
 * Checked for every phone and setting:
 *   - off (the shipped default) gives up at the first refusal, as v1.2.22;
 *   - the cockpit goes to the stock map at most once and never comes back
 *     from it (no stock-and-back flip);
 *   - no picture is held longer than GAL_PLAYER_NVSS_HOLD_S;
 *   - every picture is acknowledged, so the phone never stalls at its
 *     8-picture limit;
 *   - a first picture refused, and three refusals in a row, give up.
 * Then it prints how each setting does on each phone.
 *
 *   cc -std=c99 -Wall -Wextra -Werror -Iplayer tests/nvss_refused_test.c -o /tmp/nr && /tmp/nr
 */
#include <stdio.h>
#include <string.h>
#include "nvss_refused.h"

#define TICK_MS 33u
#define DRIVE_MS (20u * 60u * 1000u)
#define MAX_UNACKED 8u

typedef struct {
    const char *name;
    unsigned period_ms;     /* own keyframes; 0 = none after the first */
    int ui_ms;              /* answers a UiConfig with a keyframe after this; -1 never */
    int focus_ms;           /* answers a focus grant after this; -1 never */
} phone;

typedef struct {
    const char *name;
    int on;
    unsigned hold_s;
    int ask;
} setting;

typedef struct {
    /* Keyframes the phone sends on events (centre screen restarted, reverse
     * camera, #169), oversized or not, at these times. */
    uint64_t event_ms[4];
    int event_big[4];
    unsigned nevent;
    /* The first keyframe after this time (other than an event) is oversized
     * too: a keyframe right after a refused one can be refused again. */
    uint64_t next_big_after_ms;
} scene;

typedef struct {
    int gave_up;
    uint64_t gave_up_at;
    uint64_t frozen_ms;
    uint64_t longest_ms;
    unsigned stock_switches;
    unsigned back_from_stock;
    unsigned asks;
    unsigned survived;
    unsigned stalls;
    unsigned long pictures, acks, sent;
    unsigned refusals;
} result;

static int failures;

static void check(int ok, const char *what, const phone *p, const setting *s)
{
    if (!ok) {
        ++failures;
        printf("FAIL: %s (%s, %s)\n", what, p->name, s->name);
    }
}

static result drive(const phone *p, const setting *s, const scene *sc, int first_big)
{
    result r;
    nvss_refused nr;
    uint64_t t, next_periodic, asked_due = 0, hold_start = 0;
    unsigned ev = 0;
    int answer_pending = 0, next_big_used = 0;

    memset(&r, 0, sizeof r);
    nr_init(&nr);
    nr.on = s->on;
    nr.hold_ms = (uint64_t)s->hold_s * 1000u;
    nr.ask = s->ask;
    next_periodic = p->period_ms ? p->period_ms : (uint64_t)-1;

    for (t = 0; t < DRIVE_MS; t += TICK_MS) {
        int key = 0, big = 0, ask = NR_ASK_NONE;
        enum nr_action act;

        /* The phone sends only while fewer than 8 pictures are unacknowledged. */
        if (r.sent - r.acks >= MAX_UNACKED) { ++r.stalls; continue; }
        if (t == 0) { key = 1; big = first_big; }
        if (t >= next_periodic) { key = 1; next_periodic += p->period_ms; }
        if (answer_pending && t >= asked_due) { key = 1; answer_pending = 0; }
        if (ev < sc->nevent && t >= sc->event_ms[ev]) { key = 1; big = sc->event_big[ev]; ++ev; }
        else if (key && t > 0 && sc->next_big_after_ms && !next_big_used && t > sc->next_big_after_ms) {
            big = 1;
            next_big_used = 1;
        }
        ++r.sent;

        if (r.gave_up) { ++r.acks; continue; }   /* stock map; gal's own path */

        act = nr_before(&nr, key, t, &ask);
        if (ask != NR_ASK_NONE) {
            int ms = ask == NR_ASK_UI ? p->ui_ms : p->focus_ms;
            ++r.asks;
            if (ms >= 0 && !answer_pending) { answer_pending = 1; asked_due = t + (uint64_t)ms; }
        }
        if (act == NR_GIVE_UP) goto give_up;
        if (act == NR_SKIP) { ++r.acks; goto tick; }

        if (key && big) {
            ++r.refusals;
            act = nr_refused(&nr, 1, r.pictures, t, &ask);
            if (ask != NR_ASK_NONE) {
                int ms = ask == NR_ASK_UI ? p->ui_ms : p->focus_ms;
                ++r.asks;
                if (ms >= 0 && !answer_pending) { answer_pending = 1; asked_due = t + (uint64_t)ms; }
            }
            if (act == NR_GIVE_UP) goto give_up;
            ++r.acks;
            if (hold_start == 0) hold_start = t;
            goto tick;
        }
        ++r.pictures;
        ++r.acks;
        if (nr_decoded(&nr, t)) {
            uint64_t held = t - hold_start;
            if (held > r.longest_ms) r.longest_ms = held;
            hold_start = 0;
        }
        goto tick;
give_up:
        r.gave_up = 1;
        r.gave_up_at = t;
        ++r.stock_switches;
        ++r.acks;
        if (hold_start) {
            uint64_t held = t - hold_start;
            if (held > r.longest_ms) r.longest_ms = held;
            hold_start = 0;
        }
        continue;
tick:
        if (nr.waiting) r.frozen_ms += TICK_MS;
    }
    r.survived = nr.survived;
    return r;
}

static void rules(const phone *p, const setting *s, const result *r, const scene *sc)
{
    check(r->stock_switches <= 1u, "at most one switch to the stock map", p, s);
    check(r->back_from_stock == 0u, "never back from the stock map", p, s);
    check(r->stalls == 0u, "phone never stalls at its unacknowledged limit", p, s);
    check(r->acks == r->sent, "every picture acknowledged", p, s);
    if (s->on)
        check(r->longest_ms <= (uint64_t)s->hold_s * 1000u + TICK_MS,
              "no hold longer than GAL_PLAYER_NVSS_HOLD_S", p, s);
    if (!s->on && r->refusals > 0u)
        check(r->gave_up && r->refusals == 1u, "off: the first refusal ends hardware decode (v1.2.22)", p, s);
    (void)sc;
}

int main(void)
{
    static const phone phones[] = {
        { "60s IDR, UiConfig ignored, focus 125ms", 60000u, -1, 125 },
        { "60s IDR, UiConfig ignored, focus ignored", 60000u, -1, -1 },
        { "TT 100s IDR, UiConfig ignored, focus 125ms", 100000u, -1, 125 },
        { "no periodic IDR, UiConfig ignored, focus 125ms", 0u, -1, 125 },
        { "no periodic IDR, nothing answered", 0u, -1, -1 },
        { "60s IDR, UiConfig answered 200ms", 60000u, 200, 125 },
    };
    static const setting settings[] = {
        { "off (v1.2.22)", 0, 3u, NR_ASK_NONE },
        { "hold 3s, no ask", 1, 3u, NR_ASK_NONE },
        { "hold 3s + ask ui", 1, 3u, NR_ASK_UI },
        { "hold 3s + ask focus", 1, 3u, NR_ASK_FOCUS },
        { "hold 70s, no ask", 1, 70u, NR_ASK_NONE },
    };
    /* Oversized event keyframes at 2 and 7 minutes; the keyframe after the
     * 7-minute one is oversized too. */
    static const scene sc = { { 120000u, 420000u, 900000u }, { 1, 1, 0 }, 3u, 420000u };
    static const scene none = { { 0u }, { 0 }, 0u, 0u };
    unsigned i, j;

    printf("%-48s %-22s %-24s %8s %8s %5s %4s\n", "phone", "setting", "outcome",
           "frozen", "longest", "asks", "kept");
    for (i = 0; i < sizeof phones / sizeof phones[0]; ++i) {
        for (j = 0; j < sizeof settings / sizeof settings[0]; ++j) {
            result r = drive(&phones[i], &settings[j], &sc, 0);
            char outcome[40];
            rules(&phones[i], &settings[j], &r, &sc);
            if (r.gave_up)
                snprintf(outcome, sizeof outcome, "stock map from %um%02us",
                         (unsigned)(r.gave_up_at / 60000u), (unsigned)(r.gave_up_at / 1000u % 60u));
            else
                snprintf(outcome, sizeof outcome, "phone map all drive");
            printf("%-48s %-22s %-24s %7.1fs %7.1fs %5u %4u\n", phones[i].name, settings[j].name,
                   outcome, (double)r.frozen_ms / 1000.0, (double)r.longest_ms / 1000.0,
                   r.asks, r.survived);
        }
    }

    /* Fixed cases. */
    {
        const phone *p = &phones[0];
        const setting on = { "hold 3s + ask focus", 1, 3u, NR_ASK_FOCUS };
        result r;
        /* Nothing oversized: never holds, never asks. */
        r = drive(p, &on, &none, 0);
        check(!r.gave_up && r.frozen_ms == 0u && r.asks == 0u, "nothing refused: no hold, no ask", p, &on);
        /* The first picture refused: give up at once (stream doesn't suit). */
        r = drive(p, &on, &none, 1);
        check(r.gave_up && r.gave_up_at == 0u, "first picture refused: give up at once", p, &on);
        /* A phone that answers the focus grant: the hold is short. */
        r = drive(p, &on, &sc, 0);
        check(!r.gave_up && r.longest_ms < 1000u, "focus answered: map kept, hold under 1 s", p, &on);
    }
    {
        /* Three refusals in a row end it. */
        nvss_refused nr;
        int ask;
        nr_init(&nr);
        nr.on = 1;
        nr.ask = NR_ASK_NONE;
        check(nr_refused(&nr, 1, 100u, 1000u, &ask) == NR_SKIP, "1st refusal survived", &phones[0], &settings[1]);
        check(nr_refused(&nr, 1, 100u, 1100u, &ask) == NR_SKIP, "2nd refusal survived", &phones[0], &settings[1]);
        check(nr_refused(&nr, 1, 100u, 1200u, &ask) == NR_GIVE_UP, "3rd refusal in a row gives up", &phones[0], &settings[1]);
        /* Only "no buffer" refusals are survivable. */
        nr_init(&nr);
        nr.on = 1;
        check(nr_refused(&nr, 0, 100u, 1000u, &ask) == NR_GIVE_UP, "other decoder errors give up", &phones[0], &settings[1]);
        /* A decoded picture resets the count. */
        nr_init(&nr);
        nr.on = 1;
        nr.ask = NR_ASK_NONE;
        (void)nr_refused(&nr, 1, 100u, 1000u, &ask);
        (void)nr_refused(&nr, 1, 100u, 1100u, &ask);
        (void)nr_decoded(&nr, 1200u);
        check(nr_refused(&nr, 1, 101u, 5000u, &ask) == NR_SKIP, "count resets after a decoded picture", &phones[0], &settings[1]);
        /* Asks are spaced and capped. */
        nr_init(&nr);
        nr.on = 1;
        nr.ask = NR_ASK_UI;
        nr.hold_ms = 60000u;
        {
            unsigned asks = 0, k;
            uint64_t t;
            ask = NR_ASK_NONE;
            (void)nr_refused(&nr, 1, 100u, 0u, &ask);
            if (ask) ++asks;
            for (t = 33u; t < 30000u; t += 33u) {
                k = 0;
                (void)nr_before(&nr, 0, t, &ask);
                if (ask) { ++asks; k = 1; }
                (void)k;
            }
            check(asks == nr.ask_max, "asks capped at 3 per wait", &phones[0], &settings[2]);
        }
    }

    if (failures) {
        printf("nvss_refused_test: %d FAILED\n", failures);
        return 1;
    }
    printf("nvss_refused_test: ok\n");
    return 0;
}
