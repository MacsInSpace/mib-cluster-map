/*
 * The hook's map of the centre screen for the touchpad cursor's look from
 * the screen (src/screen_luma.c), with stand-ins for libnvmedia's display,
 * lock and unlock calls:
 *  - the real display call always follows, with the same arguments, whether
 *    the map is asked for or not, and also for a call with no picture;
 *  - nothing is read until the cursor asks (/tmp/clustermap-screen.want),
 *    and at most every 100 ms;
 *  - the map: the header ("CMS1", 200 x 120, the picture's size, a count)
 *    and the picture's points, the Y pitch respected;
 *  - the cursor no longer asking: the file goes;
 *  - any failure (a lock error, a layout not as expected, not a frame) turns
 *    it off until gal starts again, removes the file, and the display goes on.
 *
 * The hook keeps the picture's address in 32 bits, as the unit (32-bit ARM)
 * passes it, so the test's picture must lie below 4 GB: build_local.sh runs it
 * in the build container (Linux, which maps it there on request).
 */
#define _GNU_SOURCE
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include "../src/screen_luma.c"

static char g_lastLog[256];
void gal_hook_logf(const char *format, ...)
{
    va_list ap;
    va_start(ap, format);
    vsnprintf(g_lastLog, sizeof(g_lastLog), format, ap);
    va_end(ap);
    printf("      log: %s\n", g_lastLog);
}

static int fails;
static void check(const char *what, long got, long want)
{
    if (got == want) {
        printf("ok    %s\n", what);
    } else {
        printf("FAIL  %s: got %ld, want %ld\n", what, got, want);
        fails++;
    }
}

/* The stand-ins. */
static int g_renders, g_locks, g_unlocks, g_lockRc;
static void *g_args[9];
static unsigned g_mapW = 800, g_mapH = 480, g_mapPitch = 832;
static unsigned char *g_yPlane;
static void *g_lockedSurface;

static int fake_render(void *a, unsigned b, void *c, void *d, void *e, void *f, void *g, void *h, void *i)
{
    g_renders++;
    void *v[9] = {a, (void *)(uintptr_t)b, c, d, e, f, g, h, i};
    memcpy(g_args, v, sizeof(v));
    return 7;
}

static int fake_lock(void *surface, void *out)
{
    uint32_t *m = (uint32_t *)out;
    g_locks++;
    g_lockedSurface = surface;
    if (g_lockRc)
        return g_lockRc;
    m[0] = g_mapW;
    m[1] = g_mapH;
    m[2] = (uint32_t)(uintptr_t)g_yPlane;
    m[3] = g_mapPitch;
    return 0;
}

static int fake_unlock(void *surface)
{
    (void)surface;
    g_unlocks++;
    return 0;
}

static uint32_t g_desc[7];

/* One display call as libnvss_video makes it, for a picture (or none). */
static int render(int withPicture)
{
    return NvMediaVideoMixerRender((void *)0x11, 1u, NULL, withPicture ? g_desc : NULL, NULL, NULL, NULL,
                                   (void *)0x22, (void *)0x33);
}

static int exists(const char *p)
{
    struct stat st;
    return stat(p, &st) == 0;
}

static unsigned char g_file[SCREEN_LUMA_HEADER + SCREEN_LUMA_W * SCREEN_LUMA_H];
static int read_map(void)
{
    FILE *f = fopen(SCREEN_LUMA_PATH, "rb");
    if (!f)
        return 0;
    size_t n = fread(g_file, 1, sizeof(g_file), f);
    fclose(f);
    return n == sizeof(g_file);
}

static unsigned u16(const unsigned char *p)
{
    return p[0] | (unsigned)p[1] << 8;
}

/* As gal starts: not off, nothing asked, nothing read. */
static void restart(void)
{
    luma_drop_file();
    g_off = g_want = 0;
    g_wantAt = g_doneAt = -1;
    g_count = 0;
    g_seenW = g_seenH = 0;
    g_render = fake_render;
    g_lock = fake_lock;
    g_unlock = fake_unlock;
    g_renders = g_locks = g_unlocks = g_lockRc = 0;
    g_mapW = 800;
    g_mapH = 480;
    g_mapPitch = 832;
    g_desc[0] = NVMEDIA_PICTURE_STRUCTURE_FRAME;
}

static void want(int on)
{
    if (on) {
        FILE *f = fopen(SCREEN_LUMA_WANT, "w");
        if (f)
            fclose(f);
    } else {
        unlink(SCREEN_LUMA_WANT);
    }
    g_wantAt = -1; /* looked at again at the next call, not a second later */
}

