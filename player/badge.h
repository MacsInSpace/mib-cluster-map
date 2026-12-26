/*
 * Speed badge over the phone's map.
 *
 * CLUSTERMAP_SPEED_BADGE=1 draws the car's speed over the map (where, by
 * cockpit: below), the number with the unit ("km/h" or "mph") small under
 * it, in one of two types (CLUSTERMAP_SPEED_BADGE_STYLE):
 *   1  the text alone, no background: on a dark map white with a soft dark
 *      shadow, on a light one dark grey with a soft light glow. The map's
 *      own brightness under the badge decides (badge_map_luma), not the
 *      car's day or night design: the phone picks its map's look itself;
 *   2  a white circle with the text in black, like a traffic sign.
 * Over the speed limit by more than CLUSTERMAP_SPEED_BADGE_OVER the text
 * turns CLUSTERMAP_SPEED_BADGE_OVER_COLOR (CLUSTERMAP_SPEED_BADGE_RED=0: never), with a
 * light glow instead of the shadow (type 1). The picture is wide enough for
 * three digits, so it keeps its place when the speed passes 99.
 *
 * Where the speed comes from: ClusterMapSpeed.jar's SpeedBadge (AU57x
 * K3663 and P3634 so far) writes BADGE_STATE, one line "<speed>
 * <unit> <limit> <night>", unit 1 km/h or 2 mph, limit 0 when none is known,
 * night 1 in the car's night design (not used here; older lines lack it): the
 * car's own speed where the car sends it, else the unit's navigation's, 0
 * when the car stands still. Written when it changes and every 2 s while a
 * speed is known; no file, or one older than BADGE_STALE_S, and there is no
 * badge.
 *
 * Like the splash (player/splash.h) it is drawn after the video in the same
 * frame, so OpenGL paths only: software decode, and the unit's decoder into
 * memory. Audi's hardware decoder drawing straight to the cockpit leaves
 * nothing to draw on, unless GAL_PLAYER_NVSS_DIRECT=0 has it decode into
 * memory as well (the green menu's badge switch sets that).
 *
 * Where it goes: cockpits differ, so the place comes from the window's size,
 * which tells the cockpit apart (kBadgePlaces); any other window gets the
 * top-right corner. The gap settings below win over both; a left gap wins
 * over a right one, a top gap over a bottom one.
 *
 * Placing it from the green menu (ClusterMap > ClusterMapSpeed): the
 * menu's scripts and the jar's knob mode (SpeedPlace) write the gaps and the
 * height to BADGE_PLACE, "<left> <right> <top> <bottom> <size>", -1 for no
 * gap, size 0 for the place's; read with the speed, it wins over the
 * settings until the next start, so the badge moves and grows as the knob
 * turns. The menu saves the same five as the settings. The
 * player writes where it drew the badge to BADGE_WHERE, "<window width>
 * <window height> <x> <y> <width> <height> <type>", for the knob's
 * limits and for the menu's record of the place.
 *
 * The picture is made here, not from art: the circle from its radii, the
 * text from a small stroke font, every edge smoothed over one pixel, the
 * shadow or glow from the distance to the strokes. It is made again only
 * when the number, unit, colour, type or design changes.
 *
 *   CLUSTERMAP_SPEED_BADGE_STYLE  1 text (default), 2 circle
 *   CLUSTERMAP_SPEED_BADGE_SIZE   height in window pixels, 0 = the place's
 *   CLUSTERMAP_SPEED_BADGE_LEFT   gap to the window's left edge, -1 = the place's
 *   CLUSTERMAP_SPEED_BADGE_RIGHT  gap to the window's right edge, -1 = the place's
 *   CLUSTERMAP_SPEED_BADGE_TOP    gap to the window's top edge, -1 = the place's
 *   CLUSTERMAP_SPEED_BADGE_BOTTOM gap to the window's bottom edge, -1 = the place's
 *   CLUSTERMAP_SPEED_BADGE_RED    1 (default) red over the limit, 0 never
 *   CLUSTERMAP_SPEED_BADGE_OVER   how far over the limit turns it, default 10
 *   CLUSTERMAP_SPEED_BADGE_OVER_COLOR  the text's colour then, RRGGBB, default CC0000
 */

/* g_badgeOn (CLUSTERMAP_SPEED_BADGE) is with the decoder's settings in
 * opengl_gpu.cc, which says when the direct decoder leaves no badge. */
