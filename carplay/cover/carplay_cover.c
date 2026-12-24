/*
 * carplay_cover <dio_manager pid>
 *
 * CarPlay's cover art for the cockpit. The iPhone sends the cover of each
 * track over iAP2 and the unit's iPod driver (mm-ipod) keeps it, but CarPlay
 * (dio_manager) never asks for it. This asks, with the unit's own
 * libiap2client (iap2_nowplay_getartwork), and writes it the way Android
 * Auto's covers reach the cockpit: a 256x256 PNG in /var/app/icab/tmp, two
 * names in turn, because the picture server only sends a cover whose path
 * changed. COVER_POINTER tells the music jar (CarPlayCover.java) which file:
 * "<count> <path>", or "<count> -" for no cover.
 *
 * It only reads from the iPod driver. A process of its own, so a fault here
 * costs the cover and not CarPlay. Ends with dio_manager.
 * No song names in the log.
 */
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdarg.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <time.h>
#include <unistd.h>

#ifdef __QNX__
/* Not every copy of the QNX 6.5 headers has it. */
#define ptrdiff_t __PTRDIFF_TYPE__
#endif
#define STB_IMAGE_IMPLEMENTATION
#define STBI_ONLY_JPEG
#define STBI_NO_STDIO
#define STBI_NO_LINEAR
#define STBI_NO_HDR
#define STBI_NO_SIMD
#define STBI_NO_THREAD_LOCALS
#define STBI_MAX_DIMENSIONS 3000
#include "../../thirdparty/stb/stb_image.h"
#define STB_IMAGE_WRITE_IMPLEMENTATION
#define STBI_WRITE_NO_STDIO
#include "../../thirdparty/stb/stb_image_write.h"

/* tests/carplay_cover_test.sh builds it with other paths and shorter waits. */
#ifndef COVER_NOWPLAYING
#define COVER_NOWPLAYING "/ramdisk/pps/iap2/nowplaying"
#endif
#ifndef COVER_IPOD
#define COVER_IPOD "/dev/ipod0"
#endif
#ifndef COVER_LIB
#define COVER_LIB "libiap2client.so.1"
#endif
#ifndef COVER_DIR
#define COVER_DIR "/var/app/icab/tmp"
#endif
#ifndef COVER_POINTER
#define COVER_POINTER "/tmp/clustermap-cover"
#endif
#ifndef COVER_LOG
#define COVER_LOG "/tmp/clustermap-cover.log"
#endif
#ifndef TICK_MS
#define TICK_MS 150
#endif
/* After a change, look this many ticks for a picture other than the last. */
#define TRIES 40
/* No picture announced for this many ticks: no cover. */
#define NONE_AFTER 11
#define SIDE 256
#define POINTER_LEN 160
#define MAX_JPEG (4 * 1024 * 1024)
#define LOG_MAX (64L * 1024L)

typedef struct iap2_hdl iap2_hdl_t;
static iap2_hdl_t *(*p_connect)(const char *, uint32_t);
static int (*p_disconnect)(iap2_hdl_t *);
static int (*p_artwork)(iap2_hdl_t *, void *, size_t);

static unsigned g_count;      /* pointer changes, so each one is new text */
static int g_shown;           /* a cover is on the cockpit */
static uint32_t g_crc;        /* of the JPEG shown */
static volatile sig_atomic_t g_stop;

static void on_signal(int s) { (void)s; g_stop = 1; }

static void say(const char *fmt, ...)
{
    struct stat st;
    va_list ap;
    int big = stat(COVER_LOG, &st) == 0 && st.st_size > LOG_MAX;
    FILE *f = fopen(COVER_LOG, big ? "w" : "a");

    if (!f) return;
    va_start(ap, fmt);
    vfprintf(f, fmt, ap);
    va_end(ap);
    fputc('\n', f);
    fclose(f);
}

static int write_file(const char *path, int flags, const void *data, size_t len)
{
    const char *p = data;
    int fd = open(path, O_WRONLY | O_CREAT | flags, 0644);

    if (fd < 0) return -1;
    while (len > 0) {
        ssize_t n = write(fd, p, len);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) { close(fd); return -1; }
        p += n;
        len -= (size_t)n;
    }
    return close(fd);
}