int main(void)
{
    /* The picture: dark above, light below, the pitch's padding white. */
    int flags = MAP_PRIVATE | MAP_ANONYMOUS;
#ifdef MAP_FIXED_NOREPLACE
    flags |= MAP_FIXED_NOREPLACE;
#else
    flags |= MAP_FIXED;
#endif
    g_yPlane = mmap((void *)0x10000000, 832 * 1088, PROT_READ | PROT_WRITE, flags, -1, 0);
    if (g_yPlane == MAP_FAILED || (uintptr_t)g_yPlane >= 0x100000000ULL) {
        printf("FAIL  no picture below 4 GB on this host (run it in the build container)\n");
        return 1;
    }
    for (unsigned r = 0; r < 480; r++) {
        memset(g_yPlane + r * 832, r < 240 ? 20 : 220, 800);
        memset(g_yPlane + r * 832 + 800, 255, 32);
    }
    g_desc[2] = 0x1234; /* the current surface, a handle only */

    restart();
    want(0);
    check("not asked: the display call goes through", render(1), 7);
    check("not asked: the real call has the same arguments",
          g_args[0] == (void *)0x11 && g_args[1] == (void *)1 && g_args[3] == g_desc && g_args[7] == (void *)0x22 &&
              g_args[8] == (void *)0x33,
          1);
    check("not asked: nothing locked", g_locks, 0);
    check("not asked: no file", exists(SCREEN_LUMA_PATH), 0);

    want(1);
    render(1);
    check("asked: the picture is locked and unlocked once", g_locks * 10 + g_unlocks, 11);
    check("the surface locked is the current one", g_lockedSurface == (void *)0x1234, 1);
    check("the display call still goes through", g_renders, 2);
    check("the map is written", read_map(), 1);
    check("header CMS1", memcmp(g_file, "CMS1", 4), 0);
    check("map 200 x 120", u16(g_file + 4) * 1000 + u16(g_file + 6), 200120);
    check("picture 800 x 480", u16(g_file + 8) * 1000 + u16(g_file + 10), 800480);
    check("count 1", u16(g_file + 12), 1);
    int dark = 1, light = 1;
    for (unsigned r = 0; r < SCREEN_LUMA_H; r++)
        for (unsigned c = 0; c < SCREEN_LUMA_W; c++) {
            unsigned v = g_file[SCREEN_LUMA_HEADER + r * SCREEN_LUMA_W + c];
            if (r < SCREEN_LUMA_H / 2 && v != 20)
                dark = 0;
            if (r >= SCREEN_LUMA_H / 2 && v != 220)
                light = 0;
        }
    check("the upper half of the map is the picture's dark half", dark, 1);
    check("the lower half is its light half (the pitch's padding never read)", light, 1);

    render(1);
    check("within 100 ms: not read again", g_locks, 1);
    g_doneAt = -1;
    render(1);
    check("later: read again", g_locks, 2);
    read_map();
    check("count 2", u16(g_file + 12), 2);
    g_doneAt = -1;
    render(0);
    check("a call with no picture: nothing read, the call goes through", g_locks * 10 + g_renders, 25);

    want(0);
    render(1);
    check("no longer asked: the file goes", exists(SCREEN_LUMA_PATH), 0);
    check("no longer asked: nothing locked", g_locks, 2);

    /* Failures: off until gal starts again, the file gone, the display going on. */
    struct { const char *what; int lockRc; unsigned w, pitch, structure; const char *reason; } bad[] = {
        {"a lock error", 5, 800, 832, 3, "reason=lock_failed"},
        {"a pitch narrower than the picture", 0, 800, 640, 3, "reason=unexpected_layout"},
        {"a picture too wide", 0, 2048, 4096, 3, "reason=unexpected_layout"},
        {"not a frame (a field)", 0, 800, 832, 1, "reason=not_a_frame"},
    };
    for (size_t i = 0; i < sizeof(bad) / sizeof(bad[0]); i++) {
        char what[128];
        restart();
        want(1);
        render(1); /* a good read first, so there is a file to remove */
        g_lockRc = bad[i].lockRc;
        g_mapW = bad[i].w;
        g_mapPitch = bad[i].pitch;
        g_desc[0] = bad[i].structure;
        g_doneAt = -1;
        int rc = render(1);
        snprintf(what, sizeof(what), "%s: off, logged", bad[i].what);
        check(what, g_off && strstr(g_lastLog, bad[i].reason) != NULL, 1);
        snprintf(what, sizeof(what), "%s: the file removed", bad[i].what);
        check(what, exists(SCREEN_LUMA_PATH), 0);
        snprintf(what, sizeof(what), "%s: the display call goes through", bad[i].what);
        check(what, rc, 7);
        int locks = g_locks;
        g_lockRc = 0;
        g_mapW = 800;
        g_mapPitch = 832;
        g_desc[0] = 3;
        g_doneAt = -1;
        render(1);
        snprintf(what, sizeof(what), "%s: never read again", bad[i].what);
        check(what, g_locks, locks);
    }
    restart();
    want(0);
    if (fails) {
        printf("%d failed\n", fails);
        return 1;
    }
    printf("SCREEN_LUMA_TEST_OK\n");
    return 0;
}