static int g_badgeStyle = 1;              /* CLUSTERMAP_SPEED_BADGE_STYLE: 1 text, 2 circle */
static int g_badgeSize = 0;               /* CLUSTERMAP_SPEED_BADGE_SIZE, 0 = auto */
static int g_badgeLeft = -1;              /* CLUSTERMAP_SPEED_BADGE_LEFT, -1 = auto */
static int g_badgeRight = -1;             /* CLUSTERMAP_SPEED_BADGE_RIGHT, -1 = auto */
static int g_badgeTop = -1;               /* CLUSTERMAP_SPEED_BADGE_TOP, -1 = auto */
static int g_badgeBottom = -1;            /* CLUSTERMAP_SPEED_BADGE_BOTTOM, -1 = auto */
static bool g_badgeRed = true;            /* CLUSTERMAP_SPEED_BADGE_RED */
static int g_badgeOver = 10;              /* CLUSTERMAP_SPEED_BADGE_OVER */
static unsigned g_badgeOverColor = 0xCC0000u; /* CLUSTERMAP_SPEED_BADGE_OVER_COLOR */
static GLuint g_badgeTex = 0;
static bool g_badgeFailed = false;
/* The last place drawn, logged and written to BADGE_WHERE when it changes. */
static int g_badgeWhere[6] = { -1, -1, -1, -1, -1, -1 };
/* Gaps from BADGE_PLACE, which win over the settings while it is there. */
static bool g_badgeLive = false;
static int g_badgeLiveGap[4] = { -1, -1, -1, -1 };
static int g_badgeLiveSize = 0;

#define BADGE_STATE "/tmp/clustermap-speed.state"
#define BADGE_PLACE "/tmp/clustermap-speedbadge.place"
#define BADGE_WHERE "/tmp/clustermap-speedbadge.where"
#define BADGE_STALE_S 15                  /* SpeedBadge writes at least every 2 s */
#define BADGE_READ_US 250000ULL
/* Height limits, for the settings and the menu's knob alike (SpeedPlace has
 * the same): below 30 the unit cannot be read; at most 120 and a third of
 * the window, so the map stays the main thing. */
#define BADGE_MIN 30
#define BADGE_MAX 120
#define BADGE_WIDTH(h) ((h) * 3 / 2)      /* room for three digits */
#define BADGE_TEXT 1
#define BADGE_CIRCLE 2

/* Places by window size: the picture's centre from the left, and its top.
 * 800x298: the Audi MOST cockpit (A6/A7 C7.5). The speedometer covers the
 * window's left and lower part, so the badge sits top left, centred over the
 * traffic sign, between the cockpit's tab bar (down to 4) and the sign's box
 * (from 49). Measured on a photo of an A6 C7.5 against a badge drawn at
 * 60x40, 2026-12-21; the cockpit shows the window's pixels square. */
struct BadgePlace { int winW, winH, size, centre, top; };
static const BadgePlace kBadgePlaces[] = {
    { 800, 298, 44, 155, 5 },
};

/* What the texture was made for. */
struct BadgeShown { int speed, unit, size, style; bool over, light; };
static BadgeShown g_badgeShown = { -2, 0, 0, 0, false, false };
#define BADGE_NO_SPEED (-1)               /* a line not understood: "--" */
static bool g_badgeHave = false;          /* a fresh value is known */
static int g_badgeSpeed = 0, g_badgeUnit = 1, g_badgeLimit = 0;
static uint64_t g_badgeReadUs = 0;
/* The map under the badge: light above BADGE_LIGHT_LUMA, dark again below
 * BADGE_DARK_LUMA (0-255), read every BADGE_SAMPLE_US. */
#define BADGE_LIGHT_LUMA 150
#define BADGE_DARK_LUMA 110
#define BADGE_SAMPLE_US 500000ULL
static bool g_badgeLight = false;
static uint64_t g_badgeSampledUs = 0;

/* The stroke font: each glyph in a box 1.0 high, y down, with its own
 * width; the lowercase x-height starts at 0.38, a descender goes to 1.25.
 * Strokes are lines (x0,y0)-(x1,y1) or elliptic arcs (cx,cy,rx,ry from angle
 * a0 to a1 degrees, 0 = right, 90 = down). */
