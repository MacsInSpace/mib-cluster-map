/* Host test for src/nav_rgd.c: cc -I src tests/nav_rgd_test.c src/nav_rgd.c -o /tmp/rgdtest && /tmp/rgdtest */
#define _POSIX_C_SOURCE 200809L
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include "nav_rgd.h"

static int failures;

static void check(int ok, const char *name)
{
    printf("%s %s\n", ok ? "PASS" : "FAIL", name);
    if (!ok) ++failures;
}

/* The state file as text, for comparing with what the reader expects. */
static const char *render(const nav_rgd *s)
{
    static char buf[2048];
    unsigned n = nav_rgd_format(s, buf, sizeof buf);
    buf[n < sizeof buf ? n : sizeof buf - 1u] = '\0';
    return buf;
}

static void expect_text(const char *name, const nav_rgd *s, const char *want)
{
    const char *got = render(s);
    int ok = strcmp(got, want) == 0;
    check(ok, name);
    if (!ok) printf("--- want\n%s--- got\n%s---\n", want, got);
}

static void expect_maneuver(unsigned event, unsigned side, unsigned number, unsigned angle,
                            int want_type, int want_angle_present, int want_angle)
{
    char name[96];
    int angle_out = 12345, present = -1;
    int type = nav_rgd_maneuver(event, side, number, angle, &present, &angle_out);
    int ok = type == want_type && present == want_angle_present &&
             (!want_angle_present || angle_out == want_angle);
    snprintf(name, sizeof name, "event %u side %u exit %u angle %u -> type %d angle %d",
             event, side, number, angle, want_type, want_angle_present ? want_angle : 1000);
    check(ok, name);
    if (!ok) printf("    got type %d present %d angle %d\n", type, present, angle_out);
}

/* A 0x8004 next-turn message with this road, side 2 (right), event 4 (turn). */
static unsigned turn_with_road(unsigned char *m, const unsigned char *road, unsigned n)
{
    unsigned k = 0u;
    m[k++] = 0x80; m[k++] = 0x04; m[k++] = 0x0a;
    if (n >= 128u) { m[k++] = (unsigned char)(0x80u | (n & 0x7fu)); m[k++] = (unsigned char)(n >> 7); }
    else m[k++] = (unsigned char)n;
    memcpy(m + k, road, n);
    k += n;
    m[k++] = 0x10; m[k++] = 0x02; m[k++] = 0x18; m[k++] = 0x04;
    return k;
}

/* Whole UTF-8 characters only (no cut sequence), and nothing that breaks a key=value line. */
static int clean_utf8(const char *s)
{
    const unsigned char *p = (const unsigned char *)s;
    while (*p) {
        unsigned need = 0u, i;
        if (*p < 0x80u) {
            if (*p < 0x20u || *p == 0x7fu || *p == '=') return 0;
            ++p;
            continue;
        }
        if (*p >= 0xf0u && *p <= 0xf4u) need = 3u;
        else if (*p >= 0xe0u) need = 2u;
        else if (*p >= 0xc2u) need = 1u;
        else return 0;
        for (i = 1u; i <= need; ++i)
            if ((p[i] & 0xc0u) != 0x80u) return 0;
        if ((p[0] == 0xe0u && p[1] < 0xa0u) || (p[0] == 0xedu && p[1] > 0x9fu) ||
            (p[0] == 0xf0u && p[1] < 0x90u) || (p[0] == 0xf4u && p[1] > 0x8fu))
            return 0;   /* overlong, surrogate, past U+10FFFF */
        p += need + 1u;
    }
    return 1;
}

/* One key's value as GfxKeep's parseStrProp() finds it: the first line starting "key=". */
static int prop(const char *t, unsigned len, const char *key, char *out, unsigned cap)
{
    unsigned klen = (unsigned)strlen(key), start = 0u;
    while (start < len) {
        unsigned end = start;
        while (end < len && t[end] != '\n') ++end;
        if (end - start > klen && memcmp(t + start, key, klen) == 0 && t[start + klen] == '=') {
            unsigned n = end - start - klen - 1u;
            if (n >= cap) n = cap - 1u;
            memcpy(out, t + start + klen + 1u, n);
            out[n] = '\0';
            return 1;
        }
        start = end + 1u;
    }
    return 0;
}

