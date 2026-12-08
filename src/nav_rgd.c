/*
 * nav_rgd.c -- Android Auto turn guidance for the Audi HUD and cluster.
 *
 * On Audi AU57x (K3663) the cockpit's own turn arrows, distance and the HUD
 * are driven from Java by a reader that polls /tmp/clustermap-rgd.state
 * (#179; coffee-coco's ClusterMapGfxKeep in #180, which fills it from
 * CarPlay's iAP2 route guidance). This fills the same file from Android
 * Auto, so the one Java bridge serves both phones (#215).
 *
 * Input: the NavigationStatus messages in their 1.2 form, as the receiver
 * gets them (nav_translate.c has already turned a 1.6+ phone's 0x8006/0x8007
 * into these):
 *
 *   0x8003 NavigationStatus         status=1 (0 unavailable, 1 active, 2 inactive, 3 rerouting)
 *   0x8004 NavigationNextTurnEvent  road=1 (string) turnSide=2 event=3
 *                                   image=4 turnNumber=5 turnAngle=6
 *   0x8005 NavigationNextTurnDistanceEvent  distanceMeters=1 timeToTurnSeconds=2
 *
 * Output: the reader's key=value lines, with iAP2's codes, so its
 * ManeuverMapper stays the one place that knows the Audi symbols:
 *
 *   seq, writer=android_auto, active, route_state (iAP2
 *   RouteGuidanceState: 0 no route, 1 route set, 5 rerouting; 2 would be
 *   "arrived"), maneuver_type (iAP2 ManeuverType, -1 = follow the road),
 *   turn_angle + angle_present (-180..180, right positive; 1000 when there
 *   is none), junction_type (1 roundabout, -1 not set), driving_side
 *   (0 right, 1 left, -1 not known), dist_m + dist_present, turn_road,
 *   and last end=<seq>.
 *
 * No source_name: the reader shows it as the street when there is no road
 * name. Android Auto has nothing for dest_dist_*, rem_*, step_dist_m,
 * current_road or exit_info, so they are left out and the reader uses its
 * defaults.
 *
 * On the units /tmp is /dev/shmem, which has no rename(), so the file is
 * rewritten in place, in one write(), as the CarPlay proxy does
 * (rgd_adapter.c). end=<seq> as the last line lets the reader drop a read
 * that caught a rewrite half done: empty, cut short, or old and new mixed.
 *
 * Plain C and POSIX file calls only, so tests/nav_rgd_test.c runs it on a host.
 */
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>
#include "nav_rgd.h"

/* ---- a bounded protobuf reader (as in nav_translate.c) ------------------ */
typedef struct { const unsigned char *p, *e; } pb;

static unsigned pb_var(pb *s)
{
    unsigned v = 0u;
    int sh = 0;
    while (s->p < s->e) {
        unsigned char b = *s->p++;
        if (sh <= 28) v |= (unsigned)(b & 0x7fu) << sh;
        if (!(b & 0x80u)) break;
        sh += 7;
    }
    return v;
}

static int pb_tag(pb *s, unsigned *f, unsigned *w)
{
    unsigned t;
    if (s->p >= s->e) return 0;
    t = pb_var(s);
    if (t == 0u) return 0;
    *f = t >> 3;
    *w = t & 7u;
    return 1;
}

static void pb_skip(pb *s, unsigned w)
{
    unsigned left = (unsigned)(s->e - s->p), n;
    if (w == 0u) { (void)pb_var(s); return; }
    if (w == 2u) { n = pb_var(s); left = (unsigned)(s->e - s->p); s->p += n < left ? n : left; return; }
    if (w == 5u) { s->p += left >= 4u ? 4u : left; return; }
    if (w == 1u) { s->p += left >= 8u ? 8u : left; return; }
    s->p = s->e;
}

/*
 * A string field as one value of a key=value line, cut to fit between whole
 * UTF-8 characters (as copy_text() in the CarPlay proxy's rgd_state.c):
 * '=' and control characters become spaces; a byte that doesn't start a whole,
 * valid character is dropped, so a broken name can't smuggle in a newline.
 */