struct BadgeStroke { char kind; float a, b, c, d, e, f; };
#define BL(x0, y0, x1, y1) { 'l', x0, y0, x1, y1, 0, 0 }
#define BA(cx, cy, rx, ry, a0, a1) { 'a', cx, cy, rx, ry, a0, a1 }
#define BEND { 0, 0, 0, 0, 0, 0, 0 }
#define BADGE_STROKES 6
struct BadgeGlyph { char ch; float width; BadgeStroke s[BADGE_STROKES]; };
static const BadgeGlyph kBadgeFont[] = {
    { '0', 0.6f, { BA(0.30f, 0.50f, 0.23f, 0.42f, 0, 360), BEND } },
    { '1', 0.6f, { BL(0.34f, 0.08f, 0.34f, 0.92f), BL(0.34f, 0.08f, 0.14f, 0.25f), BEND } },
    { '2', 0.6f, { BA(0.30f, 0.31f, 0.22f, 0.23f, 195, 395), BL(0.48f, 0.44f, 0.07f, 0.92f),
                   BL(0.07f, 0.92f, 0.54f, 0.92f), BEND } },
    { '3', 0.6f, { BA(0.30f, 0.28f, 0.20f, 0.20f, 200, 450), BA(0.30f, 0.70f, 0.23f, 0.22f, 270, 520), BEND } },
    { '4', 0.6f, { BL(0.42f, 0.92f, 0.42f, 0.08f), BL(0.42f, 0.08f, 0.04f, 0.68f),
                   BL(0.04f, 0.68f, 0.56f, 0.68f), BEND } },
    { '5', 0.6f, { BL(0.52f, 0.08f, 0.13f, 0.08f), BL(0.13f, 0.08f, 0.09f, 0.47f),
                   BL(0.09f, 0.47f, 0.16f, 0.43f), BA(0.30f, 0.65f, 0.24f, 0.27f, 235, 520), BEND } },
    { '6', 0.6f, { BA(0.30f, 0.66f, 0.23f, 0.26f, 0, 360), BA(0.30f, 0.62f, 0.23f, 0.54f, 180, 290), BEND } },
    { '7', 0.6f, { BL(0.06f, 0.08f, 0.54f, 0.08f), BL(0.54f, 0.08f, 0.22f, 0.92f), BEND } },
    { '8', 0.6f, { BA(0.30f, 0.28f, 0.19f, 0.20f, 0, 360), BA(0.30f, 0.70f, 0.23f, 0.22f, 0, 360), BEND } },
    /* 9: the 6 turned half round */
    { '9', 0.6f, { BA(0.30f, 0.34f, 0.23f, 0.26f, 0, 360), BA(0.30f, 0.38f, 0.23f, 0.54f, 0, 110), BEND } },
    { 'k', 0.52f, { BL(0.08f, 0.0f, 0.08f, 1.0f), BL(0.46f, 0.38f, 0.08f, 0.76f),
                    BL(0.22f, 0.62f, 0.48f, 1.0f), BEND } },
    { 'm', 0.88f, { BL(0.06f, 0.38f, 0.06f, 1.0f), BA(0.25f, 0.58f, 0.19f, 0.20f, 180, 360),
                    BL(0.44f, 0.58f, 0.44f, 1.0f), BA(0.63f, 0.58f, 0.19f, 0.20f, 180, 360),
                    BL(0.82f, 0.58f, 0.82f, 1.0f), BEND } },
    { '/', 0.42f, { BL(0.38f, 0.0f, 0.04f, 1.0f), BEND } },
    { 'h', 0.56f, { BL(0.08f, 0.0f, 0.08f, 1.0f), BA(0.28f, 0.58f, 0.20f, 0.20f, 180, 360),
                    BL(0.48f, 0.58f, 0.48f, 1.0f), BEND } },
    { 'p', 0.58f, { BL(0.08f, 0.38f, 0.08f, 1.25f), BA(0.29f, 0.69f, 0.21f, 0.31f, 0, 360), BEND } },
    { '-', 0.42f, { BL(0.06f, 0.52f, 0.36f, 0.52f), BEND } },
};
#define BADGE_GAP 0.12f                   /* between glyphs, in box heights */

static const BadgeGlyph* badge_glyph(char ch) {
    for (size_t i = 0; i < sizeof(kBadgeFont) / sizeof(kBadgeFont[0]); ++i)
        if (kBadgeFont[i].ch == ch) return &kBadgeFont[i];
    return NULL;
}

/* Lines of the badge's text, in texture pixels, each with its own half
 * stroke width and a box around it to skip far pixels quickly. */
#define BADGE_SEGS 768
struct BadgeSeg { float x0, y0, x1, y1, half, minX, minY, maxX, maxY; };

static float g_badgeReach = 0.0f;         /* how far past a stroke the shadow goes */

static int badge_add(BadgeSeg* out, int n, float x0, float y0, float x1, float y1, float half) {
    if (n >= BADGE_SEGS) return n;
    BadgeSeg& s = out[n];
    s.x0 = x0; s.y0 = y0; s.x1 = x1; s.y1 = y1; s.half = half;
    float pad = half + 1.0f + g_badgeReach;
    s.minX = (x0 < x1 ? x0 : x1) - pad; s.maxX = (x0 > x1 ? x0 : x1) + pad;
    s.minY = (y0 < y1 ? y0 : y1) - pad; s.maxY = (y0 > y1 ? y0 : y1) + pad;
    return n + 1;
}

static float badge_text_width(const char* text, float h) {
    float w = 0.0f;
    for (int i = 0; text[i]; ++i) {
        const BadgeGlyph* g = badge_glyph(text[i]);
        w += (g ? g->width : 0.5f) + (i > 0 ? BADGE_GAP : 0.0f);
    }
    return w * h;
}

