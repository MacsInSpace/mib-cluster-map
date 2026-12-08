#ifndef FC_YIELD_H
#define FC_YIELD_H

/*
 * Yield file: another app on the unit asks for the cockpit map window.
 *
 * While FC_YIELD_PATH exists, the focus controller sends the secondary back
 * to mode 2, stops our player and spawns none; when the file goes, it starts
 * the player again. Neither the stop nor the missing player counts towards
 * FC_SPAWN_LIMIT or the respawn backoff.
 *
 * Off unless another app creates the file. The file must be touched (or
 * rewritten) at least every FC_YIELD_MAX_AGE_MS while it is wanted: one left
 * behind by an app that died is removed after that long without a change, so
 * the map comes back on its own. Its age is measured on our monotonic clock
 * from the last change of its mtime, not from the mtime itself, so the unit's
 * wall clock being set (GPS, the car's time) cannot expire or extend it. /tmp
 * is RAM, so a reboot clears it; the hook also clears it once at start.
 */
#define FC_YIELD_PATH        "/tmp/clustermap.yield"
#define FC_YIELD_MAX_AGE_MS  600000LL   /* 10 minutes without a touch */
#define FC_YIELD_POLL_MS     500LL      /* stat at most this often */

typedef enum {
    FC_YIELD_NONE = 0,   /* no change */
    FC_YIELD_START,      /* the file appeared: give the window up */
    FC_YIELD_RETURN,     /* the file went: take the window back */
    FC_YIELD_EXPIRED     /* untouched for FC_YIELD_MAX_AGE_MS: remove it, take the window back */
} fc_yield_event;

typedef struct fc_yield_state {
    int yielding;
    long long since_ms;      /* when the current yield started */
    long long touched_ms;    /* when its mtime was last seen to change */
    long long mtime;         /* the mtime seen then */
} fc_yield_state;

/*
 * The decision alone, no file access (tests/fc_yield_test.c): one look at the
 * file at monotonic time now_ms. exists/mtime describe what stat() saw.
 */
fc_yield_event fc_yield_decide(fc_yield_state *s, int exists, long long mtime, long long now_ms);

/* Controller thread. */
void fc_yield_init(void);              /* clear a file left from before this gal */
int  fc_yield_poll(long long now_ms);  /* 1 while yielding; logs each change once */

#endif
