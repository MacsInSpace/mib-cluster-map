/*
 * GAL_PLAYER_NVSS_SURVIVE (#169, #312, #232): what the hardware decoder path
 * does when the unit's decoder refuses a picture (NvSSVideoDecode returns
 * 0x80000003, "Buffer is too large to process"). The refused pictures are
 * keyframes over about 512 KiB (wiskiw's logs, #169: 533773 to 683771 bytes
 * refused, 481894 the largest accepted). Up to v1.2.22 the first refusal ends
 * hardware decoding: the stock map comes back for the rest of the drive and
 * the next boot runs one smaller picture (CLUSTERMAP_HD_RECOVERY).
 *
 * With the setting on, the player keeps the last picture on the cockpit,
 * skips the pictures that depend on the refused one (still acknowledging
 * them, so the phone keeps sending) and decodes again from the phone's next
 * keyframe. It never switches the cockpit to the stock map and back (owner,
 * 2026-12-19: that would be jarring). If no keyframe comes within the hold
 * time, or the decoder refuses several pictures in a row, it does what it did
 * before: one switch to the stock map, which stays.
 *
 * Phones send a keyframe on their own every 60 s (wiskiw, #312, #254, #329),
 * 80 to 120 s (the TT in #99), or not at all in two minutes (#232). So the
 * player can also ask for one: "ui" has the hook send the phone its UiConfig
 * again, "focus" has focus control grant the video focus again (the phone
 * answers a grant with a fresh keyframe). Whether either brings a keyframe
 * mid-drive is what the logs are to show.
 *
 * Pure logic, no I/O: the player and tests/nvss_refused_test.c share it.
 */
#ifndef NVSS_REFUSED_H
#define NVSS_REFUSED_H

#include <stdint.h>

enum nr_action {
    NR_DECODE = 0,   /* hand the picture to the decoder */
    NR_SKIP = 1,     /* skip it (still acknowledged), keep the last picture */
    NR_GIVE_UP = 2   /* the old behaviour: end hardware decoding */
};

enum nr_ask {
    NR_ASK_NONE = 0,
    NR_ASK_UI = 1,     /* hook re-sends the UiConfig */
    NR_ASK_FOCUS = 2   /* focus control grants the video focus again */
};

typedef struct nvss_refused {
    /* settings */
    int on;                 /* GAL_PLAYER_NVSS_SURVIVE=1 */
    unsigned max_in_row;    /* refusals in a row that end it (the 3rd) */
    uint64_t hold_ms;       /* GAL_PLAYER_NVSS_HOLD_S */
    int ask;                /* GAL_PLAYER_NVSS_ASK_IDR: enum nr_ask */
    uint64_t ask_every_ms;  /* asks again while still waiting */
    unsigned ask_max;       /* asks per wait */
    /* state */
    int waiting;            /* holding the last picture for a keyframe */
    unsigned in_row;        /* refusals since the last decoded picture */
    uint64_t wait_since;
    uint64_t asked_at;
    unsigned asks;
    /* for the log */
    unsigned survived;
    uint64_t held_max_ms;
} nvss_refused;

static inline void nr_init(nvss_refused *nr)
{
    nr->on = 0;
    nr->max_in_row = 3u;
    nr->hold_ms = 3000u;        /* a frozen map: short; the asks answer in ~0.2 s */
    nr->ask = NR_ASK_FOCUS;     /* a grant brings a keyframe at session start (#232) */
    nr->ask_every_ms = 1000u;
    nr->ask_max = 3u;
    nr->waiting = 0;
    nr->in_row = 0u;
    nr->wait_since = 0u;
    nr->asked_at = 0u;
    nr->asks = 0u;
    nr->survived = 0u;
    nr->held_max_ms = 0u;
}

/* *ask is set to the method to use now (NR_ASK_NONE: don't ask). */
static inline void nr_maybe_ask(nvss_refused *nr, uint64_t now, int *ask)
{
    if (nr->ask == NR_ASK_NONE || nr->asks >= nr->ask_max) return;
    if (nr->asks > 0u && now - nr->asked_at < nr->ask_every_ms) return;
    nr->asked_at = now;
    ++nr->asks;
    *ask = nr->ask;
}

/* Before each picture of the hardware path. */
static inline enum nr_action nr_before(nvss_refused *nr, int is_keyframe,
                                       uint64_t now, int *ask)
{
    *ask = NR_ASK_NONE;
    if (!nr->waiting) return NR_DECODE;
    if (now - nr->wait_since >= nr->hold_ms) return NR_GIVE_UP;
    nr_maybe_ask(nr, now, ask);
    return is_keyframe ? NR_DECODE : NR_SKIP;
}

/*
 * The decoder refused a picture. Only "no buffer" refusals are survivable,
 * and only once a picture has been drawn (a first picture refused means the
 * stream doesn't suit this decoder at all).
 */
static inline enum nr_action nr_refused(nvss_refused *nr, int no_buffer,
                                        unsigned long pictures_before,
                                        uint64_t now, int *ask)
{
    *ask = NR_ASK_NONE;
    if (!nr->on || !no_buffer || pictures_before == 0u) return NR_GIVE_UP;
    if (++nr->in_row >= nr->max_in_row) return NR_GIVE_UP;
    if (!nr->waiting) {
        nr->waiting = 1;
        nr->wait_since = now;
        nr->asks = 0u;
        nr->asked_at = 0u;
    } else if (nr->asks > 0u) {
        /* The keyframe just refused was most likely the answer to the last
         * ask: ask again now rather than after ask_every_ms. */
        nr->asked_at = now - nr->ask_every_ms;
    }
    nr_maybe_ask(nr, now, ask);
    return NR_SKIP;
}

/* A picture was decoded. Returns how long the last picture was held (0: no hold). */
static inline uint64_t nr_decoded(nvss_refused *nr, uint64_t now)
{
    uint64_t held = 0u;
    nr->in_row = 0u;
    if (nr->waiting) {
        held = now - nr->wait_since;
        if (held == 0u) held = 1u;
        nr->waiting = 0;
        ++nr->survived;
        if (held > nr->held_max_ms) nr->held_max_ms = held;
    }
    return held;
}

#endif /* NVSS_REFUSED_H */