static void pb_str(pb *s, char *dst, unsigned cap)
{
    unsigned n = pb_var(s), i = 0u, j = 0u;
    const unsigned char *p = s->p;
    if (n > (unsigned)(s->e - s->p)) n = (unsigned)(s->e - s->p);
    s->p += n;
    while (i < n && j + 1u < cap) {
        unsigned c = p[i], need, k;
        if (c < 0x80u) {
            dst[j++] = (char)((c < 0x20u || c == 0x7fu || c == '=') ? ' ' : c);
            ++i;
            continue;
        }
        need = c > 0xf4u ? 1u : c >= 0xf0u ? 4u : c >= 0xe0u ? 3u : c >= 0xc2u ? 2u : 1u;
        for (k = 1u; k < need && i + k < n; ++k)
            if ((p[i + k] & 0xc0u) != 0x80u) break;
        if (need == 1u || k < need) { ++i; continue; }
        /* Shaped right but not a character: overlong, a surrogate, past U+10FFFF. */
        if ((c == 0xe0u && p[i + 1u] < 0xa0u) || (c == 0xedu && p[i + 1u] > 0x9fu) ||
            (c == 0xf0u && p[i + 1u] < 0x90u) || (c == 0xf4u && p[i + 1u] > 0x8fu)) { ++i; continue; }
        if (j + need >= cap) break;
        memcpy(dst + j, p + i, need);
        j += need;
        i += need;
    }
    dst[j] = '\0';
}

/* ---- Android Auto 1.2 event -> iAP2 ManeuverType ------------------------ */

/* iAP2 ManeuverType values used here (ManeuverMapper's MT_*). */
enum {
    MT_LEFT_TURN = 1, MT_RIGHT_TURN = 2, MT_STRAIGHT_AHEAD = 3, MT_U_TURN = 4,
    MT_FOLLOW_ROAD = 5, MT_ENTER_ROUNDABOUT = 6, MT_EXIT_ROUNDABOUT = 7,
    MT_OFF_RAMP = 8, MT_ON_RAMP = 9, MT_START_ROUTE = 11,
    MT_ARRIVE_AT_DESTINATION = 12, MT_KEEP_LEFT = 13, MT_KEEP_RIGHT = 14,
    MT_ENTER_FERRY = 15, MT_HIGHWAY_OFF_RAMP_LEFT = 22,
    MT_HIGHWAY_OFF_RAMP_RIGHT = 23, MT_ARRIVE_DESTINATION_LEFT = 24,
    MT_ARRIVE_DESTINATION_RIGHT = 25, MT_ROUNDABOUT_EXIT_1 = 28,
    MT_ROUNDABOUT_EXIT_19 = 46, MT_SHARP_LEFT_TURN = 47,
    MT_SHARP_RIGHT_TURN = 48, MT_SLIGHT_LEFT_TURN = 49,
    MT_SLIGHT_RIGHT_TURN = 50, MT_CHANGE_HIGHWAY = 51,
    MT_CHANGE_HIGHWAY_LEFT = 52, MT_CHANGE_HIGHWAY_RIGHT = 53
};

#define SIDE_LEFT 1u
#define SIDE_RIGHT 2u

/* left / right / neither, picked by Android Auto's side */
static int by_side(unsigned side, int left, int right, int neither)
{
    return side == SIDE_LEFT ? left : side == SIDE_RIGHT ? right : neither;
}