/* text centred on cx, glyph boxes from top to top + h. */
static int badge_text(BadgeSeg* out, int n, const char* text, float cx, float top, float h, float half) {
    float x = cx - badge_text_width(text, h) / 2.0f;
    for (int i = 0; text[i]; ++i) {
        const BadgeGlyph* g = badge_glyph(text[i]);
        if (!g) { x += (0.5f + BADGE_GAP) * h; continue; }
        for (int k = 0; k < BADGE_STROKES && g->s[k].kind; ++k) {
            const BadgeStroke& s = g->s[k];
            if (s.kind == 'l') {
                n = badge_add(out, n, x + s.a * h, top + s.b * h, x + s.c * h, top + s.d * h, half);
                continue;
            }
            const int steps = 24;
            float px = 0, py = 0;
            for (int j = 0; j <= steps; ++j) {
                float rad = (s.e + (s.f - s.e) * j / steps) * 3.14159265f / 180.0f;
                float ax = x + (s.a + s.c * cosf(rad)) * h;
                float ay = top + (s.b + s.d * sinf(rad)) * h;
                if (j > 0) n = badge_add(out, n, px, py, ax, ay, half);
                px = ax; py = ay;
            }
        }
        x += (g->width + BADGE_GAP) * h;
    }
    return n;
}

static float badge_seg_dist(const BadgeSeg& s, float x, float y) {
    float dx = s.x1 - s.x0, dy = s.y1 - s.y0;
    float len2 = dx * dx + dy * dy;
    float t = len2 > 0.0f ? ((x - s.x0) * dx + (y - s.y0) * dy) / len2 : 0.0f;
    t = t < 0.0f ? 0.0f : t > 1.0f ? 1.0f : t;
    float ex = x - (s.x0 + t * dx), ey = y - (s.y0 + t * dy);
    return sqrtf(ex * ex + ey * ey);
}

static float badge_clamp01(float v) { return v < 0.0f ? 0.0f : v > 1.0f ? 1.0f : v; }

static void badge_rgb(unsigned c, float* r, float* g, float* b) {
    *r = ((c >> 16) & 255) / 255.0f;
    *g = ((c >> 8) & 255) / 255.0f;
    *b = (c & 255) / 255.0f;
}

/* Renders the badge into a w x h texture: the speed, the unit under it,
 * as text with a shadow or glow (BADGE_TEXT) or in a white circle
 * (BADGE_CIRCLE); the text in the over-limit colour when over. */
