/*
 * The speed badge's player side (player/badge.h) on a host, with the few GL
 * and splash calls it makes replaced by stand-ins:
 *  - the state line SpeedBadge writes: speed, unit, limit, night; a line not
 *    understood shows "--"; no file, or an old one, no badge;
 *  - red: only above the limit plus CLUSTERMAP_SPEED_BADGE_OVER, only with
 *    a limit, never with CLUSTERMAP_SPEED_BADGE_RED=0, in the set colour;
 *  - the settings: each CLUSTERMAP_SPEED_BADGE* key within its range, and
 *    read again when a config file changes, other lines left alone;
 *  - the place on the A6/A7 C7.5 cockpit (800x298) and its gaps.
 *
 * It writes /tmp/clustermap-speed.state, .place and .where (the paths the
 * badge reads) and ./gal_dualscreen.conf, in a folder of its own.
 */
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>
#include <utime.h>

typedef unsigned int GLuint;
typedef int GLint;
#define GL_BLEND 0x0BE2
#define GL_SRC_ALPHA 0x0302
#define GL_ONE_MINUS_SRC_ALPHA 0x0303
#define GL_TEXTURE0 0x84C0
#define GL_TEXTURE3 0x84C3
static void glActiveTexture(int) {}
static void glBlendFunc(int, int) {}
static void glDeleteTextures(int, const GLuint*) {}
static void glDisable(int) {}
static void glEnable(int) {}
static void glDisableVertexAttribArray(GLint) {}
static void glEnableVertexAttribArray(GLint) {}
static void glUniform1i(GLint, int) {}
static void glUseProgram(GLuint) {}
#define GL_RGBA 0x1908
#define GL_UNSIGNED_BYTE 0x1401
/* The map under the badge, as the test sets it: grey of this brightness. */
static int g_mapLuma = 30;
static void glReadPixels(int, int, int, int, int, int, void* out) {
    unsigned char* p = (unsigned char*)out;
    p[0] = p[1] = p[2] = (unsigned char)g_mapLuma; p[3] = 255;
}

#define LOG(...) (printf("      log: " __VA_ARGS__), printf("\n"))
#define LOGE LOG

static GLuint g_splashProg = 1;
static GLint g_splashTexLoc = 0, g_splashPos = 0, g_splashUv = 1;
static bool splash_active() { return false; }
static bool overlay_program() { return true; }
static void splash_quad(float, float, float, float, int, int, GLuint, float, float, float, float) {}

/* The badge's picture as last made, to look at its colours. */
static int g_pw, g_ph;
static unsigned char* g_px;
static GLuint g_nextTex = 10;
static GLuint splash_texture(int w, int h, const unsigned char* px) {
    free(g_px);
    g_px = (unsigned char*)malloc((size_t)w * h * 4);
    memcpy(g_px, px, (size_t)w * h * 4);
    g_pw = w;
    g_ph = h;
    return g_nextTex++;
}

static bool g_badgeOn = true;
#include "../player/badge.h"

static int fails;
static void check(const char* what, long got, long want) {
    if (got == want) {
        printf("ok    %s\n", what);
    } else {
        printf("FAIL  %s: got %ld, want %ld\n", what, got, want);
        fails++;
    }
}

static void state(const char* line) {
    FILE* f = fopen(BADGE_STATE, "w");
    fputs(line, f);
    fclose(f);
}

static uint64_t g_now = 1000000000ULL;
/* One frame of the 800x298 cockpit, a read's worth of time later. */
static void frame() {
    g_now += BADGE_READ_US;
    badge_draw(800, 298, g_now);
}

/* Pixels in the picture of about this colour (opaque enough to be text). */
static long count_colour(unsigned rgb) {
    long n = 0;
    int r = (rgb >> 16) & 0xff, g = (rgb >> 8) & 0xff, b = rgb & 0xff;
    for (int i = 0; g_px && i < g_pw * g_ph; i++) {
        const unsigned char* p = g_px + i * 4;
        if (p[3] > 200 && abs(p[0] - r) < 24 && abs(p[1] - g) < 24 && abs(p[2] - b) < 24) n++;
    }
    return n;
}