/* /tmp is /dev/shmem, which has no rename(). So the line always has the same
 * length and goes over the old one in one write: never an empty file. */
static int point_to(const char *path)
{
    char line[POINTER_LEN];
    int n = snprintf(line, sizeof line, "%u %s", ++g_count, path ? path : "-");

    if (n < 0 || n >= (int)sizeof line) return -1;
    memset(line + n, ' ', sizeof line - (size_t)n);
    line[sizeof line - 1] = '\n';
    return write_file(COVER_POINTER, 0, line, sizeof line);
}

static void no_cover(const char *why)
{
    if (!g_shown) return;
    g_shown = 0;
    g_crc = 0;
    point_to(NULL);
    say("no cover (%s)", why);
}

/* A number from the driver's PPS object: "Name::134" or "Name:n:134". */
static long pps_number(const char *text, const char *name)
{
    size_t n = strlen(name);
    const char *p = text;

    while ((p = strstr(p, name)) != NULL) {
        if ((p == text || p[-1] == '\n') && p[n] == ':') {
            const char *q = strchr(p + n + 1, ':');
            const char *end = strchr(p, '\n');
            char *stop;
            long v;
            if (!q || (end && q > end)) return -1;
            v = strtol(q + 1, &stop, 10);
            return stop == q + 1 ? -1 : v;
        }
        p += n;
    }
    return -1;
}

static void now_playing(long *id, long *size)
{
    char buf[8192];
    size_t have = 0;
    int fd = open(COVER_NOWPLAYING, O_RDONLY);

    *id = *size = -1;
    if (fd < 0) return;
    while (have < sizeof buf - 1) {
        ssize_t n = read(fd, buf + have, sizeof buf - 1 - have);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) break;
        have += (size_t)n;
    }
    close(fd);
    buf[have] = 0;
    *id = pps_number(buf, "MediaItemArtworkFileTransferIdentifier");
    *size = pps_number(buf, "MediaItemArtworkSize");
}

static uint32_t crc_of(const unsigned char *p, size_t n)
{
    uint32_t c = 0xffffffffu;
    int k;
    while (n--) {
        c ^= *p++;
        for (k = 0; k < 8; k++) c = (c >> 1) ^ (0xedb88320u & (0u - (c & 1)));
    }
    return ~c;
}

/* The driver's current picture. The whole size in one read: it keeps one read
 * position for all clients and starts over when a read reaches the end. */
static unsigned char *get_jpeg(int *len)
{
    iap2_hdl_t *h = p_connect(COVER_IPOD, 0);
    unsigned char *buf = NULL;
    int size, n;

    if (!h) return NULL;
    size = p_artwork(h, NULL, 0);
    if (size > 4 && size <= MAX_JPEG && (buf = malloc((size_t)size)) != NULL) {
        n = p_artwork(h, buf, (size_t)size);
        /* Anything else is a picture that was swapped meanwhile: next tick. */
        if (n != size || buf[0] != 0xff || buf[1] != 0xd8) {
            free(buf);
            buf = NULL;
        }
        *len = n;
    }
    p_disconnect(h);
    return buf;
}

/* Fit w x h into the square, averaging; black beside a picture that is not
 * square. */
static void fit(const unsigned char *in, int w, int h, unsigned char *out)
{
    int big = w > h ? w : h;
    int dw = w * SIDE / big, dh = h * SIDE / big;
    int ox, oy, x, y, c;

    if (dw < 1) dw = 1;
    if (dh < 1) dh = 1;
    ox = (SIDE - dw) / 2;
    oy = (SIDE - dh) / 2;
    memset(out, 0, SIDE * SIDE * 3);
    for (y = 0; y < dh; y++) {
        int y0 = y * h / dh, y1 = (y + 1) * h / dh;
        if (y1 <= y0) y1 = y0 + 1;
        for (x = 0; x < dw; x++) {
            int x0 = x * w / dw, x1 = (x + 1) * w / dw;
            unsigned sum[3] = { 0, 0, 0 }, n;
            int i, j;
            if (x1 <= x0) x1 = x0 + 1;
            for (j = y0; j < y1; j++)
                for (i = x0; i < x1; i++)
                    for (c = 0; c < 3; c++) sum[c] += in[(j * w + i) * 3 + c];
            n = (unsigned)((x1 - x0) * (y1 - y0));
            for (c = 0; c < 3; c++)
                out[((y + oy) * SIDE + x + ox) * 3 + c] = (unsigned char)((sum[c] + n / 2) / n);
        }
    }
}