int nav_rgd_maneuver(unsigned event, unsigned side, unsigned number,
                     unsigned aa_angle, int *angle_present, int *angle)
{
    *angle_present = 0;
    *angle = 0;
    switch (event) {
    case 1u:  return MT_START_ROUTE;                                   /* DEPART */
    case 2u:  return MT_FOLLOW_ROAD;                                   /* NAME_CHANGE */
    case 3u:  return by_side(side, MT_SLIGHT_LEFT_TURN, MT_SLIGHT_RIGHT_TURN, MT_STRAIGHT_AHEAD);
    case 4u:  return by_side(side, MT_LEFT_TURN, MT_RIGHT_TURN, MT_STRAIGHT_AHEAD);
    case 5u:  return by_side(side, MT_SHARP_LEFT_TURN, MT_SHARP_RIGHT_TURN, MT_STRAIGHT_AHEAD);
    case 6u:
        /* U_TURN: iAP2 has one U-turn; ManeuverMapper takes its side from the angle's sign. */
        if (side == SIDE_LEFT || side == SIDE_RIGHT) {
            *angle_present = 1;
            *angle = side == SIDE_LEFT ? -180 : 180;
        }
        return MT_U_TURN;
    case 7u:
        /* ON_RAMP: likewise, the mapper's rampGoesLeft() reads the sign. */
        if (side == SIDE_LEFT || side == SIDE_RIGHT) {
            *angle_present = 1;
            *angle = side == SIDE_LEFT ? -45 : 45;
        }
        return MT_ON_RAMP;
    case 8u:  return by_side(side, MT_HIGHWAY_OFF_RAMP_LEFT, MT_HIGHWAY_OFF_RAMP_RIGHT, MT_OFF_RAMP);
    case 9u:  return by_side(side, MT_KEEP_LEFT, MT_KEEP_RIGHT, MT_STRAIGHT_AHEAD);   /* FORK */
    case 10u: return by_side(side, MT_CHANGE_HIGHWAY_LEFT, MT_CHANGE_HIGHWAY_RIGHT, MT_CHANGE_HIGHWAY); /* MERGE */
    case 11u: return MT_ENTER_ROUNDABOUT;
    case 12u: return MT_EXIT_ROUNDABOUT;
    case 13u:
        /*
         * ROUNDABOUT_ENTER_AND_EXIT. Android Auto's angle is 1..360 between
         * the way in and the way out, measured with the traffic; iAP2's is
         * -180..180 from straight on, right positive. Counter-clockwise
         * (side right, driving on the right): 90 is the first right, so
         * 180 - angle. Clockwise (side left): angle - 180.
         */
        if (aa_angle >= 1u && aa_angle <= 360u) {
            *angle_present = 1;
            *angle = side == SIDE_LEFT ? (int)aa_angle - 180 : 180 - (int)aa_angle;
        }
        if (number >= 1u && number <= (unsigned)(MT_ROUNDABOUT_EXIT_19 - MT_ROUNDABOUT_EXIT_1 + 1))
            return MT_ROUNDABOUT_EXIT_1 + (int)number - 1;
        *angle_present = 0;
        *angle = 0;
        return MT_ENTER_ROUNDABOUT;
    case 14u: return MT_STRAIGHT_AHEAD;
    case 16u:                                                          /* FERRY_BOAT */
    case 17u: return MT_ENTER_FERRY;                                   /* FERRY_TRAIN */
    case 19u: return by_side(side, MT_ARRIVE_DESTINATION_LEFT, MT_ARRIVE_DESTINATION_RIGHT,
                             MT_ARRIVE_AT_DESTINATION);
    default:  return -1;
    }
}

/* ---- state -------------------------------------------------------------- */

void nav_rgd_reset(nav_rgd *s)
{
    memset(s, 0, sizeof *s);
    s->maneuver_type = -1;
    s->driving_side = -1;
}

/* No route: the turn and its distance go; the driving side stays (it is the country's). */
static void drop_route(nav_rgd *s)
{
    s->active = 0;
    s->route_state = 0;
    s->maneuver_type = -1;
    s->angle_present = 0;
    s->turn_angle = 0;
    s->dist_present = 0;
    s->dist_m = 0u;
    memset(s->road, 0, sizeof s->road);
}

static void route_on(nav_rgd *s)
{
    if (!s->active) {
        s->active = 1;
        s->route_state = 1;
    }
}

static void feed_status(nav_rgd *s, pb m)
{
    unsigned f, w, v;
    while (pb_tag(&m, &f, &w)) {
        if (f == 1u && w == 0u) {
            v = pb_var(&m);
            if (v == 1u || v == 3u) {
                s->active = 1;
                s->route_state = v == 3u ? 5 : 1;
            } else {
                drop_route(s);
            }
            return;
        }
        pb_skip(&m, w);
    }
}

