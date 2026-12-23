/*
 * screen_luma.c -- a small brightness map of the centre screen's Android Auto
 * picture, for the touchpad cursor's colour (ClusterMapAaTouch.jar).
 *
 * The phone picks its own light or dark look and never tells the car; what is
 * under the cursor (a light list, a dark map, Spotify's dark page in either
 * look) is what decides whether a dark or a white dot can be seen. The cockpit
 * player measures its own picture (player/picture.h), but that is the cockpit's
 * map, off when the map is off, and Google Maps has a day/night setting of its
 * own. So the centre screen's picture is read here, where it is already in
 * memory: gal is started with this library preloaded, gal decodes the centre
 * screen through libnvss_video.so, and libnvss_video hands each decoded
 * picture to the display through libnvmedia's exported
 * NvMediaVideoMixerRender. Defined here, that call comes to us first.
 *
 * Read from libnvss_video.so of every train checked (A6/A7 C7.5 K3663, P3634;
 * K3341, K3346, P3241, K3331, K3342; VW P4521, P4526, SEAT P4709; P5088,
 * P5089, P5098; K1006: five builds, instruction-identical at both call sites,
 * and libnvmedia's NvMediaVideoMixerRender and NvMediaVideoSurfaceLock the
 * same code in its five builds). The display call (libnvss_video +0x8dbc):
 *
 *   NvMediaVideoMixerRender(mixer, outputMask 1, background NULL, &primary,
 *                           NULL, NULL, NULL, &releaseList, timeStamp)
 *   primary = { pictureStructure 3 (a frame), next 0, CURRENT 0 (the picture
 *               to show, +8), previous 0, previous2 0, srcRect*, dstRect* }
 *
 * The other call (+0x75d4) passes no primary: nothing to read. A surface is
 * read as libnvss_video itself does at +0x91f4 and as the player's hardware
 * path does (player/opengl_gpu.cc nvm_cb_display): NvMediaVideoSurfaceLock
 * fills {width, height, Y, Y pitch, U, U pitch, V, V pitch}; Unlock.
 *
 * What is written, at most every SCREEN_LUMA_EVERY_MS and only while the
 * cursor asks for it (SCREEN_LUMA_WANT exists, looked at every second): every
 * 4th pixel of the Y plane of an 800 wide picture (SCREEN_LUMA_W x
 * SCREEN_LUMA_H points spread evenly over any size) into SCREEN_LUMA_PATH,
 * a 16-byte header and the points row by row:
 *
 *   "CMS1", u16 map width, u16 map height, u16 picture width,
 *   u16 picture height, u32 count (all little-endian), then w*h bytes 0-255
 *
 * in place and in one pwrite (/tmp is /dev/shmem: no rename). The cursor
 * reads only the points under itself, whenever it likes, so it also works over
 * a still screen, which sends no new pictures. A read that catches a write
 * half done mixes two pictures for one look; the cursor's margin absorbs it.
 *
 * Only read, never changed; the real call follows at once. Any failure (no
 * real function, a lock error, a layout not as above) is logged once and
 * turns the map off until gal starts again, and the file is removed. Cost: one
 * lock and 24000 bytes read and written, ten times a second at most.
 */
#include <dlfcn.h>
#include <fcntl.h>
#include <stdint.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#include "gal_hook.h"

#define SCREEN_LUMA_PATH "/tmp/clustermap-screen.luma"
#define SCREEN_LUMA_WANT "/tmp/clustermap-screen.want"
#define SCREEN_LUMA_W 200u
#define SCREEN_LUMA_H 120u
#define SCREEN_LUMA_HEADER 16u
#define SCREEN_LUMA_EVERY_MS 100LL
#define SCREEN_LUMA_WANT_MS 1000LL
#define NVMEDIA_PICTURE_STRUCTURE_FRAME 3u

typedef int (*mixer_render_fn)(void *, unsigned, void *, void *, void *, void *, void *, void *, void *);
typedef int (*surface_lock_fn)(void *, void *);
typedef int (*surface_unlock_fn)(void *);

static mixer_render_fn g_render;
static surface_lock_fn g_lock;
static surface_unlock_fn g_unlock;
static int g_off;                       /* failed once: never again until gal starts again */
static int g_want;                      /* the cursor asks for the map */
static long long g_wantAt = -1, g_doneAt = -1;
static int g_fd = -1;
static uint32_t g_count;
static unsigned g_seenW, g_seenH;
static unsigned char g_buf[SCREEN_LUMA_HEADER + SCREEN_LUMA_W * SCREEN_LUMA_H];

static long long luma_now_ms(void)
{
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return (long long)t.tv_sec * 1000LL + t.tv_nsec / 1000000L;
}

static void put16(unsigned char *p, unsigned v)
{
    p[0] = (unsigned char)(v & 0xffu);
    p[1] = (unsigned char)((v >> 8) & 0xffu);
}

static void put32(unsigned char *p, uint32_t v)
{
    put16(p, v & 0xffffu);
    put16(p + 2, v >> 16);
}

static void luma_drop_file(void)
{
    if (g_fd >= 0) {
        close(g_fd);
        g_fd = -1;
    }
    unlink(SCREEN_LUMA_PATH);
}