static bool badge_render(int w, int h, int speed, int unit, bool over, int style, bool light) {
    unsigned char* px = (unsigned char*)malloc((size_t)w * h * 4);
    BadgeSeg* segs = (BadgeSeg*)malloc(sizeof(BadgeSeg) * BADGE_SEGS);
    if (!px || !segs) { free(px); free(segs); return false; }
    char num[8];
    if (speed == BADGE_NO_SPEED) snprintf(num, sizeof(num), "--");
    else snprintf(num, sizeof(num), "%d", speed < 0 ? 0 : speed > 999 ? 999 : speed);
    const char* unitText = unit == 2 ? "mph" : "km/h";
    const bool circle = style == BADGE_CIRCLE;
    const float cx = w / 2.0f, cy = h / 2.0f;
    const float rad = h / 2.0f - 0.5f;                  /* the circle */
    const float reach = circle ? 0.0f : h * 0.08f;      /* the shadow's width */

    /* Number over unit, the pair centred in the circle or from the top. */
    float dh, uh, gap, maxW;
    if (circle) {
        dh = h * 0.36f; uh = h * 0.15f; gap = h * 0.06f; maxW = rad * 2.0f * 0.78f;
    } else {
        dh = h * 0.56f; uh = h * 0.22f; gap = h * 0.07f; maxW = w - 2.0f * reach - 2.0f;
    }
    float nw = badge_text_width(num, dh);
    if (nw > maxW) dh *= maxW / nw;
    float uw = badge_text_width(unitText, uh);
    if (uw > maxW) uh *= maxW / uw;
    float numHalf = dh * (circle ? 0.08f : 0.085f);
    float unitHalf = uh * 0.075f;
    if (numHalf < 0.9f) numHalf = 0.9f;
    if (unitHalf < 0.7f) unitHalf = 0.7f;
    float top = circle ? cy - (dh + gap + uh) / 2.0f : h * 0.05f;
    g_badgeReach = reach;
    int n = badge_text(segs, 0, num, cx, top, dh, numHalf);
    n = badge_text(segs, n, unitText, cx, top + dh + gap, uh, unitHalf);
    g_badgeReach = 0.0f;

    /* Colours: ink, and what lies under it (circle) or around it (shadow). */
    float inkR, inkG, inkB, glowR, glowG, glowB, glowA;
    if (circle) {
        inkR = inkG = inkB = 0.0f;
        glowR = glowG = glowB = 1.0f; glowA = 0.0f;
    } else if (!light) {
        inkR = inkG = inkB = 1.0f;                       /* white, dark shadow */
        glowR = glowG = glowB = 0.0f; glowA = 0.75f;
    } else {
        inkR = inkG = inkB = 0x28 / 255.0f;              /* dark grey, light glow */
        glowR = glowG = glowB = 1.0f; glowA = 0.80f;
    }
    if (over) {
        badge_rgb(g_badgeOverColor, &inkR, &inkG, &inkB);
        /* red on a dark shadow looks grim: over the limit, a light glow */
        if (!circle) { glowR = glowG = glowB = 1.0f; glowA = 0.80f; }
    }
    const float rimR = 0x3C / 255.0f;                    /* the circle's thin grey edge */

    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            float fx = x + 0.5f, fy = y + 0.5f;
            /* e: distance from the nearest stroke's edge, negative inside. */
            float e = 1e9f;
            for (int i = 0; i < n; ++i) {
                const BadgeSeg& s = segs[i];
                if (fx < s.minX || fx > s.maxX || fy < s.minY || fy > s.maxY) continue;
                float d = badge_seg_dist(s, fx, fy) - s.half;
                if (d < e) e = d;
            }
            float ink = badge_clamp01(0.5f - e);
            float r, g, b, a;
            if (circle) {
                float dx = fx - cx, dy = fy - cy;
                float edge = sqrtf(dx * dx + dy * dy) - rad;
                float disc = badge_clamp01(0.5f - edge);
                float rim = badge_clamp01(edge + 1.6f);
                float br = 1.0f + (rimR - 1.0f) * rim;
                r = br + (inkR - br) * ink;
                g = br + (inkG - br) * ink;
                b = br + (inkB - br) * ink;
                a = disc;
            } else {
                float glow = e <= 0.0f ? 1.0f : badge_clamp01(1.0f - e / reach);
                glow *= glowA;                                   /* fading to its end */
                a = ink + (1.0f - ink) * glow;
                if (a > 0.0f) {
                    r = (inkR * ink + glowR * glow * (1.0f - ink)) / a;
                    g = (inkG * ink + glowG * glow * (1.0f - ink)) / a;
                    b = (inkB * ink + glowB * glow * (1.0f - ink)) / a;
                } else {
                    r = g = b = 0.0f;
                }
            }
            unsigned char* p = px + ((size_t)y * w + x) * 4;
            p[0] = (unsigned char)(badge_clamp01(r) * 255.0f + 0.5f);
            p[1] = (unsigned char)(badge_clamp01(g) * 255.0f + 0.5f);
            p[2] = (unsigned char)(badge_clamp01(b) * 255.0f + 0.5f);
            p[3] = (unsigned char)(badge_clamp01(a) * 255.0f + 0.5f);
        }
    }
    if (g_badgeTex) glDeleteTextures(1, &g_badgeTex);
    g_badgeTex = splash_texture(w, h, px);
    free(px);
    free(segs);
    return g_badgeTex != 0;
}

/* Reads BADGE_STATE at most every BADGE_READ_US; g_badgeHave says whether
 * it holds a fresh value. */
/* BADGE_PLACE: the green menu's gaps, while placing and until the next
 * start (the menu saves them as the settings too). */
static void badge_read_place() {
    FILE* f = fopen(BADGE_PLACE, "r");
    if (!f) {
        if (g_badgeLive) LOG("speed badge: placed by the settings again (%s gone)", BADGE_PLACE);
        g_badgeLive = false;
        return;
    }
    int g[4], size = 0;
    int got = fscanf(f, "%d %d %d %d %d", &g[0], &g[1], &g[2], &g[3], &size);
    fclose(f);
    if (got != 5) return;                 /* half written: keep the last */
    if (size != 0 && (size < BADGE_MIN || size > BADGE_MAX)) return;
    for (int i = 0; i < 4; ++i)
        if (g[i] < -1 || g[i] > 1920) return;
    if (!g_badgeLive) LOG("speed badge: placed from the green menu (%s)", BADGE_PLACE);
    g_badgeLive = true;
    memcpy(g_badgeLiveGap, g, sizeof(g));
    g_badgeLiveSize = size;
}