static void feed_turn(nav_rgd *s, pb m)
{
    unsigned f, w, side = 3u, event = 0u, number = 0u, angle = 0u;
    char road[NAV_RGD_ROAD_MAX];
    int type, present, iap_angle;
    /* All of it: nav_rgd_feed compares whole states, bytes after the NUL included. */
    memset(road, 0, sizeof road);
    while (pb_tag(&m, &f, &w)) {
        if (f == 1u && w == 2u) pb_str(&m, road, sizeof road);
        else if (f == 2u && w == 0u) side = pb_var(&m);
        else if (f == 3u && w == 0u) event = pb_var(&m);
        else if (f == 5u && w == 0u) number = pb_var(&m);
        else if (f == 6u && w == 0u) angle = pb_var(&m);
        else pb_skip(&m, w);
    }
    type = nav_rgd_maneuver(event, side, number, angle, &present, &iap_angle);
    /* A roundabout's direction of travel gives away the driving side. */
    if (event == 13u && (side == SIDE_LEFT || side == SIDE_RIGHT))
        s->driving_side = side == SIDE_LEFT ? 1 : 0;
    /* A new manoeuvre (another road counts): the old one's distance no longer applies. */
    if (type != s->maneuver_type || present != s->angle_present ||
        (present && iap_angle != s->turn_angle) || strcmp(road, s->road) != 0) {
        s->dist_present = 0;
        s->dist_m = 0u;
    }
    s->maneuver_type = type;
    s->angle_present = present;
    s->turn_angle = present ? iap_angle : 0;
    memcpy(s->road, road, sizeof s->road);
    route_on(s);
}

static void feed_distance(nav_rgd *s, pb m)
{
    unsigned f, w, v;
    while (pb_tag(&m, &f, &w)) {
        if (f == 1u && w == 0u) {
            v = pb_var(&m);
            if (v <= 20000000u) {
                s->dist_m = v;
                s->dist_present = 1;
            }
        } else {
            pb_skip(&m, w);
        }
    }
}

int nav_rgd_feed(nav_rgd *s, const unsigned char *m, unsigned n)
{
    nav_rgd before;
    unsigned id;
    pb body;
    if (m == NULL || n < 2u) return -1;
    id = ((unsigned)m[0] << 8) | m[1];
    if (id != 0x8003u && id != 0x8004u && id != 0x8005u) return -1;
    body.p = m + 2;
    body.e = m + n;
    before = *s;
    if (id == 0x8003u) feed_status(s, body);
    else if (id == 0x8004u) feed_turn(s, body);
    else if (s->active) feed_distance(s, body);   /* a countdown with no route means nothing */
    s->seq = before.seq;
    if (memcmp(&before, s, sizeof before) == 0) return 0;
    ++s->seq;
    return 1;
}

/* ---- the file ----------------------------------------------------------- */

unsigned nav_rgd_format(const nav_rgd *s, char *buf, unsigned cap)
{
    int n;
    unsigned len = 0u;
#define PUT(...) do { \
        n = snprintf(buf + len, len < cap ? cap - len : 0u, __VA_ARGS__); \
        if (n > 0) len += (unsigned)n; \
    } while (0)
    int mt = s->maneuver_type;
    int roundabout = mt == MT_ENTER_ROUNDABOUT || mt == MT_EXIT_ROUNDABOUT ||
                     (mt >= MT_ROUNDABOUT_EXIT_1 && mt <= MT_ROUNDABOUT_EXIT_19);
    if (cap == 0u) buf = NULL;
    PUT("seq=%u\nwriter=android_auto\nactive=%d\nroute_state=%d\n",
        s->seq, s->active, s->route_state);
    if (s->active) {
        PUT("maneuver_type=%d\n", mt);
        PUT("turn_angle=%d\nangle_present=%d\n", s->angle_present ? s->turn_angle : 1000, s->angle_present);
        PUT("junction_type=%d\n", roundabout ? 1 : -1);
        PUT("driving_side=%d\n", s->driving_side);
        if (s->dist_present) PUT("dist_m=%u\n", s->dist_m);
        PUT("dist_present=%d\n", s->dist_present);
        if (s->road[0] != '\0') PUT("turn_road=%s\n", s->road);
    }
    PUT("end=%u\n", s->seq);   /* last: the reader's check that it read the whole file */
#undef PUT
    if (cap > 0u && len >= cap) buf[cap - 1u] = '\0';
    return len;
}

/*
 * open(O_TRUNC), one write(), close(), like the CarPlay proxy: /dev/shmem
 * has no rename(), and stdio could split the text over several writes.
 */
int nav_rgd_write(const char *path, const char *text, unsigned len)
{
    ssize_t w;
    int fd = open(path, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (fd < 0) return -1;
    do {
        w = write(fd, text, len);
    } while (w < 0 && errno == EINTR);
    return (close(fd) == 0 && w == (ssize_t)len) ? 0 : -1;
}

int nav_rgd_remove(const char *path)
{
    return (unlink(path) == 0 || errno == ENOENT) ? 0 : -1;
}