static void luma_off(const char *why, unsigned a, unsigned b)
{
    g_off = 1;
    luma_drop_file();
    gal_hook_logf("event=screen_luma.off reason=%s a=%u b=%u count=%lu action=off_until_restart",
                  why, a, b, (unsigned long)g_count);
}

/* One picture into the map; 0 when it was read, -1 when the map is off now. */
static int luma_read(void *surface)
{
    uint32_t map[64];
    memset(map, 0, sizeof(map));
    int rc = g_lock(surface, map);
    if (rc != 0) {
        luma_off("lock_failed", (unsigned)rc, 0u);
        return -1;
    }
    unsigned w = map[0], h = map[1], pitch = map[3];
    const unsigned char *y = (const unsigned char *)(uintptr_t)map[2];
    if (y == NULL || w < 320u || h < 240u || w > 1920u || h > 1088u || pitch < w || pitch > 4096u) {
        g_unlock(surface);
        luma_off("unexpected_layout", w, h);
        return -1;
    }
    unsigned char *out = g_buf + SCREEN_LUMA_HEADER;
    for (unsigned r = 0; r < SCREEN_LUMA_H; r++) {
        const unsigned char *row = y + (size_t)((2u * r + 1u) * h / (2u * SCREEN_LUMA_H)) * pitch;
        for (unsigned c = 0; c < SCREEN_LUMA_W; c++)
            *out++ = row[(2u * c + 1u) * w / (2u * SCREEN_LUMA_W)];
    }
    g_unlock(surface);
    if (w != g_seenW || h != g_seenH) {
        g_seenW = w;
        g_seenH = h;
        gal_hook_logf("event=screen_luma.picture width=%u height=%u pitch=%u map=%ux%u", w, h, pitch,
                      SCREEN_LUMA_W, SCREEN_LUMA_H);
    }
    memcpy(g_buf, "CMS1", 4);
    put16(g_buf + 4, SCREEN_LUMA_W);
    put16(g_buf + 6, SCREEN_LUMA_H);
    put16(g_buf + 8, w);
    put16(g_buf + 10, h);
    put32(g_buf + 12, ++g_count);
    if (g_fd < 0) {
        g_fd = open(SCREEN_LUMA_PATH, O_RDWR | O_CREAT, 0644);
        if (g_fd < 0) {
            luma_off("file_not_written", 0u, 0u);
            return -1;
        }
    }
    if (pwrite(g_fd, g_buf, sizeof(g_buf), 0) != (ssize_t)sizeof(g_buf)) {
        luma_off("file_not_written", 1u, 0u);
        return -1;
    }
    if (g_count == 1u)
        gal_hook_logf("event=screen_luma.first path=%s bytes=%u", SCREEN_LUMA_PATH, (unsigned)sizeof(g_buf));
    return 0;
}

static void luma_note(void *primary)
{
    if (g_off || primary == NULL)
        return;
    long long now = luma_now_ms();
    if (g_wantAt < 0 || now - g_wantAt >= SCREEN_LUMA_WANT_MS || now < g_wantAt) {
        g_wantAt = now;
        int want = access(SCREEN_LUMA_WANT, F_OK) == 0;
        if (want != g_want) {
            g_want = want;
            gal_hook_logf("event=screen_luma.%s", want ? "on" : "idle");
            if (!want)
                luma_drop_file();
        }
    }
    if (!g_want || (g_doneAt >= 0 && now - g_doneAt < SCREEN_LUMA_EVERY_MS && now >= g_doneAt))
        return;
    g_doneAt = now;
    if (g_lock == NULL || g_unlock == NULL) {
        g_lock = (surface_lock_fn)dlsym(RTLD_NEXT, "NvMediaVideoSurfaceLock");
        g_unlock = (surface_unlock_fn)dlsym(RTLD_NEXT, "NvMediaVideoSurfaceUnlock");
        if (g_lock == NULL || g_unlock == NULL) {
            luma_off("no_surface_lock", 0u, 0u);
            return;
        }
    }
    const uint32_t *desc = (const uint32_t *)primary;
    if (desc[0] != NVMEDIA_PICTURE_STRUCTURE_FRAME) {
        luma_off("not_a_frame", desc[0], 0u);
        return;
    }
    void *current = (void *)(uintptr_t)desc[2];
    if (current != NULL)
        (void)luma_read(current);
}

/* libnvss_video's call, through us: the map first, then the real one, unchanged. */
int NvMediaVideoMixerRender(void *mixer, unsigned mask, void *background, void *primary, void *secondary,
                            void *graphics0, void *graphics1, void *release, void *timeStamp)
{
    if (g_render == NULL) {
        g_render = (mixer_render_fn)dlsym(RTLD_NEXT, "NvMediaVideoMixerRender");
        if (g_render == NULL)
            return 1; /* NVMEDIA_STATUS_ERROR: cannot happen where libnvss_video is linked */
    }
    luma_note(primary);
    return g_render(mixer, mask, background, primary, secondary, graphics0, graphics1, release, timeStamp);
}