static int show(const unsigned char *jpeg, int len)
{
    static unsigned char square[SIDE * SIDE * 3];
    static int turn;
    char path[128];
    size_t i;
    int w, h, comp, png_len = 0, ok;
    unsigned char *rgb = stbi_load_from_memory(jpeg, len, &w, &h, &comp, 3), *png;

    if (!rgb) {
        say("cover of %d bytes not read: %s", len, stbi_failure_reason());
        return -1;
    }
    fit(rgb, w, h, square);
    stbi_image_free(rgb);
    /* 6 bits a channel: 15 to 40 % fewer bytes on the way to the cockpit. */
    for (i = 0; i < sizeof square; i++) square[i] = (unsigned char)((square[i] & 0xfc) | (square[i] >> 6));
    png = stbi_write_png_to_mem(square, SIDE * 3, SIDE, SIDE, 3, &png_len);
    if (!png) return -1;
    turn = !turn;
    snprintf(path, sizeof path, "%s/cp_cover_%c.png", COVER_DIR, turn ? 'a' : 'b');
    /* The name not on show, so nobody is reading it. */
    ok = write_file(path, O_TRUNC, png, (size_t)png_len) == 0;
    STBIW_FREE(png);
    if (!ok) {
        say("could not write %s: %s", path, strerror(errno));
        return -1;
    }
    return point_to(path);
}

static int load_library(void)
{
    void *lib = dlopen(COVER_LIB, RTLD_NOW);
    if (!lib) { say("no %s: %s", COVER_LIB, dlerror()); return -1; }
    *(void **)&p_connect = dlsym(lib, "iap2_connect");
    *(void **)&p_disconnect = dlsym(lib, "iap2_disconnect");
    *(void **)&p_artwork = dlsym(lib, "iap2_nowplay_getartwork");
    if (!p_connect || !p_disconnect || !p_artwork) {
        say("%s lacks the cover call", COVER_LIB);
        return -1;
    }
    return 0;
}

static void clean_up(void)
{
    unlink(COVER_DIR "/cp_cover_a.png");
    unlink(COVER_DIR "/cp_cover_b.png");
}

int main(int argc, char **argv)
{
    long owner = argc > 1 ? strtol(argv[1], NULL, 10) : 0;
    long last_id = -2, last_size = -2;
    int left = 0, empty = 0;
    struct timespec tick = { TICK_MS / 1000, (TICK_MS % 1000) * 1000000L };

    if (owner <= 1) { fprintf(stderr, "usage: carplay_cover <dio_manager pid>\n"); return 2; }
    signal(SIGTERM, on_signal);
    signal(SIGINT, on_signal);
    signal(SIGHUP, on_signal);
    if (load_library() != 0) return 1;
    /* Not a number an earlier run used: the jar compares the text. */
    g_count = (unsigned)getpid() * 1000u;
    clean_up();
    point_to(NULL);
    say("started for dio_manager %ld", owner);

    while (!g_stop && (kill((pid_t)owner, 0) == 0 || errno == EPERM)) {
        long id, size;

        now_playing(&id, &size);
        if (id != last_id || size != last_size) {
            last_id = id;
            last_size = size;
            left = TRIES;
        }
        empty = size > 0 ? 0 : empty + 1;
        if (empty == NONE_AFTER) no_cover("none announced");
        if (left > 0 && size > 0) {
            int len = 0;
            unsigned char *jpeg = get_jpeg(&len);
            left--;
            /* The number can change before the picture does: keep looking
             * while it is still the one shown. */
            if (jpeg) {
                uint32_t crc = crc_of(jpeg, (size_t)len);
                if (!g_shown || crc != g_crc) {
                    if (show(jpeg, len) == 0) {
                        g_shown = 1;
                        g_crc = crc;
                        if (len == size) left = 0;
                    } else {
                        left = 0;
                        no_cover("not usable");
                    }
                }
                free(jpeg);
            } else if (left == 0) {
                say("no picture from the driver for number %ld", id);
            }
        }
        nanosleep(&tick, NULL);
    }
    point_to(NULL);
    clean_up();
    return 0;
}