/* The torn-read check proposed for both writers' reader (#215): take the read
 * only if its last line is end=<seq>, with the seq= line's number. (The last
 * line, not the first end= found: a short file's whole text followed by an
 * older, longer file's tail would pass that.) */
static int accepts(const char *t, unsigned len)
{
    char seq[24], end[24];
    unsigned last;
    if (len == 0u || t[len - 1u] != '\n') return 0;
    last = len - 1u;
    while (last > 0u && t[last - 1u] != '\n') --last;
    if (!prop(t, len, "seq", seq, sizeof seq) || !prop(t + last, len - last, "end", end, sizeof end)) return 0;
    return seq[0] != '\0' && strcmp(seq, end) == 0;
}

/* What a reader sees when the file is rewritten between two read()s:
 * the first k bytes of a, then b from byte k on. */
static unsigned splice(char *out, const char *a, unsigned alen, const char *b, unsigned blen, unsigned k)
{
    unsigned n = 0u;
    memcpy(out, a, k < alen ? k : alen);
    n = k < alen ? k : alen;
    if (k < blen) { memcpy(out + n, b + k, blen - k); n += blen - k; }
    return n;
}

int main(void)
{
    nav_rgd s;

    /* ---- Android Auto's 1.2 events onto iAP2 ManeuverType ------------------ */
    expect_maneuver(4, 1, 0, 0, 1, 0, 0);    /* TURN left -> LEFT_TURN */
    expect_maneuver(4, 2, 0, 0, 2, 0, 0);    /* TURN right -> RIGHT_TURN */
    expect_maneuver(3, 1, 0, 0, 49, 0, 0);   /* SLIGHT_TURN left */
    expect_maneuver(3, 2, 0, 0, 50, 0, 0);
    expect_maneuver(5, 1, 0, 0, 47, 0, 0);   /* SHARP_TURN left */
    expect_maneuver(5, 2, 0, 0, 48, 0, 0);
    expect_maneuver(14, 3, 0, 0, 3, 0, 0);   /* STRAIGHT -> STRAIGHT_AHEAD */
    expect_maneuver(2, 3, 0, 0, 5, 0, 0);    /* NAME_CHANGE -> FOLLOW_ROAD */
    expect_maneuver(1, 3, 0, 0, 11, 0, 0);   /* DEPART -> START_ROUTE */
    expect_maneuver(6, 1, 0, 0, 4, 1, -180); /* U_TURN left: the angle carries the side */
    expect_maneuver(6, 2, 0, 0, 4, 1, 180);
    expect_maneuver(7, 1, 0, 0, 9, 1, -45);  /* ON_RAMP left */
    expect_maneuver(7, 2, 0, 0, 9, 1, 45);
    expect_maneuver(8, 1, 0, 0, 22, 0, 0);   /* OFF_RAMP left -> HIGHWAY_OFF_RAMP_LEFT */
    expect_maneuver(8, 2, 0, 0, 23, 0, 0);
    expect_maneuver(8, 3, 0, 0, 8, 0, 0);    /* OFF_RAMP, side unknown */
    expect_maneuver(9, 1, 0, 0, 13, 0, 0);   /* FORK left -> KEEP_LEFT */
    expect_maneuver(9, 2, 0, 0, 14, 0, 0);
    expect_maneuver(10, 1, 0, 0, 52, 0, 0);  /* MERGE left -> CHANGE_HIGHWAY_LEFT */
    expect_maneuver(10, 2, 0, 0, 53, 0, 0);
    expect_maneuver(10, 3, 0, 0, 51, 0, 0);
    expect_maneuver(11, 2, 0, 0, 6, 0, 0);   /* ROUNDABOUT_ENTER */
    expect_maneuver(12, 2, 0, 0, 7, 0, 0);   /* ROUNDABOUT_EXIT */
    expect_maneuver(16, 3, 0, 0, 15, 0, 0);  /* FERRY_BOAT -> ENTER_FERRY */
    expect_maneuver(17, 3, 0, 0, 15, 0, 0);  /* FERRY_TRAIN */
    expect_maneuver(19, 3, 0, 0, 12, 0, 0);  /* DESTINATION */
    expect_maneuver(19, 1, 0, 0, 24, 0, 0);  /* DESTINATION on the left */
    expect_maneuver(19, 2, 0, 0, 25, 0, 0);
    expect_maneuver(0, 3, 0, 0, -1, 0, 0);   /* UNKNOWN: no manoeuvre */
    expect_maneuver(42, 3, 0, 0, -1, 0, 0);  /* not an event */
    /* Roundabouts: exit n -> ROUNDABOUT_EXIT_n (28 + n - 1). Android Auto's
     * angle runs 1..360 with the traffic; iAP2's is -180..180, right positive.
     * Counter-clockwise (side 2, driving on the right): 90 is the right turn. */
    expect_maneuver(13, 2, 1, 90, 28, 1, 90);
    expect_maneuver(13, 2, 2, 180, 29, 1, 0);
    expect_maneuver(13, 2, 2, 270, 29, 1, -90);
    expect_maneuver(13, 2, 4, 360, 31, 1, -180);
    /* Clockwise (side 1, driving on the left): 90 is the left turn. */
    expect_maneuver(13, 1, 1, 90, 28, 1, -90);
    expect_maneuver(13, 1, 3, 270, 30, 1, 90);
    expect_maneuver(13, 2, 19, 0, 46, 0, 0);  /* last exit iAP2 has, no angle */
    expect_maneuver(13, 2, 20, 0, 6, 0, 0);   /* beyond it: just "enter" */
    expect_maneuver(13, 2, 0, 0, 6, 0, 0);    /* no exit number */

    /* ---- messages to state file ----------------------------------------- */
    nav_rgd_reset(&s);
    expect_text("fresh state is inactive", &s,
                "seq=0\nwriter=android_auto\nactive=0\nroute_state=0\nend=0\n");

    {
        /* 0x8004 { road "Main St", turnSide 2, event 4 } */
        static const unsigned char turn[] = {
            0x80, 0x04, 0x0a, 0x07, 'M','a','i','n',' ','S','t', 0x10, 0x02, 0x18, 0x04,
        };
        /* 0x8005 { distanceMeters 450, timeToTurnSeconds 30 } */
        static const unsigned char dist[] = { 0x80, 0x05, 0x08, 0xc2, 0x03, 0x10, 0x1e };
        static const unsigned char dist2[] = { 0x80, 0x05, 0x08, 0x96, 0x01, 0x10, 0x0a };
        static const unsigned char active[] = { 0x80, 0x03, 0x08, 0x01 };
        static const unsigned char inactive[] = { 0x80, 0x03, 0x08, 0x02 };
        static const unsigned char unavailable[] = { 0x80, 0x03, 0x08, 0x00 };
        static const unsigned char rerouting[] = { 0x80, 0x03, 0x08, 0x03 };

        check(nav_rgd_feed(&s, active, sizeof active) == 1, "status active changes the state");
        /* No manoeuvre yet: maneuver_type=-1 with route_state=1 is "follow street". */
        expect_text("active with no turn yet", &s,
                    "seq=1\nwriter=android_auto\nactive=1\nroute_state=1\n"
                    "maneuver_type=-1\nturn_angle=1000\nangle_present=0\njunction_type=-1\n"
                    "driving_side=-1\ndist_present=0\nend=1\n");
        check(nav_rgd_feed(&s, active, sizeof active) == 0, "the same status again is no change");
        check(nav_rgd_feed(&s, turn, sizeof turn) == 1, "a turn changes the state");
        check(nav_rgd_feed(&s, dist, sizeof dist) == 1, "a distance changes the state");
        expect_text("right turn into Main St in 450 m", &s,
                    "seq=3\nwriter=android_auto\nactive=1\nroute_state=1\n"
                    "maneuver_type=2\nturn_angle=1000\nangle_present=0\njunction_type=-1\n"
                    "driving_side=-1\ndist_m=450\ndist_present=1\nturn_road=Main St\nend=3\n");
        check(nav_rgd_feed(&s, turn, sizeof turn) == 0, "the same turn again is no change");
        check(nav_rgd_feed(&s, dist2, sizeof dist2) == 1, "a new distance is a change");
        check(strstr(render(&s), "dist_m=150\n") != NULL && strstr(render(&s), "seq=4\n") != NULL &&
              strstr(render(&s), "end=4\n") != NULL,
              "the countdown goes on: 150 m, seq 4, end 4");

        check(nav_rgd_feed(&s, rerouting, sizeof rerouting) == 1, "rerouting is a change");
        check(strstr(render(&s), "active=1\nroute_state=5\n") != NULL, "rerouting keeps the route on, state 5");

        check(nav_rgd_feed(&s, inactive, sizeof inactive) == 1, "status inactive ends the route");
        /* route_state 0 is NoRouteSet; 2 would be Arrived. */
        expect_text("inactive drops the turn", &s,
                    "seq=6\nwriter=android_auto\nactive=0\nroute_state=0\nend=6\n");
        check(nav_rgd_feed(&s, unavailable, sizeof unavailable) == 0, "unavailable after inactive: still no route");

        /* Waze can start with the turn and send no status at all. */
        nav_rgd_reset(&s);
        check(nav_rgd_feed(&s, turn, sizeof turn) == 1, "a turn without a status...");
        check(strstr(render(&s), "active=1\nroute_state=1\nmaneuver_type=2\n") != NULL,
              "...turns the route on");

        /* A new manoeuvre drops the old one's distance until its own arrives. */
        nav_rgd_feed(&s, dist, sizeof dist);
        {
            /* 0x8004 { turnSide 1, event 5 } sharp left, no road */
            static const unsigned char sharp[] = { 0x80, 0x04, 0x10, 0x01, 0x18, 0x05 };
            nav_rgd_feed(&s, sharp, sizeof sharp);
            check(strstr(render(&s), "maneuver_type=47\nturn_angle=1000\nangle_present=0\n"
                                     "junction_type=-1\ndriving_side=-1\ndist_present=0\n") != NULL &&
                  strstr(render(&s), "turn_road") == NULL,
                  "a new manoeuvre clears the old distance and road");
        }
        {
            /* Two right turns in a row, onto different roads: the second is a new manoeuvre too. */
            static const unsigned char next[] = {
                0x80, 0x04, 0x0a, 0x06, 'H','i','g','h',' ','S', 0x10, 0x02, 0x18, 0x04,
            };
            nav_rgd_reset(&s);
            nav_rgd_feed(&s, turn, sizeof turn);
            nav_rgd_feed(&s, dist, sizeof dist);
            nav_rgd_feed(&s, next, sizeof next);
            check(strstr(render(&s), "maneuver_type=2\nturn_angle=1000\nangle_present=0\njunction_type=-1\n"
                                     "driving_side=-1\ndist_present=0\nturn_road=High S\n") != NULL,
                  "the same turn onto another road clears the old distance");
        }
    }

    {
        /* 0x8004 { road "Ring\nRoad", side 2, event 13, exit 2, angle 270 }: Waze's roundabout */
        static const unsigned char rbt[] = {
            0x80, 0x04, 0x0a, 0x09, 'R','i','n','g','\n','R','o','a','d',
            0x10, 0x02, 0x18, 0x0d, 0x28, 0x02, 0x30, 0x8e, 0x02,
        };
        /* 0x8004 { side 2, event 11 } enter a roundabout; { side 2, event 12 } leave it */
        static const unsigned char enter[] = { 0x80, 0x04, 0x10, 0x02, 0x18, 0x0b };
        static const unsigned char leave[] = { 0x80, 0x04, 0x10, 0x02, 0x18, 0x0c };
        nav_rgd_reset(&s);
        nav_rgd_feed(&s, rbt, sizeof rbt);
        expect_text("roundabout exit 2, left, driving on the right", &s,
                    "seq=1\nwriter=android_auto\nactive=1\nroute_state=1\n"
                    "maneuver_type=29\nturn_angle=-90\nangle_present=1\njunction_type=1\n"
                    "driving_side=0\ndist_present=0\nturn_road=Ring Road\nend=1\n");
        nav_rgd_feed(&s, enter, sizeof enter);
        check(strstr(render(&s), "maneuver_type=6\n") != NULL && strstr(render(&s), "junction_type=1\n") != NULL,
              "entering a roundabout is junction_type=1");
        nav_rgd_feed(&s, leave, sizeof leave);
        check(strstr(render(&s), "maneuver_type=7\n") != NULL && strstr(render(&s), "junction_type=1\n") != NULL,
              "leaving a roundabout is junction_type=1");
    }

    {
        /* Driving side is the country's: it outlives the roundabout that told us. */
        static const unsigned char cw[] = { 0x80, 0x04, 0x10, 0x01, 0x18, 0x0d, 0x28, 0x01, 0x30, 0x5a };
        static const unsigned char left[] = { 0x80, 0x04, 0x10, 0x01, 0x18, 0x04 };
        nav_rgd_reset(&s);
        nav_rgd_feed(&s, cw, sizeof cw);
        check(strstr(render(&s), "driving_side=1\n") != NULL, "a clockwise roundabout: driving on the left");
        nav_rgd_feed(&s, left, sizeof left);
        check(strstr(render(&s), "maneuver_type=1\nturn_angle=1000\nangle_present=0\njunction_type=-1\n"
                                 "driving_side=1\n") != NULL,
              "the next plain turn keeps driving_side=1");
    }

    {
        /* source_name is the reader's street text of last resort: never "android_auto". */
        static const unsigned char sharp[] = { 0x80, 0x04, 0x10, 0x01, 0x18, 0x05 };
        nav_rgd_reset(&s);
        nav_rgd_feed(&s, sharp, sizeof sharp);
        check(strstr(render(&s), "source_name") == NULL, "no source_name, so the HUD shows no \"android_auto\"");
    }

    {
        /* Road names: whole UTF-8 characters, no '=' or control characters, cut to fit. */
        unsigned char road[300], m[320];
        unsigned i, n;
        const char *line;

        static const unsigned char odd[] = { 'A', '=', 'B', 0x01, 'C', 0x7f, 0x85, 'D', 0xc4, 0x85 };
        n = turn_with_road(m, odd, sizeof odd);
        nav_rgd_reset(&s);
        nav_rgd_feed(&s, m, n);
        check(strstr(render(&s), "turn_road=A B C D\xc4\x85\n") != NULL,
              "'=' and control characters become spaces; a stray continuation byte goes");
        {
            /* A lead byte followed by a newline must not carry the newline into the file. */
            static const unsigned char sneaky[] = { 'a', 0xc4, '\n', 'b', 0xe2, 0x82, '=', 'c', 0xf8, 0x80 };
            n = turn_with_road(m, sneaky, sizeof sneaky);
            nav_rgd_reset(&s);
            nav_rgd_feed(&s, m, n);
            check(strcmp(s.road, "a b c") == 0, "a broken character can't bring a newline or '=' in");
        }
        {
            /* Well-shaped but not Unicode: a surrogate, overlong forms, past U+10FFFF. */
            static const unsigned char bogus[] = {
                'a', 0xed, 0xa0, 0x80, 'b', 0xe0, 0x80, 0x80, 'c', 0xf0, 0x80, 0x80, 0x80,
                'd', 0xf4, 0x90, 0x80, 0x80, 'e', 0xed, 0x9f, 0xbf, 0xf4, 0x8f, 0xbf, 0xbf,
            };
            n = turn_with_road(m, bogus, sizeof bogus);
            nav_rgd_reset(&s);
            nav_rgd_feed(&s, m, n);
            check(strcmp(s.road, "abcde\xed\x9f\xbf\xf4\x8f\xbf\xbf") == 0,
                  "surrogates, overlong forms and code points past U+10FFFF are dropped");
        }

        for (i = 0; i < 150u; ++i) { road[2u * i] = 0xc4; road[2u * i + 1u] = 0x85; }   /* 150 x U+0105, a-ogonek */
        n = turn_with_road(m, road, 300u);
        nav_rgd_reset(&s);
        nav_rgd_feed(&s, m, n);
        check(clean_utf8(s.road) && strlen(s.road) < NAV_RGD_ROAD_MAX && strlen(s.road) % 2u == 0u &&
              strlen(s.road) >= NAV_RGD_ROAD_MAX - 2u,
              "a long Lithuanian name is cut between characters");

        road[0] = 'x';
        for (i = 0; i < 99u; ++i) { road[1u + 3u * i] = 0xe2; road[2u + 3u * i] = 0x82; road[3u + 3u * i] = 0xac; }
        n = turn_with_road(m, road, 298u);
        nav_rgd_reset(&s);
        nav_rgd_feed(&s, m, n);
        check(clean_utf8(s.road) && (strlen(s.road) - 1u) % 3u == 0u, "three-byte characters are not cut either");

        road[0] = 'y'; road[1] = 0xe2; road[2] = 0x82;   /* the message ends inside a character */
        n = turn_with_road(m, road, 3u);
        nav_rgd_reset(&s);
        nav_rgd_feed(&s, m, n);
        check(strcmp(s.road, "y") == 0, "a character cut off by the message end is dropped");

        /* The biggest file there can be still fits the reader's 2048-byte read. */
        nav_rgd_reset(&s);
        memset(road, 'w', sizeof road);
        n = turn_with_road(m, road, sizeof road);
        nav_rgd_feed(&s, m, n);
        s.seq = 4294967295u;
        s.dist_m = 20000000u;
        s.dist_present = 1;
        s.turn_angle = -180;
        s.angle_present = 1;
        line = render(&s);
        check(strlen(line) < 2048u && strstr(line, "end=4294967295\n") != NULL, "the largest file is under 2048 bytes");
        check(nav_rgd_format(&s, (char *)m, 40u) >= 40u, "format reports the length it needs when the buffer is short");
    }

    {
        /* Torn reads (the file is rewritten in place: /dev/shmem has no rename()).
         * The reader keeps a read only if end=<seq> is there and matches. */
        static const unsigned char turn[] = {
            0x80, 0x04, 0x0a, 0x07, 'M','a','i','n',' ','S','t', 0x10, 0x02, 0x18, 0x04,
        };
        static const unsigned char dist[] = { 0x80, 0x05, 0x08, 0xc2, 0x03, 0x10, 0x1e };
        static const unsigned char dist2[] = { 0x80, 0x05, 0x08, 0x96, 0x01, 0x10, 0x0a };
        static const unsigned char done[] = { 0x80, 0x03, 0x08, 0x02 };
        const nav_rgd *pairs[3][2];
        nav_rgd a, b, c, d;
        char ta[2048], tb[2048], mix[4096];
        unsigned la, lb, k, p, bad_cut = 0u, bad_mix = 0u, cuts = 0u, mixes = 0u;

        nav_rgd_reset(&a);
        nav_rgd_feed(&a, turn, sizeof turn);
        nav_rgd_feed(&a, dist, sizeof dist);            /* seq 2: 450 m */
        b = a;
        nav_rgd_feed(&b, dist2, sizeof dist2);          /* seq 3: 150 m, same length */
        c = b;
        nav_rgd_feed(&c, done, sizeof done);            /* seq 4: route over, much shorter */
        d = c;
        for (k = 0; k < 7u; ++k) nav_rgd_feed(&d, (k & 1u) ? done : turn, (k & 1u) ? sizeof done : sizeof turn);
        /* d: seq 11, two digits */
        pairs[0][0] = &a; pairs[0][1] = &b;
        pairs[1][0] = &b; pairs[1][1] = &c;
        pairs[2][0] = &c; pairs[2][1] = &d;

        la = nav_rgd_format(&a, ta, sizeof ta);
        check(accepts(ta, la), "a whole file is accepted");
        check(!accepts(ta, 0u), "an empty file is rejected");

        for (p = 0; p < 3u; ++p) {
            la = nav_rgd_format(pairs[p][0], ta, sizeof ta);
            lb = nav_rgd_format(pairs[p][1], tb, sizeof tb);
            for (k = 0; k < la; ++k) { ++cuts; if (accepts(ta, k)) ++bad_cut; }
            for (k = 0; k < lb; ++k) { ++cuts; if (accepts(tb, k)) ++bad_cut; }
            /* Old start + new end, and the other way round. */
            for (k = 0; k <= (la > lb ? la : lb); ++k) {
                unsigned n = splice(mix, ta, la, tb, lb, k);
                int whole = (n == la && memcmp(mix, ta, la) == 0) || (n == lb && memcmp(mix, tb, lb) == 0);
                ++mixes;
                if (accepts(mix, n) && !whole) ++bad_mix;
                n = splice(mix, tb, lb, ta, la, k);
                whole = (n == la && memcmp(mix, ta, la) == 0) || (n == lb && memcmp(mix, tb, lb) == 0);
                ++mixes;
                if (accepts(mix, n) && !whole) ++bad_mix;
            }
        }
        printf("     (%u cut files, %u old+new mixes)\n", cuts, mixes);
        check(bad_cut == 0u, "a file cut at any byte is rejected");
        check(bad_mix == 0u, "old start + new end is rejected unless it is one whole file");
    }

    {
        /* Not ours, or broken: no change, no crash. */
        static const unsigned char other[] = { 0x80, 0x06, 0x0a, 0x00 };
        static const unsigned char trunc[] = { 0x80, 0x04, 0x0a, 0x40, 'x' };
        unsigned char junk[64];
        unsigned i, seed = 7u;
        int dirty = 0;
        nav_rgd_reset(&s);
        check(nav_rgd_feed(&s, other, sizeof other) < 0, "0x8006 is not fed here");
        check(nav_rgd_feed(&s, other, 1) < 0, "a one-byte message is ignored");
        nav_rgd_feed(&s, trunc, sizeof trunc);
        check(strlen(render(&s)) < 2048u, "a truncated road name stays in bounds");
        for (i = 0; i < 20000u; ++i) {
            const char *t;
            unsigned j, len = 2u + (seed >> 8) % 60u;
            for (j = 0; j < sizeof junk; ++j) { seed = seed * 1103515245u + 12345u; junk[j] = (unsigned char)(seed >> 16); }
            junk[0] = 0x80; junk[1] = (unsigned char)(3u + i % 3u);
            (void)nav_rgd_feed(&s, junk, len);
            t = render(&s);
            if (!clean_utf8(s.road) || !accepts(t, (unsigned)strlen(t))) dirty = 1;
        }
        check(!dirty, "20000 random messages: clean road text, every file accepted");
    }

    {
        /* The file: written in place (no temporary file, no rename()), emptied first. */
        char path[] = "/tmp/nav_rgd_test.XXXXXX";
        char tmp[64];
        char back[2048];
        const char *text;
        FILE *f;
        size_t n;
        int fd = mkstemp(path);
        if (fd >= 0) {
            static const char longer[] = "seq=99\nlots of old text that is longer than the new file\n";
            if (write(fd, longer, sizeof longer - 1u) < 0) perror("write");
            close(fd);
        }
        nav_rgd_reset(&s);
        text = render(&s);
        check(nav_rgd_write(path, text, (unsigned)strlen(text)) == 0, "write succeeds");
        f = fopen(path, "rb");
        n = f != NULL ? fread(back, 1, sizeof back - 1u, f) : 0u;
        if (f != NULL) fclose(f);
        back[n] = '\0';
        check(strcmp(back, text) == 0, "the file holds exactly the state, the longer old text gone");
        snprintf(tmp, sizeof tmp, "%s.tmp", path);
        check(access(tmp, F_OK) != 0, "no temporary file");
        check(nav_rgd_remove(path) == 0 && access(path, F_OK) != 0, "remove deletes it");
        check(nav_rgd_remove(path) == 0, "removing a missing file is fine");
        check(nav_rgd_write("/nonexistent-dir/x", text, (unsigned)strlen(text)) != 0, "a path that can't be opened fails");
    }

    printf("%s\n", failures ? "FAILED" : "all passed");
    return failures != 0;
}