static void badge_read(uint64_t nowUs) {
    if (g_badgeReadUs != 0 && nowUs - g_badgeReadUs < BADGE_READ_US) return;
    g_badgeReadUs = nowUs;
    badge_read_place();
    bool had = g_badgeHave;
    g_badgeHave = false;
    struct stat st;
    if (stat(BADGE_STATE, &st) != 0) {
        if (had) LOG("speed badge: hidden, %s gone", BADGE_STATE);
        return;
    }
    long age = (long)(time(NULL) - st.st_mtime);
    if (age > BADGE_STALE_S) {
        if (had) LOG("speed badge: hidden, no speed for %ld s", age);
        return;
    }
    /* SpeedBadge writes the file in place where /tmp cannot rename (the
     * units' /dev/shmem), so a read can meet it half written: read again once,
     * then show "--" rather than a wrong number. */
    int speed = 0, unit = 0, limit = 0, night = 0, got = 0;   /* night: not used */
    for (int attempt = 0; attempt < 2; ++attempt) {
        FILE* f = fopen(BADGE_STATE, "r");
        if (!f) continue;
        night = 0;
        got = fscanf(f, "%d %d %d %d", &speed, &unit, &limit, &night);
        fclose(f);
        if (got >= 3 && speed >= 0 && (unit == 1 || unit == 2) && limit >= 0) break;
        got = 0;
    }
    if (got < 3) {
        static int s_badLine = 0;
        if (s_badLine++ < 3) LOGE("speed badge: %s not understood, showing --", BADGE_STATE);
        g_badgeSpeed = BADGE_NO_SPEED;
        g_badgeHave = true;
        return;
    }
    g_badgeSpeed = speed;
    g_badgeUnit = unit;
    g_badgeLimit = limit;
    g_badgeHave = true;
    if (!had) LOG("speed badge: speed %d %s, limit %d", speed, unit == 2 ? "mph" : "km/h", limit);
}

/* One CLUSTERMAP_SPEED_BADGE* line from gal_dualscreen.conf; false for any
 * other key. The player's start-up read and badge_conf_reload() share it. */
static bool badge_conf_key(const char* key, const char* val) {
    if (strncmp(key, "CLUSTERMAP_SPEED_BADGE", 22) != 0)
        return false;
    int v = atoi(val);
    if (strcmp(key, "CLUSTERMAP_SPEED_BADGE") == 0) {
        g_badgeOn = v == 1;                           /* 1: the speed badge over the map */
    } else if (strcmp(key, "CLUSTERMAP_SPEED_BADGE_STYLE") == 0) {
        if (v == BADGE_TEXT || v == BADGE_CIRCLE) g_badgeStyle = v;
    } else if (strcmp(key, "CLUSTERMAP_SPEED_BADGE_SIZE") == 0) {
        if (v == 0 || (v >= BADGE_MIN && v <= BADGE_MAX)) g_badgeSize = v;
    } else if (strcmp(key, "CLUSTERMAP_SPEED_BADGE_LEFT") == 0) {
        if (v >= -1 && v <= 1920) g_badgeLeft = v;
    } else if (strcmp(key, "CLUSTERMAP_SPEED_BADGE_RIGHT") == 0) {
        if (v >= -1 && v <= 1920) g_badgeRight = v;
    } else if (strcmp(key, "CLUSTERMAP_SPEED_BADGE_TOP") == 0) {
        if (v >= -1 && v <= 1080) g_badgeTop = v;
    } else if (strcmp(key, "CLUSTERMAP_SPEED_BADGE_BOTTOM") == 0) {
        if (v >= -1 && v <= 1080) g_badgeBottom = v;
    } else if (strcmp(key, "CLUSTERMAP_SPEED_BADGE_RED") == 0) {
        g_badgeRed = v != 0;                          /* 0: never red over the limit */
    } else if (strcmp(key, "CLUSTERMAP_SPEED_BADGE_OVER") == 0) {
        if (v >= 0 && v <= 100) g_badgeOver = v;
    } else if (strcmp(key, "CLUSTERMAP_SPEED_BADGE_OVER_COLOR") == 0) {
        const char* h = val[0] == '#' ? val + 1 : val; /* RRGGBB, with or without # */
        if (strlen(h) == 6 && strspn(h, "0123456789abcdefABCDEF") == 6)
            g_badgeOverColor = (unsigned)strtoul(h, NULL, 16);
    } else {
        return false;
    }
    return true;
}

/* The settings change from the green menu while a phone is connected: every
 * BADGE_CONF_US the config files' times and sizes are looked at, and when
 * they changed the CLUSTERMAP_SPEED_BADGE* lines are read again (a line taken
 * out goes back to its default) and the badge drawn anew. The files and their
 * order are the player's start-up read's (opengl_gpu.cc). The decoder's own
 * settings still count from the next phone connection. */
#define BADGE_CONF_US 1000000ULL
static const char* const kBadgeConfFiles[] = {
    "/fs/sdb0/gal_dualscreen.conf",
    "/fs/sda0/gal_dualscreen.conf",
    "/tmp/gal_dualscreen.conf",
    "/eso/lib/gal_dualscreen/gal_dualscreen.conf",
    "./gal_dualscreen.conf",
    NULL
};
static uint64_t g_badgeConfAtUs = 0, g_badgeConfSig = 0;

