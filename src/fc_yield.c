#include "fc_yield.h"

#ifndef FC_YIELD_TEST
#include "gal_hook.h"
#include <sys/stat.h>
#include <unistd.h>
#endif

fc_yield_event fc_yield_decide(fc_yield_state *s, int exists, long long mtime, long long now_ms)
{
    if (!exists) {
        if (!s->yielding) return FC_YIELD_NONE;
        s->yielding = 0;
        return FC_YIELD_RETURN;
    }
    if (!s->yielding) {
        s->yielding = 1;
        s->since_ms = now_ms;
        s->touched_ms = now_ms;
        s->mtime = mtime;
        return FC_YIELD_START;
    }
    if (mtime != s->mtime) {
        s->mtime = mtime;
        s->touched_ms = now_ms;
        return FC_YIELD_NONE;
    }
    if (now_ms - s->touched_ms >= FC_YIELD_MAX_AGE_MS) {
        s->yielding = 0;
        return FC_YIELD_EXPIRED;
    }
    return FC_YIELD_NONE;
}

#ifndef FC_YIELD_TEST
static fc_yield_state g_yield;
static long long g_next_poll_ms;

void fc_yield_init(void)
{
    if (unlink(FC_YIELD_PATH) == 0)
        gal_hook_log("event=focus.yield_cleared reason=hook_start fix=focus_control");
}

int fc_yield_poll(long long now_ms)
{
    struct stat st;
    int exists;

    if (now_ms < g_next_poll_ms) return g_yield.yielding;
    g_next_poll_ms = now_ms + FC_YIELD_POLL_MS;
    exists = stat(FC_YIELD_PATH, &st) == 0;
    switch (fc_yield_decide(&g_yield, exists, exists ? (long long)st.st_mtime : 0, now_ms)) {
    case FC_YIELD_START:
        gal_hook_log("event=focus.yield result=start file=" FC_YIELD_PATH " fix=focus_control");
        break;
    case FC_YIELD_RETURN:
        gal_hook_logf("event=focus.yield result=return reason=removed after_ms=%lld fix=focus_control",
                      now_ms - g_yield.since_ms);
        break;
    case FC_YIELD_EXPIRED:
        (void)unlink(FC_YIELD_PATH);
        gal_hook_logf("event=focus.yield result=return reason=expired untouched_ms=%lld after_ms=%lld fix=focus_control",
                      now_ms - g_yield.touched_ms, now_ms - g_yield.since_ms);
        break;
    default:
        break;
    }
    return g_yield.yielding;
}
#endif