int main() {
    unlink(BADGE_PLACE);
    unlink(BADGE_WHERE);

    /* The state line. */
    state("57 1 50 0\n");
    frame();
    check("speed read", g_badgeSpeed, 57);
    check("limit read", g_badgeLimit, 50);
    check("unit read", g_badgeUnit, 1);
    check("drawn", g_badgeShown.speed, 57);
    state("57 1 50 1\n");
    frame();
    check("a line with night 1 reads the same", g_badgeSpeed, 57);
    state("58 1 50\n");
    frame();
    check("an older line without night is read", g_badgeSpeed, 58);
    state("garbage\n");
    frame();
    check("a line not understood shows --", g_badgeSpeed, BADGE_NO_SPEED);
    state("80 3 50 0\n");
    frame();
    check("a unit not known shows --", g_badgeSpeed, BADGE_NO_SPEED);
    unlink(BADGE_STATE);
    frame();
    check("no file: no badge", g_badgeHave, 0);
    state("57 1 50 0\n");
    struct utimbuf old = { time(NULL) - BADGE_STALE_S - 5, time(NULL) - BADGE_STALE_S - 5 };
    utime(BADGE_STATE, &old);
    frame();
    check("an old file: no badge", g_badgeHave, 0);

    /* Red over the limit plus OVER (10). */
    state("60 1 50 0\n");
    frame();
    check("60 in a 50: not red (within +10)", g_badgeShown.over, 0);
    check("60 in a 50: no red pixels", count_colour(0xCC0000u) > 0, 0);
    state("61 1 50 0\n");
    frame();
    check("61 in a 50: red", g_badgeShown.over, 1);
    check("61 in a 50: red pixels", count_colour(0xCC0000u) > 0, 1);
    state("150 1 0 0\n");
    frame();
    check("no limit known: never red", g_badgeShown.over, 0);
    state("45 2 30 0\n");
    frame();
    check("mph: 45 in a 30 is red", g_badgeShown.over, 1);
    g_badgeRed = false;
    state("90 1 50 0\n");
    frame();
    check("CLUSTERMAP_SPEED_BADGE_RED=0: never red", g_badgeShown.over, 0);
    g_badgeRed = true;
    g_badgeOverColor = 0xFF8800u;
    g_badgeShown.speed = -2; /* as a settings change does */
    frame();
    check("a set colour is used", count_colour(0xFF8800u) > 0, 1);
    g_badgeOverColor = 0xCC0000u;

    /* The settings, each within its range. */
    struct { const char *key, *val; int* where; int want; } keys[] = {
        { "CLUSTERMAP_SPEED_BADGE_STYLE", "2", &g_badgeStyle, 2 },
        { "CLUSTERMAP_SPEED_BADGE_STYLE", "7", &g_badgeStyle, 2 },
        { "CLUSTERMAP_SPEED_BADGE_SIZE", "60", &g_badgeSize, 60 },
        { "CLUSTERMAP_SPEED_BADGE_SIZE", "20", &g_badgeSize, 60 },
        { "CLUSTERMAP_SPEED_BADGE_SIZE", "121", &g_badgeSize, 60 },
        { "CLUSTERMAP_SPEED_BADGE_LEFT", "80", &g_badgeLeft, 80 },
        { "CLUSTERMAP_SPEED_BADGE_LEFT", "-2", &g_badgeLeft, 80 },
        { "CLUSTERMAP_SPEED_BADGE_OVER", "5", &g_badgeOver, 5 },
        { "CLUSTERMAP_SPEED_BADGE_OVER", "101", &g_badgeOver, 5 },
    };
    for (size_t i = 0; i < sizeof(keys) / sizeof(keys[0]); i++) {
        char what[96];
        badge_conf_key(keys[i].key, keys[i].val);
        snprintf(what, sizeof(what), "%s=%s", keys[i].key + 23, keys[i].val);
        check(what, *keys[i].where, keys[i].want);
    }
    badge_conf_key("CLUSTERMAP_SPEED_BADGE_OVER_COLOR", "#00ff00");
    check("OVER_COLOR with #", (long)g_badgeOverColor, 0x00FF00L);
    badge_conf_key("CLUSTERMAP_SPEED_BADGE_OVER_COLOR", "red");
    check("OVER_COLOR not RRGGBB: kept", (long)g_badgeOverColor, 0x00FF00L);
    check("another key is not the badge's", badge_conf_key("CLUSTERMAP_SPLASH", "1"), 0);

    /* Read again when a config file changes (./gal_dualscreen.conf is one of them). */
    FILE* c = fopen("gal_dualscreen.conf", "w");
    fputs("CLUSTERMAP_SPEED_BADGE=1\n", c);
    fclose(c);
    g_now += BADGE_CONF_US;
    badge_conf_reload(g_now);                      /* the first look: as read at start */
    c = fopen("gal_dualscreen.conf", "w");
    fputs("# a comment\nCLUSTERMAP_SPEED_BADGE=1\nCLUSTERMAP_SPEED_BADGE_RED=0\n  CLUSTERMAP_SPEED_BADGE_OVER=20\r\nGAL_OTHER=3\n", c);
    fclose(c);
    g_now += BADGE_CONF_US;
    badge_conf_reload(g_now);
    check("read again: on", g_badgeOn, 1);
    check("read again: red off", g_badgeRed, 0);
    check("read again: over 20", g_badgeOver, 20);
    check("read again: a line taken out goes back (style)", g_badgeStyle, BADGE_TEXT);
    check("read again: a line taken out goes back (size)", g_badgeSize, 0);
    check("read again: drawn anew", g_badgeShown.speed, -2);
    c = fopen("gal_dualscreen.conf", "w");
    fputs("CLUSTERMAP_SPEED_BADGE=0\n", c);
    fclose(c);
    g_now += BADGE_CONF_US;
    badge_conf_reload(g_now);
    check("read again: off", g_badgeOn, 0);
    unlink("gal_dualscreen.conf");
    g_badgeOn = true;
    g_badgeRed = true;
    g_badgeOver = 10;

    /* The place: over the cockpit's sign on 800x298, else the gaps. */
    state("57 1 50 0\n");
    frame();
    check("800x298: 44 high", g_badgeWhere[4], 44);
    check("800x298: centred at 155", g_badgeWhere[2] + BADGE_WIDTH(44) / 2, 155);
    check("800x298: 5 from the top", g_badgeWhere[3], 5);
    g_badgeLeft = 10;
    g_badgeTop = 200;
    frame();
    check("a left gap", g_badgeWhere[2], 10);
    check("a top gap kept inside the window", g_badgeWhere[3], 200);
    g_badgeTop = 290;
    frame();
    check("a top gap past the window: inside it", g_badgeWhere[3], 298 - 44);
    g_badgeLeft = g_badgeTop = -1;

    /* The look follows the map under the badge, not the car's design. */
    state("57 1 50 1\n");
    g_mapLuma = 30;
    frame(); frame();
    check("a dark map: white", count_colour(0xFFFFFF) > 0, 1);
    check("a dark map: no dark grey text", count_colour(0x282828) > 0, 0);
    g_mapLuma = 200;
    frame(); frame();
    check("a light map: dark grey", count_colour(0x282828) > 0, 1);
    check("a light map, whatever the car says (night 1)", g_badgeLight, 1);
    g_mapLuma = 130;
    frame(); frame();
    check("in between (130): stays light", g_badgeLight, 1);
    g_mapLuma = 100;
    frame(); frame();
    check("dark again below 110: white", count_colour(0xFFFFFF) > 0, 1);
    g_mapLuma = 30;

    unlink(BADGE_STATE);
    unlink(BADGE_WHERE);
    free(g_px);
    if (fails) {
        printf("%d failed\n", fails);
        return 1;
    }
    printf("SPEED_BADGE_TEST_OK\n");
    return 0;
}