static uint64_t badge_conf_sig() {
    uint64_t sig = 0;
    for (int i = 0; kBadgeConfFiles[i]; ++i) {
        struct stat st;
        if (stat(kBadgeConfFiles[i], &st) == 0)
            sig = sig * 1000003ULL + (uint64_t)st.st_mtime * 131ULL + (uint64_t)st.st_size + (uint64_t)i;
    }
    return sig;
}

static void badge_conf_reload(uint64_t nowUs) {
    if (g_badgeConfAtUs && nowUs - g_badgeConfAtUs < BADGE_CONF_US)
        return;
    g_badgeConfAtUs = nowUs;
    uint64_t sig = badge_conf_sig();
    if (g_badgeConfSig == 0 || sig == g_badgeConfSig) {
        g_badgeConfSig = sig;                         /* the first look: as read at start */
        return;
    }
    g_badgeConfSig = sig;
    g_badgeOn = false; g_badgeStyle = BADGE_TEXT; g_badgeSize = 0;
    g_badgeLeft = g_badgeRight = g_badgeTop = g_badgeBottom = -1;
    g_badgeRed = true; g_badgeOver = 10; g_badgeOverColor = 0xCC0000u;
    for (int i = 0; kBadgeConfFiles[i]; ++i) {
        FILE* f = fopen(kBadgeConfFiles[i], "r");
        if (!f) continue;
        char line[256];
        while (fgets(line, sizeof(line), f)) {
            char* p = line;
            while (*p == ' ' || *p == '\t') p++;
            if (*p == '#') continue;
            char* eq = strchr(p, '=');
            if (!eq) continue;
            *eq = '\0';
            char* val = eq + 1;
            while (*val == ' ' || *val == '\t') val++;
            char* end = val + strlen(val) - 1;
            while (end >= val && (*end == '\r' || *end == '\n' || *end == ' ' || *end == '\t'))
                *end-- = '\0';
            badge_conf_key(p, val);
        }
        fclose(f);
    }
    g_badgeShown.speed = -2;                          /* drawn anew, placed anew */
    g_badgeWhere[0] = -1;
    LOG("speed badge: settings read again: %s, %s, red %s (over +%d)", g_badgeOn ? "on" : "off",
        g_badgeStyle == BADGE_CIRCLE ? "circle" : "text", g_badgeRed ? "on" : "off", g_badgeOver);
}

/* How bright the map is where the badge goes (0-255): the middle of a 3 x 3
 * grid of points in its box, read before the badge is drawn, so a road or a
 * label under one point does not decide it. */
static int badge_map_luma(int winW, int winH, int x, int y, int w, int h) {
    int v[9], n = 0;
    for (int j = 1; j <= 3; ++j) {
        for (int i = 1; i <= 3; ++i) {
            int px = x + w * i / 4, py = y + h * j / 4;
            if (px < 0 || px >= winW || py < 0 || py >= winH) continue;
            unsigned char p[4] = { 0, 0, 0, 0 };
            glReadPixels(px, winH - 1 - py, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, p);
            v[n++] = (p[0] * 299 + p[1] * 587 + p[2] * 114) / 1000;
        }
    }
    if (n == 0) return -1;
    for (int i = 1; i < n; ++i)
        for (int k = i; k > 0 && v[k - 1] > v[k]; --k) { int t = v[k]; v[k] = v[k - 1]; v[k - 1] = t; }
    return v[n / 2];
}

