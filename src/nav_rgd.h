#ifndef NAV_RGD_H
#define NAV_RGD_H

/*
 * Android Auto turn guidance as /tmp/clustermap-rgd.state, the key=value file
 * the cockpit side reads for the factory HUD and cluster on Audi AU57x
 * (#215, #179). See nav_rgd.c.
 */

/* Internal to the hook: never exported, so nothing in gal can bind to it. */
#define NAV_RGD_HIDDEN __attribute__((visibility("hidden")))

#define NAV_RGD_PATH "/tmp/clustermap-rgd.state"
#define NAV_RGD_ROAD_MAX 128u

typedef struct nav_rgd {
    unsigned seq;          /* +1 on every change of what the file says */
    int active;            /* 1 while a route is on */
    int route_state;       /* iAP2 RouteGuidanceState: 0 none, 1 set, 5 rerouting */
    int maneuver_type;     /* iAP2 ManeuverType, -1 none */
    int angle_present;
    int turn_angle;        /* iAP2 exit angle, -180..180, right positive */
    int driving_side;      /* 0 right, 1 left, -1 not known yet */
    int dist_present;
    unsigned dist_m;
    char road[NAV_RGD_ROAD_MAX];
} nav_rgd;

NAV_RGD_HIDDEN void nav_rgd_reset(nav_rgd *s);

/*
 * One message from the NavigationStatus service, starting with its two-byte
 * id, in the 1.2 form (0x8003 status, 0x8004 next turn, 0x8005 distance;
 * nav_translate has already turned 1.6+ messages into these).
 * Returns 1 if the state changed, 0 if not, -1 if the message is not one of these.
 */
NAV_RGD_HIDDEN int nav_rgd_feed(nav_rgd *s, const unsigned char *m, unsigned n);

/* The file's text, NUL-terminated if it fits; returns its length (under 2048,
 * the reader's read size, whatever the road). */
NAV_RGD_HIDDEN unsigned nav_rgd_format(const nav_rgd *s, char *buf, unsigned cap);

/*
 * Android Auto's 1.2 event (with side 1 left, 2 right, 3 unspecified,
 * roundabout exit number and angle, 0 = not sent) as an iAP2 ManeuverType,
 * -1 for none. *angle_present and *angle get the iAP2 exit angle.
 */
NAV_RGD_HIDDEN int nav_rgd_maneuver(unsigned event, unsigned side, unsigned number,
                                    unsigned aa_angle, int *angle_present, int *angle);

/* Write text over path in place, in one write() (QNX /dev/shmem has no rename();
 * the end= line lets the reader spot a torn read). 0 on success. */
NAV_RGD_HIDDEN int nav_rgd_write(const char *path, const char *text, unsigned len);
/* Delete path; a missing file is success. */
NAV_RGD_HIDDEN int nav_rgd_remove(const char *path);

#endif
