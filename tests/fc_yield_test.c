/*
 * Yield file (src/fc_yield.h): the decision the focus controller takes on each
 * look at /tmp/clustermap.yield, without the file itself.
 *
 *   cc -O1 -I src -DFC_YIELD_TEST tests/fc_yield_test.c src/fc_yield.c
 */
#include <stdio.h>
#include <string.h>

#include "fc_yield.h"

static int fails;

static void expect(int got, int want, const char *what)
{
    if (got != want) {
        printf("FAIL %s: got %d, want %d\n", what, got, want);
        ++fails;
    }
}

int main(void)
{
    fc_yield_state s;
    long long t = 1000;

    /* No file: nothing happens, ever. */
    memset(&s, 0, sizeof s);
    expect(fc_yield_decide(&s, 0, 0, t), FC_YIELD_NONE, "no file");
    expect(fc_yield_decide(&s, 0, 0, t + FC_YIELD_MAX_AGE_MS * 3), FC_YIELD_NONE, "no file, later");
    expect(s.yielding, 0, "no file: not yielding");

    /* Appears, stays, goes: one start, one return. */
    expect(fc_yield_decide(&s, 1, 500, t), FC_YIELD_START, "file appears");
    expect(s.yielding, 1, "yielding after start");
    expect(fc_yield_decide(&s, 1, 500, t + 1000), FC_YIELD_NONE, "file stays");
    expect(fc_yield_decide(&s, 0, 0, t + 2000), FC_YIELD_RETURN, "file removed");
    expect(s.yielding, 0, "not yielding after return");
    expect(fc_yield_decide(&s, 0, 0, t + 3000), FC_YIELD_NONE, "return logged once");

    /* Untouched for the limit: expired, once. */
    memset(&s, 0, sizeof s);
    expect(fc_yield_decide(&s, 1, 500, t), FC_YIELD_START, "start 2");
    expect(fc_yield_decide(&s, 1, 500, t + FC_YIELD_MAX_AGE_MS - 1), FC_YIELD_NONE, "just under the limit");
    expect(fc_yield_decide(&s, 1, 500, t + FC_YIELD_MAX_AGE_MS), FC_YIELD_EXPIRED, "at the limit");
    expect(s.yielding, 0, "not yielding after expiry");
    /* The controller removes an expired file; if it were still there, it is a new yield. */
    expect(fc_yield_decide(&s, 0, 0, t + FC_YIELD_MAX_AGE_MS + 500), FC_YIELD_NONE, "expired file removed");

    /* Touched every few minutes: held for an hour, no expiry. */
    memset(&s, 0, sizeof s);
    expect(fc_yield_decide(&s, 1, 100, t), FC_YIELD_START, "start 3");
    {
        long long now = t;
        long long mtime = 100;
        int i;
        for (i = 0; i < 12; ++i) {
            now += 5LL * 60LL * 1000LL;   /* touched every 5 minutes */
            mtime += 300;
            expect(fc_yield_decide(&s, 1, mtime, now), FC_YIELD_NONE, "touched");
            expect(fc_yield_decide(&s, 1, mtime, now + 60000), FC_YIELD_NONE, "between touches");
        }
        expect(s.yielding, 1, "still yielding after an hour of touches");
    }

    /* The wall clock jumps (GPS time set): only a change of mtime counts, not its value. */
    memset(&s, 0, sizeof s);
    expect(fc_yield_decide(&s, 1, 2000000000LL, t), FC_YIELD_START, "start with a future mtime");
    expect(fc_yield_decide(&s, 1, 100, t + 1000), FC_YIELD_NONE, "mtime jumps back: a touch");
    expect(fc_yield_decide(&s, 1, 100, t + 1000 + FC_YIELD_MAX_AGE_MS - 1), FC_YIELD_NONE, "measured from the jump");
    expect(fc_yield_decide(&s, 1, 100, t + 1000 + FC_YIELD_MAX_AGE_MS), FC_YIELD_EXPIRED, "expires on the monotonic clock");

    if (fails == 0) printf("fc_yield_test: ok\n");
    return fails != 0;
}