/* Render loop, after the video and the splash, before the swap. */
static void badge_draw(int winW, int winH, uint64_t nowUs) {
    if (!g_badgeOn || g_badgeFailed || splash_active()) return;
    badge_read(nowUs);
    if (!g_badgeHave) return;

    int size = winH * 15 / 100, centre = -1, left = -1, right = -1, top = -1;
    for (size_t i = 0; i < sizeof(kBadgePlaces) / sizeof(kBadgePlaces[0]); ++i) {
        if (kBadgePlaces[i].winW == winW && kBadgePlaces[i].winH == winH) {
            size = kBadgePlaces[i].size;
            centre = kBadgePlaces[i].centre;
            top = kBadgePlaces[i].top;
        }
    }
    int setSize = g_badgeLive ? g_badgeLiveSize : g_badgeSize;
    if (setSize > 0) size = setSize;
    if (size > BADGE_MAX) size = BADGE_MAX;
    if (size > winH / 3) size = winH / 3;
    if (BADGE_WIDTH(size) > winW) size = winW * 2 / 3;
    if (size < BADGE_MIN) size = BADGE_MIN;
    int width = BADGE_WIDTH(size);
    if (width > winW || size > winH) return;
    if (centre >= 0) left = centre - width / 2;
    int gL = g_badgeLeft, gR = g_badgeRight, gT = g_badgeTop, gB = g_badgeBottom;
    if (g_badgeLive) {
        gL = g_badgeLiveGap[0]; gR = g_badgeLiveGap[1]; gT = g_badgeLiveGap[2]; gB = g_badgeLiveGap[3];
    }
    if (gL >= 0) {
        left = gL;
    } else if (gR >= 0) {
        left = -1;
        right = gR;
    }
    if (left < 0 && right < 0) right = size / 3;
    int x = left >= 0 ? left : winW - right - width;
    int y = gT >= 0 ? gT : gB >= 0 ? winH - gB - size : top >= 0 ? top : size / 3;
    /* Whatever the gaps say, the whole picture stays inside the window. */
    if (x > winW - width) x = winW - width;
    if (x < 0) x = 0;
    if (y > winH - size) y = winH - size;
    if (y < 0) y = 0;
    top = y;

    if (g_badgeSampledUs == 0 || nowUs - g_badgeSampledUs >= BADGE_SAMPLE_US) {
        g_badgeSampledUs = nowUs;
        int luma = badge_map_luma(winW, winH, x, top, width, size);
        bool light = luma < 0 ? g_badgeLight
                   : g_badgeLight ? luma > BADGE_DARK_LUMA : luma > BADGE_LIGHT_LUMA;
        if (light != g_badgeLight)
            LOG("speed badge: %s map under it (brightness %d)", light ? "light" : "dark", luma);
        g_badgeLight = light;
    }

    bool over = g_badgeRed && g_badgeLimit > 0 && g_badgeSpeed > g_badgeLimit + g_badgeOver;
    if (!g_badgeTex || g_badgeShown.speed != g_badgeSpeed || g_badgeShown.unit != g_badgeUnit ||
        g_badgeShown.size != size || g_badgeShown.over != over || g_badgeShown.style != g_badgeStyle ||
        g_badgeShown.light != g_badgeLight) {
        if (!overlay_program() ||
            !badge_render(width, size, g_badgeSpeed, g_badgeUnit, over, g_badgeStyle, g_badgeLight)) {
            LOGE("speed badge: could not be drawn; off");
            g_badgeFailed = true;
            return;
        }
        if (g_badgeTex && g_badgeShown.speed != -2 && g_badgeShown.over != over)
            LOG("speed badge: %s (speed %d, limit %d, red above limit + %d)",
                over ? "over the limit" : "back within the limit", g_badgeSpeed, g_badgeLimit, g_badgeOver);
        g_badgeShown.speed = g_badgeSpeed;
        g_badgeShown.unit = g_badgeUnit;
        g_badgeShown.size = size;
        g_badgeShown.over = over;
        g_badgeShown.style = g_badgeStyle;
        g_badgeShown.light = g_badgeLight;
    }
    if (g_badgeWhere[0] != winW || g_badgeWhere[1] != winH || g_badgeWhere[2] != x || g_badgeWhere[3] != top ||
        g_badgeWhere[4] != size || g_badgeWhere[5] != g_badgeStyle) {
        g_badgeWhere[0] = winW; g_badgeWhere[1] = winH; g_badgeWhere[2] = x;
        g_badgeWhere[3] = top; g_badgeWhere[4] = size; g_badgeWhere[5] = g_badgeStyle;
        LOG("speed badge: %s, %dx%d px, %d from the left, %d from the right, %d from the top and %d from the "
            "bottom of a %dx%d window", g_badgeStyle == BADGE_CIRCLE ? "circle" : "text", width, size,
            x, winW - x - width, top, winH - top - size, winW, winH);
        FILE* f = fopen(BADGE_WHERE, "w");   /* written in place: /tmp cannot rename on the units */
        if (f) {
            fprintf(f, "%d %d %d %d %d %d %d\n", winW, winH, x, top, width, size, g_badgeStyle);
            fclose(f);
        }
    }
    float x0 = (float)x, y0 = (float)top;
    glUseProgram(g_splashProg);
    glActiveTexture(GL_TEXTURE3);
    glUniform1i(g_splashTexLoc, 3);
    glEnable(GL_BLEND);
    glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
    glEnableVertexAttribArray(g_splashPos);
    glEnableVertexAttribArray(g_splashUv);
    splash_quad(x0, y0, x0 + width, y0 + size, winW, winH, g_badgeTex, 1, 1, 1, 1);
    glDisableVertexAttribArray(g_splashPos);
    glDisableVertexAttribArray(g_splashUv);
    glDisable(GL_BLEND);
    glActiveTexture(GL_TEXTURE0);
}
