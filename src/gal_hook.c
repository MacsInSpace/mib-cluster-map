#include "vc_player_mgr.h"
#include "gal_hook.h"
#include "hd_frame_geometry.h"
#include "fit_dials.h"
#include "vc_stream_out.h"
#include "focus_ctl.h"

#include <errno.h>
#include <fcntl.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <pthread.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

/*
 * Build identity, stamped in by build_local.sh. Every car capture so far had
 * to be dated by which event names it did and did not contain; that guess
 * work is what made the 2026-08-28 log so expensive to read.
 */
#ifndef GAL_HOOK_BUILD
#define GAL_HOOK_BUILD "unknown"
#endif

#define GAL_HOOK_LOG "/fs/sdb0/logs/gal_dualscreen.log"
#define GAL_HOOK_FALLBACK_LOG "/tmp/gal_dualscreen.log"
#define GAL_HOOK_LOG_MAX_MB_DEFAULT 10u

/*
 * vc_display is 4, not 1.
 *
 * 1 is the index `dmdt gs` prints for the virtual cockpit, and it was
 * taken as the argument for `sc`/`sb` -- but those subcommands want a
 * different id. Two independent sources say 4: on-car experimentation
 * recorded in the project notes, and VcMOSTRenderMqb's stream player,
 * which is known to work on this hardware and issues
 *
 *     dmdt dc 70 3        (put displayable 3 into context 70)
 *     dmdt sc 4 70        (point the VC at context 70)
 *
 * and restores with `dc 70 33` + `sc 4 70`. With 1 here the activation
 * silently does nothing: dmdt accepts it and the cockpit never switches,
 * so a perfectly decoded stream would land on a displayable nothing is
 * showing.
 *
 * Margins (GAL_SECONDARY_MARGINS, default 0x0) tell the phone how much of
 * the coded 800x480 frame the head unit will crop, so it draws only in the
 * rest. Where the cluster map window is 800x480 (the Golf) none are needed.
 * Where it has another shape (1010x376 on some SEAT and Skoda clusters) the
 * installer sets margins that leave a band of that shape, and the player
 * crops them off and scales the band to fill the window. UI placement
 * inside the band is controlled separately through UiConfig
 * field 2/contentInsets. A nonzero GAL_CROP_TOP or GAL_CROP_BOTTOM instead
 * sends the phone the full frame and lets the player crop and stretch it.
 *
 * The compiled fallback is dpi 140 and viewing_distance 700. The active
 * package config deliberately overrides DPI to the car-tested value 125.
 *
 * It is a UI-SCALE knob, not a physical measurement: gal.json calls its
 * own value a "DPI override for tuning UI element size" and notes that
 * setting it disables automatic calculation. 125 DPI matches the exact
 * physical panel density of the 12.3-inch Virtual Cockpit (1440x540 at 125.03 PPI),
 * scaling the turn banner to an ultra-sleek, compact HUD size, while 700mm
 * brings the 3D map perspective closer to the vehicle. Change it in
 * gal_dualscreen.conf rather than rebuilding.
 *
 * Order: width, height, fps, codec, displayable_id, vc_display,
 * context_id, restore_displayable_id, service_id, display_id, dpi,
 * viewing_distance, pixel_aspect_ratio_e4, insets_top, insets_bottom,
 * insets_left, insets_right, ui_theme, exact-payload length and bytes.
 */
static gal_secondary_config g_config = {
    800u, 480u, 30u, 1u, 3u, 4u, 70u, 33u, 0u, 1u,
    140u, 700u, 10000u,
    40u, 40u, 127u, 127u,
    0u, 0u, { 0 },
    0u, 0u, GAL_VC_VIEW_CLASSIC, { { 0 } }
};
static volatile int g_initialized;
static int g_enabled;
static int g_debug;
static int g_second_sink;
static int g_inject_meta;
static unsigned g_aap_minor = 2u;
static int g_aap_minor_overridden;
static int g_cluster_input;
static int g_log_fd = -1;

static int parse_hex_payload(const char *value, unsigned char *out, unsigned *out_len)
{
    unsigned n = 0;
    while (value != NULL && value[0] != '\0') {
        unsigned v;
        char a = value[0], b = value[1];
        if (b == '\0' || sscanf(value, "%2x", &v) != 1 || n >= 15u) return 0;
        if (!((a >= '0' && a <= '9') || (a >= 'a' && a <= 'f') || (a >= 'A' && a <= 'F')) ||
            !((b >= '0' && b <= '9') || (b >= 'a' && b <= 'f') || (b >= 'A' && b <= 'F'))) return 0;
        out[n++] = (unsigned char)v;
        value += 2;
    }
    *out_len = n;
    return n > 0u;
}
/*
 * The log fd is opened lazily on first use, and GAL's callback dispatch is
 * genuinely cross-thread, so two threads can both find it closed and both
 * open it -- leaking one descriptor and racing the assignment. The open is
 * once per process; a mutex around it costs nothing.
 *
 * g_log_unavailable stops the retry loop when neither path can be opened:
 * without it every single log call would attempt two open() syscalls,
 * forever, inside GAL's own threads.
 */
static pthread_mutex_t g_log_open_mutex = PTHREAD_MUTEX_INITIALIZER;
static int g_log_unavailable;

static off_t hook_log_max_bytes(void)
{
    const char *value = getenv("GAL_HOOK_LOG_MAX_MB");
    unsigned long mb = value != NULL && *value != '\0' ?
        strtoul(value, NULL, 10) : GAL_HOOK_LOG_MAX_MB_DEFAULT;
    if (mb == 0ul) return 0;
    if (mb > 1024ul) mb = 1024ul;
    return (off_t)(mb * 1024ul * 1024ul);
}

/* Like environment_flag(), but absent/empty means ENABLED. Used for the
 * bisect switches, which must not change behaviour when unset. */
static int environment_flag_default_on(const char *name)
{
    const char *value = getenv(name);
    if (value == NULL || *value == '\0') return 1;
    return strcmp(value, "0") != 0 && strcmp(value, "false") != 0 &&
           strcmp(value, "no") != 0;
}

static int environment_flag(const char *name)
{
    const char *value = getenv(name);
    return value != NULL && *value != '\0' && strcmp(value, "0") != 0 &&
           strcmp(value, "false") != 0 && strcmp(value, "no") != 0;
}

static int parse_crop_rows(const char *value, unsigned *rows)
{
    char *end;
    unsigned long parsed;

    if (value == NULL || *value == '\0') {
        *rows = 0u;
        return 1;
    }
    parsed = strtoul(value, &end, 10);
    if (end == value || *end != '\0' || parsed > 240ul) return 0;
    *rows = (unsigned)parsed;
    return 1;
}

/* Read once in gal_hook_init, after the config file, so the controller
 * thread never calls getenv while vc_player_start edits the environment. */
static int g_fix_on[HOOK_FIX_COUNT];
static int g_output_mode = GAL_OUTPUT_WITHHOLD;
static int g_focus_mirror;
static int g_focus_start_native = 1;
static int g_focus_wait_kombi;
static unsigned g_max_unacked = 8u;   /* GAL_SECONDARY_MAX_UNACKED; 4 with GAL_ACK_EVERY_FRAME */
static int g_ack_every_frame;         /* GAL_ACK_EVERY_FRAME=1 */

/*
 * Insets per cockpit view (kashavsehra, #183; opt-in). The cockpit can show
 * the map in differently shaped spaces (an A3 8V: Classic, Large, Sport), and
 * one set of insets cannot keep the card and car clear of the dials in all of
 * them. GAL_SECONDARY_LARGE_INSETS and/or GAL_SECONDARY_SPORT_INSETS switch
 * this on; Classic is GAL_SECONDARY_INSETS. A view is chosen by writing its
 * name ("classic", "large", "sport") to /tmp/gal_view, or four raw numbers
 * to try insets live; the hook sends the phone a new UiConfig. Each view's
 * insets get the same full-frame or HD translation as GAL_SECONDARY_INSETS.
 * Without those keys nothing here runs: no file check, insets unchanged.
 */
enum { VIEW_CLASSIC = 0, VIEW_LARGE, VIEW_SPORT, VIEW_COUNT };
static const char *const g_view_names[VIEW_COUNT] = { "classic", "large", "sport" };
static int g_views_on;
static int g_view_set[VIEW_COUNT];
static unsigned g_view_raw[VIEW_COUNT][4];
static unsigned g_view_ins[VIEW_COUNT][4];  /* as sent: translated */
static int g_view_default = VIEW_CLASSIC;
/* How GAL_SECONDARY_INSETS was translated at init, for the view insets. */
static enum { INSETS_AS_IS = 0, INSETS_FULL_FRAME, INSETS_HD } g_insets_xform;
static int view_translate(unsigned t, unsigned b, unsigned l, unsigned r, unsigned out[4]);
/*
 * Fit to dials (CLUSTERMAP_FIT_DIALS, opt-in): the installer writes, for each
 * view the owner has no numbers of their own for, what the car maker's own map
 * keeps clear of the dials, as GAL_SECONDARY_FIT_<VIEW>=WxH:top,bottom,left,right
 * in pixels of a WxH cockpit window. Turned into insets here and not by the
 * installer, because the frame can change after an install (Sharper map, 720p,
 * 1080p, the HD recovery's smaller frame), and what an inset counts in with it.
 */
static const char *const g_fit_keys[VIEW_COUNT] = {
    "GAL_SECONDARY_FIT_CLASSIC", "GAL_SECONDARY_FIT_LARGE", "GAL_SECONDARY_FIT_SPORT" };
static int g_fit_set[VIEW_COUNT];
#define VIEW_STATE_FILE "/tmp/clustermap_view"
static void apply_fit(void);

int hook_fix_enabled(hook_fix fix)
{
    return (unsigned)fix < (unsigned)HOOK_FIX_COUNT ? g_fix_on[fix] : 0;
}

int gal_hook_focus_start_native(void) { return g_focus_start_native; }
int gal_hook_focus_wait_kombi(void) { return g_focus_wait_kombi; }
unsigned gal_hook_max_unacked(void) { return g_max_unacked; }
int gal_hook_ack_every_frame(void) { return g_ack_every_frame; }

static void hook_vlog(const char *level, const char *format, va_list arguments)
{
    char message[768];
    char buffer[960];
    struct timespec now;
    unsigned long seconds;
    unsigned milliseconds;
    int n;
    const char *log_path;

    if (g_log_fd < 0 && !g_log_unavailable) {
        pthread_mutex_lock(&g_log_open_mutex);
        if (g_log_fd < 0 && !g_log_unavailable) {   /* re-check under the lock */
            log_path = getenv("GAL_HOOK_LOG");
            if (log_path == NULL || *log_path == '\0') log_path = GAL_HOOK_LOG;
            g_log_fd = open(log_path, O_WRONLY | O_CREAT | O_APPEND, 0666);
            if (g_log_fd < 0 && strcmp(log_path, GAL_HOOK_FALLBACK_LOG) != 0)
                g_log_fd = open(GAL_HOOK_FALLBACK_LOG,
                                O_WRONLY | O_CREAT | O_APPEND, 0666);
            if (g_log_fd < 0) g_log_unavailable = 1;
        }
        pthread_mutex_unlock(&g_log_open_mutex);
    }
    if (g_log_fd < 0) return;

    (void)vsnprintf(message, sizeof(message), format, arguments);
    if (clock_gettime(CLOCK_MONOTONIC, &now) == 0) {
        seconds = (unsigned long)now.tv_sec;
        milliseconds = (unsigned)(now.tv_nsec / 1000000L);
    } else {
        seconds = 0ul;
        milliseconds = 0u;
    }
    n = snprintf(buffer, sizeof(buffer),
                 "gal_dualscreen t=%lu.%03u pid=%ld level=%s %s\n",
                 seconds, milliseconds, (long)getpid(), level, message);
    if (n > 0) {
        size_t length = (size_t)n;
        size_t written = 0u;
        if (length >= sizeof(buffer)) length = sizeof(buffer) - 1u;
        /*
         * Serialise the write. GAL logs from several threads at once and a
         * bare write() from each interleaved them: the 2026-08-28 car capture
         * came back with 465 NUL bytes in four runs and spliced records like
         * "...mode=2 uncgal_dualscreen t=24.643...", destroying four complete
         * records and truncating two more -- all inside the setup bursts that
         * every focus-ordering argument depends on. The mutex already exists
         * for the lazy open; hold it across the write too.
         *
         * Also loop on short writes rather than assuming one call suffices;
         * a partial write was the other way a record could end up spliced.
         */
        pthread_mutex_lock(&g_log_open_mutex);
        {
            struct stat st;
            off_t max_bytes = hook_log_max_bytes();
            if (max_bytes > 0 && fstat(g_log_fd, &st) == 0 &&
                st.st_size + (off_t)length > max_bytes) {
                /* Keep the active log bounded without relying on logrotate,
                 * which is not available on the head unit. */
                (void)ftruncate(g_log_fd, 0);
            }
        }
        while (written < length) {
            ssize_t w = write(g_log_fd, buffer + written, length - written);
            if (w > 0) { written += (size_t)w; continue; }
            if (w < 0 && errno == EINTR) continue;
            break;
        }
        pthread_mutex_unlock(&g_log_open_mutex);
    }
}

void gal_hook_log(const char *message)
{
    gal_hook_logf("%s", message);
}

void gal_hook_logf(const char *format, ...)
{
    va_list arguments;
    va_start(arguments, format);
    hook_vlog("info", format, arguments);
    va_end(arguments);
}

void gal_hook_debugf(const char *format, ...)
{
    va_list arguments;
    if (!g_debug) return;
    va_start(arguments, format);
    hook_vlog("debug", format, arguments);
    va_end(arguments);
}

static void load_environment(void)
{
    const char *value;

    value = getenv("GAL_SECONDARY_WIDTH");
    if (value != NULL) g_config.width = (unsigned)strtoul(value, NULL, 10);
    value = getenv("GAL_SECONDARY_HEIGHT");
    if (value != NULL) g_config.height = (unsigned)strtoul(value, NULL, 10);
    value = getenv("GAL_SECONDARY_FPS");
    if (value != NULL) g_config.fps = (unsigned)strtoul(value, NULL, 10);
    value = getenv("GAL_VC_DISPLAYABLE_ID");
    if (value == NULL) value = getenv("GAL_SECONDARY_DISPLAY_ID");
    if (value != NULL) g_config.displayable_id = (unsigned)strtoul(value, NULL, 10);
    value = getenv("GAL_VC_DISPLAY");
    if (value != NULL) g_config.vc_display = (unsigned)strtoul(value, NULL, 10);
    value = getenv("GAL_VC_CONTEXT");
    if (value != NULL) g_config.context_id = (unsigned)strtoul(value, NULL, 10);
    value = getenv("GAL_VC_RESTORE_DISPLAYABLE_ID");
    if (value != NULL)
        g_config.restore_displayable_id = (unsigned)strtoul(value, NULL, 10);
    value = getenv("GAL_SECONDARY_SERVICE_ID");
    if (value != NULL) g_config.service_id = (unsigned)strtoul(value, NULL, 0);
    value = getenv("GAL_SECONDARY_AAP_DISPLAY_ID");
    if (value != NULL) g_config.display_id = (unsigned)strtoul(value, NULL, 0);
    value = getenv("GAL_SECONDARY_DPI");
    /* 0 includes "auto", which the installer fills in; keep the built-in value. */
    if (value != NULL && strtoul(value, NULL, 0) != 0) g_config.dpi = (unsigned)strtoul(value, NULL, 0);
    value = getenv("GAL_SECONDARY_VIEWING_DISTANCE");
    if (value != NULL) g_config.viewing_distance = (unsigned)strtoul(value, NULL, 0);
    value = getenv("GAL_SECONDARY_PIXEL_ASPECT_RATIO_E4");
    if (value != NULL)
        g_config.pixel_aspect_ratio_e4 = (unsigned)strtoul(value, NULL, 0);
    value = getenv("GAL_SECONDARY_MARGINS");
    if (value != NULL && value[0] != 0) {
        unsigned w, h;
        int hd_mode = (g_config.width == 1280u && g_config.height == 720u) ||
                      (g_config.width == 1920u && g_config.height == 1080u);
        if (sscanf(value, "%ux%u", &w, &h) == 2 &&
            (hd_mode ? (w <= 1600u && h <= 920u) :
                       (w <= 400u && h <= 240u))) {
            g_config.margin_width = hd_mode ? w : (w & ~1u);
            g_config.margin_height = hd_mode ? h : (h & ~1u);
        }
    }
    {
        unsigned crop_top, crop_bottom;
        const char *top_value = getenv("GAL_CROP_TOP");
        const char *bottom_value = getenv("GAL_CROP_BOTTOM");
        if (!parse_crop_rows(top_value, &crop_top) ||
            !parse_crop_rows(bottom_value, &crop_bottom) ||
            crop_top + crop_bottom >= 480u) {
            gal_hook_logf("event=config.crop result=invalid top=%s bottom=%s",
                          top_value != NULL ? top_value : "0",
                          bottom_value != NULL ? bottom_value : "0");
        } else if ((crop_top != 0u || crop_bottom != 0u) &&
                   (g_config.width != 800u || g_config.height != 480u)) {
            gal_hook_logf("event=config.crop result=ignored reason=high_resolution_frame frame=%ux%u top=%u bottom=%u",
                          g_config.width, g_config.height, crop_top, crop_bottom);
        } else if (crop_top != 0u || crop_bottom != 0u) {
            /* The player crops the uncropped frame; keep full-frame pixel aspect. */
            g_config.margin_width = 0u;
            g_config.margin_height = 0u;
            gal_hook_logf("event=config.crop result=enabled top=%u bottom=%u source_height=%u",
                          crop_top, crop_bottom, 480u - crop_top - crop_bottom);
        }
    }
    value = getenv("GAL_SECONDARY_INSETS");
    if (value != NULL && value[0] != 0) {
        unsigned t, b, l, r;
        if (sscanf(value, "%u,%u,%u,%u", &t, &b, &l, &r) == 4) {
            g_config.insets_top = t;
            g_config.insets_bottom = b;
            g_config.insets_left = l;
            g_config.insets_right = r;
        }
    }
    {
        static const char *const keys[VIEW_COUNT] = {
            NULL, "GAL_SECONDARY_LARGE_INSETS", "GAL_SECONDARY_SPORT_INSETS" };
        unsigned i, t, b, l, r;
        for (i = 1u; i < VIEW_COUNT; ++i) {
            value = getenv(keys[i]);
            if (value != NULL && sscanf(value, "%u,%u,%u,%u", &t, &b, &l, &r) == 4) {
                g_view_raw[i][0] = t; g_view_raw[i][1] = b;
                g_view_raw[i][2] = l; g_view_raw[i][3] = r;
                g_view_set[i] = 1;
                g_views_on = 1;
            }
        }
        value = getenv("GAL_SECONDARY_DEFAULT_VIEW");
        if (g_views_on && value != NULL) {
            for (i = 0u; i < VIEW_COUNT; ++i)
                if (strcmp(value, g_view_names[i]) == 0 && (i == VIEW_CLASSIC || g_view_set[i]))
                    g_view_default = (int)i;
        }
    }
    value = getenv("GAL_SECONDARY_INSETS_TOP");
    if (value != NULL) g_config.insets_top = (unsigned)strtoul(value, NULL, 0);
    value = getenv("GAL_SECONDARY_INSETS_BOTTOM");
    if (value != NULL) g_config.insets_bottom = (unsigned)strtoul(value, NULL, 0);
    value = getenv("GAL_SECONDARY_INSETS_LEFT");
    if (value != NULL) g_config.insets_left = (unsigned)strtoul(value, NULL, 0);
    value = getenv("GAL_SECONDARY_INSETS_RIGHT");
    if (value != NULL) g_config.insets_right = (unsigned)strtoul(value, NULL, 0);
    value = getenv("GAL_SECONDARY_UI_THEME");
    if (value != NULL) g_config.ui_theme = (unsigned)strtoul(value, NULL, 0);
    value = getenv("GAL_SECONDARY_UI_CONFIG_HEX");
    if (value != NULL && !parse_hex_payload(value, g_config.ui_config_payload,
                                             &g_config.ui_config_payload_len)) {
        gal_hook_logf("event=config.ui_payload result=invalid value=%s", value);
    }
}

/*
 * Load settings from a plain KEY=VALUE file.
 *
 * smartphone_integrator silently drops the whole environment array past
 * about ten entries, which caps how many switches can be delivered that
 * way and has already cost one session to diagnose. A file has no such
 * limit -- and, more usefully on a car, it can be edited between boots
 * without re-running enable_hook.sh and without touching the system
 * config at all.
 *
 * Each key is pushed into the environment with setenv(..., 0), i.e. only
 * when not already set, so every existing getenv() in this file keeps
 * working untouched and an explicitly injected variable still wins. That
 * ordering matters: the environment is what enable_hook.sh deliberately
 * chose, the file is a default.
 *
 * Blank lines and lines beginning with # are ignored, as is anything
 * without an '='. Whitespace around the key and value is trimmed so
 * "GAL_DUALSCREEN_OUTPUT = own" behaves as expected.
 */
static void load_config_file(void)
{
    const char *candidates[5];
    char line[512];
    const char *chosen = NULL;
    FILE *f = NULL;
    unsigned applied = 0u;
    unsigned already = 0u;
    unsigned rejected = 0u;
    unsigned truncated = 0u;
    unsigned i;

    candidates[0] = getenv("GAL_HOOK_CONF");
    candidates[1] = "/fs/sdb0/gal_dualscreen.conf";
    candidates[2] = "/fs/sda0/gal_dualscreen.conf";
    candidates[3] = "/eso/lib/gal_dualscreen/gal_dualscreen.conf";
    candidates[4] = "/tmp/gal_dualscreen.conf";
    for (i = 0u; i < sizeof(candidates) / sizeof(candidates[0]); ++i) {
        if (candidates[i] == NULL || *candidates[i] == '\0') continue;
        f = fopen(candidates[i], "r");
        if (f != NULL) { chosen = candidates[i]; break; }
    }
    if (f == NULL) return;

    while (fgets(line, (int)sizeof(line), f) != NULL) {
        char *eq, *key, *val, *end;
        size_t len = strlen(line);
        /*
         * A line longer than the buffer would otherwise be split, and the
         * tail processed as if it were a line of its own -- silently
         * truncating a value, or worse, inventing a key out of whatever
         * followed an '=' in the middle of it. Discard the remainder of
         * the physical line and count it.
         */
        if (len > 0u && line[len - 1u] != '\n' && !feof(f)) {
            int c;
            while ((c = fgetc(f)) != EOF && c != '\n') { }
            ++truncated;
            continue;
        }
        key = line;
        while (*key == ' ' || *key == '\t') ++key;
        if (*key == '#' || *key == '\n' || *key == '\r' || *key == '\0') continue;
        eq = strchr(key, '=');
        if (eq == NULL) continue;
        *eq = '\0';
        val = eq + 1;
        /* Trim the key's trailing space. Walk down from eq rather than
         * starting at eq-1, which is a pointer before the array when the
         * line begins with '='. */
        end = eq;
        while (end > key && (end[-1] == ' ' || end[-1] == '\t')) *--end = '\0';
        while (*val == ' ' || *val == '\t') ++val;
        /* trim the value's trailing space and newline */
        end = val + strlen(val);
        while (end > val && (end[-1] == '\n' || end[-1] == '\r' ||
                             end[-1] == ' ' || end[-1] == '\t')) *--end = '\0';
        if (*key == '\0') continue;
        /*
         * Only GAL_ keys. This file lands in the environment of a live
         * GAL process, and without a prefix rule a stray line could set
         * LD_LIBRARY_PATH, PATH or anything else that later dlopen calls
         * depend on. Every key the hook reads is GAL_-prefixed, so nothing
         * legitimate is lost, and a typo'd or stray key is reported rather
         * than quietly taking effect somewhere unrelated.
         */
        if (strncmp(key, "GAL_", 4) != 0) { ++rejected; continue; }
        /*
         * setenv(..., 0) returns success whether or not it actually set
         * anything, so ask first. Otherwise the count below reports every
         * parsed line as applied and an injected variable that overrode
         * the file looks like it came from the file.
         */
        /*
         * The master switch is the one key the file decides even when gal's
         * start-up already carries it: the installer writes the value it
         * found at install time into the start-up, and a later change in the
         * file (the green menu's "Cluster map OFF/ON") has to count. Up to
         * v1.2.5 a fixed start-up value made the file's line do nothing
         * (#101).
         */
        if (strcmp(key, "GAL_DUALSCREEN_ENABLE") == 0 && (strcmp(val, "0") == 0 || strcmp(val, "1") == 0)) {
            if (setenv(key, val, 1) == 0) ++applied;
        } else if (getenv(key) != NULL) {
            ++already;
        } else if (setenv(key, val, 0) == 0) {
            ++applied;
        }
    }
    fclose(f);
    /*
     * Logged after the fact rather than as we go: the log path itself can
     * come from this file, so nothing here can be logged until it is all
     * read.
     */
    gal_hook_logf("event=config.file result=loaded path=%s applied=%u already_set=%u rejected_non_gal=%u overlong_lines=%u",
                  chosen, applied, already, rejected, truncated);
}

/*
 * HD frame recovery (CLUSTERMAP_HD_RECOVERY, #169). When the unit's decoder
 * fails twice on a 1080p or 720p cockpit frame, the player saves the next
 * smaller frame in HD_STEP_FILE ("720" or "480"). The cockpit's video sink is
 * built once, when gal starts, so the smaller frame applies from the next gal
 * start: the next boot (nextboot) or straight away when the player restarts
 * gal (restart). The installer stores each smaller frame's geometry as
 * GAL_HD_STEP_720 / GAL_HD_STEP_480 = WxH:MWxMH:ASPECT_E4, computed for this
 * cockpit window like the frame it chose. Reinstalling deletes the step
 * file.
 */
#define HD_STEP_FILE "/eso/lib/gal_dualscreen/hd_step"

static int parse_hd_step(const char *value, unsigned *w, unsigned *h,
                         unsigned *mw, unsigned *mh, unsigned *par)
{
    if (value == NULL ||
        sscanf(value, "%ux%u:%ux%u:%u", w, h, mw, mh, par) != 5) return 0;
    if (!((*w == 800u && *h == 480u) || (*w == 1280u && *h == 720u))) return 0;
    if (*mw >= *w || *mh >= *h || *par == 0u || *par > 80000u) return 0;
    return 1;
}


/*
 * Emergency off, for when no menu can be reached: a file named CLUSTERMAP_OFF
 * (any content) at the top of a card or USB stick switches the map off for
 * this gal, so Android Auto runs as stock. Every card and stick mount is
 * tried; nothing is written. Taken from emotional-lau/Audi-MHI2-Wireless-
 * CarPlay's start wrapper (GPL-3.0), which falls back to the stock program the
 * same way.
 *
 * The unit's boot mode (/dev/ooc/startup, "normal" on a normal start) is only
 * logged here. That wrapper also falls back when it is not "normal"; the
 * check waits until Save logs from several trains show what it reads.
 */
static void emergency_off_check(void)
{
    static const char *const mounts[] = {
        "/fs/sda0", "/fs/sda1", "/fs/sdb0", "/fs/sdb1", "/fs/usb0", "/fs/usb1", NULL
    };
    char path[64];
    char mode[24];
    unsigned i;
    int fd;
    ssize_t n;

    for (i = 0u; mounts[i] != NULL; ++i) {
        snprintf(path, sizeof path, "%s/CLUSTERMAP_OFF", mounts[i]);
        if (access(path, F_OK) == 0) {
            if (g_enabled) {
                gal_hook_logf("event=off_file result=off path=%s", path);
            }
            g_enabled = 0;
            break;
        }
    }
    fd = open("/dev/ooc/startup", O_RDONLY | O_NONBLOCK);
    if (fd >= 0) {
        n = read(fd, mode, sizeof mode - 1u);
        close(fd);
        if (n < 0) n = 0;
        mode[n] = '\0';
        for (i = 0u; mode[i] != '\0'; ++i) {
            if (mode[i] < '!' || mode[i] > '~') { mode[i] = '\0'; break; }
        }
        gal_hook_logf("event=boot_mode value=%s", mode[0] != '\0' ? mode : "empty");
    } else {
        gal_hook_logf("event=boot_mode value=unreadable errno=%d", errno);
    }
}

static void apply_hd_step(void)
{
    char buf[16];
    unsigned step, w, h, mw, mh, par;
    const char *key;
    FILE *f;

    if (g_config.width <= 800u && g_config.height <= 480u) return;
    f = fopen(HD_STEP_FILE, "r");
    if (f == NULL) return;
    if (fgets(buf, (int)sizeof(buf), f) == NULL) buf[0] = '\0';
    fclose(f);
    step = (unsigned)strtoul(buf, NULL, 10);
    if (step == 720u && g_config.width == 1920u) key = "GAL_HD_STEP_720";
    else if (step == 480u || (step == 720u && g_config.width == 1280u)) key = "GAL_HD_STEP_480";
    else {
        gal_hook_logf("event=config.hd_step result=ignored step=%s frame=%ux%u",
                      buf, g_config.width, g_config.height);
        return;
    }
    if (!parse_hd_step(getenv(key), &w, &h, &mw, &mh, &par) &&
        strcmp(key, "GAL_HD_STEP_720") == 0) {
        key = "GAL_HD_STEP_480";   /* window too large for 720p: straight to 800x480 */
    }
    if (!parse_hd_step(getenv(key), &w, &h, &mw, &mh, &par)) {
        /* No stored geometry (an install from before v1.2.10): try the
         * standard frame's values once more rather than guess. */
        gal_hook_logf("event=config.hd_step result=no_geometry step=%u key=%s frame=%ux%u",
                      step, key, g_config.width, g_config.height);
        return;
    }
    gal_hook_logf("event=config.hd_step result=applied step=%u frame=%ux%u->%ux%u margins=%ux%u->%ux%u pixel_aspect_e4=%u",
                  step, g_config.width, g_config.height, w, h,
                  g_config.margin_width, g_config.margin_height, mw, mh, par);
    g_config.width = w;
    g_config.height = h;
    g_config.margin_width = mw;
    g_config.margin_height = mh;
    g_config.pixel_aspect_ratio_e4 = par;
}

int gal_hook_init(const gal_secondary_config *config)
{
    const char *value;

    /* Before anything reads the environment. */
    load_config_file();
    value = getenv("GAL_DUALSCREEN_OUTPUT");
    if (value == NULL || *value == '\0' || strcmp(value, "withhold") == 0) {
        g_output_mode = GAL_OUTPUT_WITHHOLD;
    } else if (strcmp(value, "gal") == 0) {
        g_output_mode = GAL_OUTPUT_GAL;
    } else {
        gal_hook_logf("event=config.output result=unknown value=%s fallback=withhold", value);
        g_output_mode = GAL_OUTPUT_WITHHOLD;
    }
    g_focus_mirror = environment_flag("GAL_DUALSCREEN_FOCUS_MIRROR");
    g_fix_on[HOOK_FIX_HELPER_INIT_GUARD] =
        environment_flag_default_on("GAL_FIX_HELPER_INIT_GUARD");
    g_fix_on[HOOK_FIX_FOCUS_CONTROL] =
        environment_flag_default_on("GAL_FOCUS_CONTROL") &&
        g_output_mode == GAL_OUTPUT_WITHHOLD &&
        environment_flag_default_on("GAL_STREAM_ENABLE");
    g_fix_on[HOOK_FIX_ACK_RENDERED_ONLY] =
        environment_flag_default_on("GAL_FIX_ACK_RENDERED_ONLY") &&
        g_fix_on[HOOK_FIX_FOCUS_CONTROL];
    g_fix_on[HOOK_FIX_NO_IDR_REPLAY] =
        environment_flag_default_on("GAL_FIX_NO_IDR_REPLAY") &&
        g_fix_on[HOOK_FIX_FOCUS_CONTROL];
    g_fix_on[HOOK_FIX_STREAM_TIMING] =
        environment_flag_default_on("GAL_FIX_STREAM_TIMING");
    g_fix_on[HOOK_FIX_PLAYER_LOG] =
        environment_flag_default_on("GAL_FIX_PLAYER_LOG");
    g_fix_on[HOOK_FIX_ORPHAN_RESTORE] =
        environment_flag_default_on("GAL_FIX_ORPHAN_RESTORE");
    value = getenv("GAL_FOCUS_START");
    g_focus_start_native = !(value != NULL && strcmp(value, "stock") == 0);
    g_focus_wait_kombi = environment_flag_default_on("GAL_FOCUS_WAIT_KOMBI");
    /*
     * The phone sends a cluster frame only while fewer than this many are
     * unACKed, and the player ACKs a frame once it is drawn. When the phone
     * draws faster than the 720p decoder keeps up with (about 20-28 pictures
     * a second on the Superb), every frame in flight waits in front of the
     * decoder: 8 meant up to 8 x 40-50 ms behind the centre screen. 4 still
     * keeps the decoder busy (a frame's round trip is well under 4 decodes).
     */
    value = getenv("GAL_ACK_EVERY_FRAME");
    g_ack_every_frame = (value != NULL && strcmp(value, "1") == 0);
    if (g_ack_every_frame) g_max_unacked = 4u;
    value = getenv("GAL_SECONDARY_MAX_UNACKED");
    if (value != NULL && *value != '\0') {
        unsigned long n = strtoul(value, NULL, 10);
        if (n >= 1ul && n <= 16ul) g_max_unacked = (unsigned)n;
        else gal_hook_logf("event=config.max_unacked result=invalid value=%s using=%u",
                           value, g_max_unacked);
    }

    if (config != NULL) {
        unsigned i;
        g_config = *config;
        g_view_default = config->active_view < GAL_VC_VIEW_COUNT ?
            (int)config->active_view : VIEW_CLASSIC;
        for (i = 0u; i < GAL_VC_VIEW_COUNT; ++i) {
            if (config->view_insets[i].configured) {
                g_view_raw[i][0] = config->view_insets[i].top;
                g_view_raw[i][1] = config->view_insets[i].bottom;
                g_view_raw[i][2] = config->view_insets[i].left;
                g_view_raw[i][3] = config->view_insets[i].right;
                g_view_set[i] = 1;
                if (i != GAL_VC_VIEW_CLASSIC) g_views_on = 1;
            }
        }
        if (g_view_default != VIEW_CLASSIC && !g_view_set[g_view_default])
            g_view_default = VIEW_CLASSIC;
    } else {
        load_environment();
    }
    apply_hd_step();
    /*
     * DPI and insets are set for the margin band. With pixels wider than tall
     * (CLUSTERMAP_FULL_FRAME) the phone draws a wider display of square
     * pixels, 800 x ratio by 480, and squeezes it into the frame: on the car
     * (AMDFX60's Skoda, whose fork this is from) the map came out the same
     * shape but zoomed out, every pixel of it smaller on the cluster by the
     * ratio. So DPI and all four insets are scaled up by it: the map keeps
     * its scale and the turn card its place, and the extra lines go into
     * detail instead of more map. 10000 (square, the margin band) changes
     * nothing.
     *
     * The configured insets count from the edge of the whole frame, the
     * band's margins included (91 lines top and bottom on 1010x376). Full
     * frame has no margins, so those lines are taken off top and bottom
     * before scaling; the safe area then keeps the same share of the window
     * as in margin mode. The band height follows from the ratio: 800 * 10000
     * / ratio lines, rounded to even as the installer does.
     *
     * Only ratios above 10000 (windows wider than 5:3). The installer never
     * asks for less, and on a narrower window full frame keeps the margin
     * band's scale, so DPI and insets would need no change.
     */
    if (g_config.pixel_aspect_ratio_e4 > 10000u &&
        g_config.pixel_aspect_ratio_e4 <= 80000u && g_config.dpi <= 0x3fffu &&
        g_config.insets_top <= 0x3fffu && g_config.insets_bottom <= 0x3fffu &&
        g_config.insets_left <= 0x3fffu && g_config.insets_right <= 0x3fffu) {
        unsigned par = g_config.pixel_aspect_ratio_e4;
        unsigned dpi = g_config.dpi;
        unsigned top = g_config.insets_top, bottom = g_config.insets_bottom;
        unsigned left = g_config.insets_left, right = g_config.insets_right;
        unsigned band_margin_half = (480u - 2u * ((2400000u + par / 2u) / par)) / 2u;
        unsigned band_top = top > band_margin_half ? top - band_margin_half : 0u;
        unsigned band_bottom = bottom > band_margin_half ? bottom - band_margin_half : 0u;
        g_config.dpi = (dpi * par + 5000u) / 10000u;
        g_config.insets_top = (band_top * par + 5000u) / 10000u;
        g_config.insets_bottom = (band_bottom * par + 5000u) / 10000u;
        g_config.insets_left = (left * par + 5000u) / 10000u;
        g_config.insets_right = (right * par + 5000u) / 10000u;
        g_insets_xform = INSETS_FULL_FRAME;
        gal_hook_logf("event=config.full_frame result=scaled pixel_aspect_e4=%u band_margin=%u dpi=%u->%u insets=%u,%u,%u,%u->%u,%u,%u,%u",
                      par, 2u * band_margin_half, dpi, g_config.dpi, top, bottom, left, right,
                      g_config.insets_top, g_config.insets_bottom,
                      g_config.insets_left, g_config.insets_right);
        unsigned i;
        for (i = 0u; i < GAL_VC_VIEW_COUNT; ++i) {
            if (g_config.view_insets[i].configured) {
                unsigned t = g_config.view_insets[i].top, b = g_config.view_insets[i].bottom;
                unsigned l = g_config.view_insets[i].left, r = g_config.view_insets[i].right;
                unsigned bt = t > band_margin_half ? t - band_margin_half : 0u;
                unsigned bb = b > band_margin_half ? b - band_margin_half : 0u;
                g_config.view_insets[i].top = (bt * par + 5000u) / 10000u;
                g_config.view_insets[i].bottom = (bb * par + 5000u) / 10000u;
                g_config.view_insets[i].left = (l * par + 5000u) / 10000u;
                g_config.view_insets[i].right = (r * par + 5000u) / 10000u;
            }
        }
    }
    g_enabled = environment_flag("GAL_DUALSCREEN_ENABLE");
    g_debug = environment_flag("GAL_DUALSCREEN_DEBUG");
    g_second_sink = environment_flag_default_on("GAL_DUALSCREEN_SECOND_SINK");
    g_inject_meta = environment_flag_default_on("GAL_DUALSCREEN_INJECT_META");
    value = getenv("GAL_DUALSCREEN_AAP_MINOR");
    g_aap_minor_overridden = (value != NULL && *value != '\0');
    g_aap_minor = g_aap_minor_overridden ?
        (unsigned)strtoul(value, NULL, 10) : 2u;
    if (g_aap_minor > 255u) { g_aap_minor = 2u; g_aap_minor_overridden = 0; }
    g_cluster_input = environment_flag_default_on("GAL_DUALSCREEN_CLUSTER_INPUT");
    emergency_off_check();

    if (!((g_config.width == 800u && g_config.height == 480u) ||
          (g_config.width == 1280u && g_config.height == 720u) ||
          (g_config.width == 1920u && g_config.height == 1080u))) {
        gal_hook_logf("event=config.resolution result=pinned requested=%ux%u using=800x480 reason=unsupported_frame_size",
                      g_config.width, g_config.height);
        g_config.width = 800u;
        g_config.height = 480u;
    }
    {
        int hd_mode = g_config.width > 800u || g_config.height > 480u;
        if (hd_mode) {
            if (g_config.margin_width > g_config.width - 320u ||
                g_config.margin_height > g_config.height - 160u) {
                gal_hook_logf("event=config.margins result=dropped margins=%ux%u frame=%ux%u reason=visible_area_too_small",
                              g_config.margin_width, g_config.margin_height,
                              g_config.width, g_config.height);
                g_config.margin_width = 0u;
                g_config.margin_height = 0u;
            }
        } else {
            g_config.margin_width &= ~1u;
            g_config.margin_height &= ~1u;
        }
    }
    if (g_config.width > 800u && g_config.pixel_aspect_ratio_e4 <= 10000u) {
        unsigned visible_width = g_config.width - g_config.margin_width;
        unsigned visible_height = g_config.height - g_config.margin_height;
        unsigned factor = (visible_width * 480u > visible_height * 800u) ?
            (visible_width * 10000u + 400u) / 800u :
            (visible_height * 10000u + 240u) / 480u;
        unsigned dpi = g_config.dpi;
        unsigned top = g_config.insets_top, bottom = g_config.insets_bottom;
        unsigned left = g_config.insets_left, right = g_config.insets_right;
        if (dpi > 0x3fffu ||
            !gal_hd_frame_translate_insets(
                g_config.width, g_config.height,
                g_config.margin_width, g_config.margin_height,
                top, bottom, left, right,
                &g_config.insets_top, &g_config.insets_bottom,
                &g_config.insets_left, &g_config.insets_right)) {
            errno = EINVAL;
            gal_hook_logf("event=config.invalid reason=hd_insets_out_of_range frame=%ux%u margins=%ux%u insets=%u,%u,%u,%u",
                          g_config.width, g_config.height,
                          g_config.margin_width, g_config.margin_height,
                          top, bottom, left, right);
            return -1;
        }
        g_insets_xform = INSETS_HD;
        if (g_config.width != 1920u)
            g_config.dpi = (dpi * factor + 5000u) / 10000u;
        gal_hook_logf("event=config.hd_frame result=translated frame=%ux%u visible=%ux%u dpi_factor_e4=%u dpi=%u->%u viewport_insets=%u,%u,%u,%u crop_offsets=%u,%u,%u,%u stream_insets=%u,%u,%u,%u",
                      g_config.width, g_config.height, visible_width, visible_height,
                      factor, dpi, g_config.dpi, top, bottom, left, right,
                      g_config.margin_height / 2u,
                      g_config.margin_height - g_config.margin_height / 2u,
                      g_config.margin_width / 2u,
                      g_config.margin_width - g_config.margin_width / 2u,
                      g_config.insets_top, g_config.insets_bottom,
                      g_config.insets_left, g_config.insets_right);
    }
    apply_fit();
    /*
     * Width and height are pinned above and can no longer be zero, so this
     * is now purely an fps check -- and the firmware's own gal.json says
     * "Supported framerates are 30 or 60 fps". Anything else is not a
     * gentle degradation: the hook matches the primary's configuration
     * table on (resolution, fps) to build the secondary's entry, so an
     * unsupported rate makes that lookup fail and the secondary sink is
     * never built at all, reported only as no_matching_800x480_fps.
     * Rejecting it here says so plainly instead.
     */
    if (g_config.fps != 30u && g_config.fps != 60u) {
        errno = EINVAL;
        gal_hook_logf("event=config.invalid reason=unsupported_fps fps=%u supported=30,60",
                      g_config.fps);
        return -1;
    }

    /*
     * Open the forwarding listener now rather than lazily on the first
     * secondary frame. The consumer is a separate process the user starts
     * by hand, and if nothing is listening until frames already flow, that
     * process fails to connect and exits before there is anything to
     * connect to. Opening at init lets it attach at any time and simply
     * wait.
     */
    if (environment_flag_default_on("GAL_STREAM_ENABLE")) {
        (void)vc_stream_out_open();
    }

    if (g_views_on) {
        unsigned i;
        g_view_ins[VIEW_CLASSIC][0] = g_config.insets_top;
        g_view_ins[VIEW_CLASSIC][1] = g_config.insets_bottom;
        g_view_ins[VIEW_CLASSIC][2] = g_config.insets_left;
        g_view_ins[VIEW_CLASSIC][3] = g_config.insets_right;
        g_view_set[VIEW_CLASSIC] = 1;
        for (i = 1u; i < VIEW_COUNT; ++i) {
            if (g_view_set[i] && !g_fit_set[i] &&
                !view_translate(g_view_raw[i][0], g_view_raw[i][1], g_view_raw[i][2], g_view_raw[i][3],
                                g_view_ins[i])) {
                gal_hook_logf("event=views.invalid view=%s insets=%u,%u,%u,%u reason=out_of_range",
                              g_view_names[i], g_view_raw[i][0], g_view_raw[i][1],
                              g_view_raw[i][2], g_view_raw[i][3]);
                g_view_set[i] = 0;
                if (g_view_default == (int)i) g_view_default = VIEW_CLASSIC;
            }
        }
        if (g_view_default != VIEW_CLASSIC) {
            g_config.insets_top = g_view_ins[g_view_default][0];
            g_config.insets_bottom = g_view_ins[g_view_default][1];
            g_config.insets_left = g_view_ins[g_view_default][2];
            g_config.insets_right = g_view_ins[g_view_default][3];
        }
        gal_hook_logf("event=views result=on default=%s classic=%u,%u,%u,%u large=%s%u,%u,%u,%u sport=%s%u,%u,%u,%u",
                      g_view_names[g_view_default],
                      g_view_ins[0][0], g_view_ins[0][1], g_view_ins[0][2], g_view_ins[0][3],
                      g_view_set[1] ? "" : "off:", g_view_ins[1][0], g_view_ins[1][1], g_view_ins[1][2], g_view_ins[1][3],
                      g_view_set[2] ? "" : "off:", g_view_ins[2][0], g_view_ins[2][1], g_view_ins[2][2], g_view_ins[2][3]);
    }
    if (!g_config.view_insets[GAL_VC_VIEW_CLASSIC].configured) {
        g_config.view_insets[GAL_VC_VIEW_CLASSIC].top = g_config.insets_top;
        g_config.view_insets[GAL_VC_VIEW_CLASSIC].bottom = g_config.insets_bottom;
        g_config.view_insets[GAL_VC_VIEW_CLASSIC].left = g_config.insets_left;
        g_config.view_insets[GAL_VC_VIEW_CLASSIC].right = g_config.insets_right;
        g_config.view_insets[GAL_VC_VIEW_CLASSIC].configured = 1;
    }
    for (unsigned i = 0u; i < VIEW_COUNT; ++i) {
        if (g_view_set[i]) {
            g_config.view_insets[i].top = g_view_ins[i][0];
            g_config.view_insets[i].bottom = g_view_ins[i][1];
            g_config.view_insets[i].left = g_view_ins[i][2];
            g_config.view_insets[i].right = g_view_ins[i][3];
            g_config.view_insets[i].configured = 1;
        }
    }
    g_config.active_view = (gal_vc_view)g_view_default;
    g_initialized = 1;
    gal_hook_logf(
        "event=init build=%s enabled=%d debug=%d second_sink=%d inject_meta=%d aap_minor=%u cluster_input=%d width=%u height=%u fps=%u dpi=%u insets=%u,%u,%u,%u ui_theme=%u viewing_distance=%u pixel_aspect_e4=%u qnx_displayable=%u vc_display=%u context=%u aap_display=%u service=%s",
        GAL_HOOK_BUILD, g_enabled, g_debug, g_second_sink, g_inject_meta, g_aap_minor, g_cluster_input, g_config.width, g_config.height, g_config.fps,
        g_config.dpi,
        g_config.insets_top, g_config.insets_bottom, g_config.insets_left, g_config.insets_right,
        g_config.ui_theme,
        g_config.viewing_distance, g_config.pixel_aspect_ratio_e4,
        g_config.displayable_id, g_config.vc_display, g_config.context_id,
        g_config.display_id, g_config.service_id == 0u ? "auto" : "fixed");
    gal_hook_logf("event=fix.config helper_init_guard=%d focus_control=%d focus_start=%s focus_wait_kombi=%d ack_rendered_only=%d no_idr_replay=%d stream_timing=%d player_log=%d orphan_restore=%d output=%s max_unacked=%u ack_every_frame=%d",
                  g_fix_on[HOOK_FIX_HELPER_INIT_GUARD],
                  g_fix_on[HOOK_FIX_FOCUS_CONTROL],
                  g_focus_start_native ? "native" : "stock",
                  g_focus_wait_kombi,
                  g_fix_on[HOOK_FIX_ACK_RENDERED_ONLY],
                  g_fix_on[HOOK_FIX_NO_IDR_REPLAY],
                  g_fix_on[HOOK_FIX_STREAM_TIMING],
                  g_fix_on[HOOK_FIX_PLAYER_LOG],
                  g_fix_on[HOOK_FIX_ORPHAN_RESTORE],
                  gal_hook_output_mode_name(), g_max_unacked, g_ack_every_frame);
    return 0;
}

int gal_hook_is_enabled(void) { return g_enabled; }
int gal_hook_second_sink_enabled(void) { return g_second_sink; }
int gal_hook_inject_meta_enabled(void) { return g_inject_meta; }
unsigned gal_hook_aap_minor(void) { return g_aap_minor; }
int gal_hook_aap_minor_overridden(void) { return g_aap_minor_overridden; }
int gal_hook_cluster_input_enabled(void) { return g_cluster_input; }

int gal_hook_output_mode(void)
{
    return g_output_mode;
}

/*
 * Focus mirroring defaults OFF. It copied the primary's focus mode onto the
 * cluster sink, which on the car overwrote the cluster's own grant with
 * "not projected" and made the phone stop the stream. Set
 * GAL_DUALSCREEN_FOCUS_MIRROR=1 to restore the old behaviour for comparison.
 */
/*
 * Tag GAL's own main InputSourceService with display id 0. Default ON: a
 * two-display declaration in which only one input service names its display
 * is the leading explanation for the phone sending no video to either
 * screen. Set GAL_DUALSCREEN_MAIN_INPUT_ID=0 to bisect it back out.
 */
int gal_hook_main_input_id_enabled(void)
{
    return environment_flag_default_on("GAL_DUALSCREEN_MAIN_INPUT_ID");
}

int gal_hook_focus_mirror_enabled(void)
{
    return g_focus_mirror;
}

int gal_hook_frame_ack_enabled(void)
{
    return environment_flag_default_on("GAL_DUALSCREEN_ACK");
}

const char *gal_hook_output_mode_name(void)
{
    return gal_hook_output_mode() == GAL_OUTPUT_WITHHOLD ? "withhold" : "gal";
}
int gal_hook_is_debug(void) { return g_debug; }
const gal_secondary_config *gal_hook_config(void) { return &g_config; }

int gal_hook_views_enabled(void) { return g_views_on; }

/* Raw insets -> as sent, the way GAL_SECONDARY_INSETS was translated. */
static int view_translate(unsigned t, unsigned b, unsigned l, unsigned r, unsigned out[4])
{
    if (t > 0x3fffu || b > 0x3fffu || l > 0x3fffu || r > 0x3fffu) return 0;
    if (g_insets_xform == INSETS_FULL_FRAME) {
        unsigned par = g_config.pixel_aspect_ratio_e4;
        unsigned half = (480u - 2u * ((2400000u + par / 2u) / par)) / 2u;
        out[0] = ((t > half ? t - half : 0u) * par + 5000u) / 10000u;
        out[1] = ((b > half ? b - half : 0u) * par + 5000u) / 10000u;
        out[2] = (l * par + 5000u) / 10000u;
        out[3] = (r * par + 5000u) / 10000u;
        return 1;
    }
    if (g_insets_xform == INSETS_HD)
        return gal_hd_frame_translate_insets(g_config.width, g_config.height,
                                             g_config.margin_width, g_config.margin_height,
                                             t, b, l, r, &out[0], &out[1], &out[2], &out[3]);
    out[0] = t; out[1] = b; out[2] = l; out[3] = r;
    return 1;
}

/* One fit line -> insets as sent, for the frame chosen above. 0: not used. */
static int fit_translate(const char *value, unsigned out[4], const char **why)
{
    unsigned w, h, ww, wh, m[4];
    const char *window = getenv("GAL_PLAYER_WINDOW");

    *why = "not_understood";
    if (sscanf(value, "%ux%u:%u,%u,%u,%u", &w, &h, &m[0], &m[1], &m[2], &m[3]) != 6) return 0;
    *why = "other_window";
    if (window == NULL || sscanf(window, "%ux%u", &ww, &wh) != 2 || ww != w || wh != h) return 0;
    *why = "crop_rows_set";
    if ((getenv("GAL_CROP_TOP") != NULL && strtoul(getenv("GAL_CROP_TOP"), NULL, 10) != 0ul) ||
        (getenv("GAL_CROP_BOTTOM") != NULL && strtoul(getenv("GAL_CROP_BOTTOM"), NULL, 10) != 0ul)) return 0;
    *why = "out_of_range";
    return gal_fit_translate(g_insets_xform == INSETS_HD ? GAL_FIT_HD :
                             g_insets_xform == INSETS_FULL_FRAME ? GAL_FIT_FULL : GAL_FIT_BAND,
                             w, h, m, g_config.width, g_config.height,
                             g_config.margin_width, g_config.margin_height, out);
}

static void apply_fit(void)
{
    unsigned i, out[4];
    const char *value, *why;

    for (i = 0u; i < VIEW_COUNT; ++i) {
        value = getenv(g_fit_keys[i]);
        if (value == NULL || value[0] == '\0') continue;
        if (!fit_translate(value, out, &why)) {
            gal_hook_logf("event=views.fit view=%s result=ignored reason=%s value=%s", g_view_names[i], why, value);
            continue;
        }
        gal_hook_logf("event=views.fit view=%s result=used value=%s insets=%u,%u,%u,%u",
                      g_view_names[i], value, out[0], out[1], out[2], out[3]);
        if (i == VIEW_CLASSIC) {
            g_config.insets_top = out[0]; g_config.insets_bottom = out[1];
            g_config.insets_left = out[2]; g_config.insets_right = out[3];
        } else {
            memcpy(g_view_ins[i], out, sizeof out);
            g_fit_set[i] = 1;
            g_view_set[i] = 1;
            g_views_on = 1;
        }
    }
    /* The view the cockpit shows now: gal starts anew with every phone, and
     * the view watcher only reports changes. */
    if ((g_fit_set[VIEW_LARGE] || g_fit_set[VIEW_SPORT]) && getenv("GAL_SECONDARY_DEFAULT_VIEW") == NULL) {
        char buf[16];
        FILE *f = fopen(VIEW_STATE_FILE, "r");
        if (f != NULL) {
            if (fgets(buf, (int)sizeof buf, f) == NULL) buf[0] = '\0';
            fclose(f);
            buf[strcspn(buf, "\r\n ")] = '\0';
            for (i = 0u; i < VIEW_COUNT; ++i)
                if (strcmp(buf, g_view_names[i]) == 0 && (i == VIEW_CLASSIC || g_view_set[i]))
                    g_view_default = (int)i;
        }
    }
}

static int view_send(const unsigned ins[4], const char *what)
{
    int rc;
    g_config.insets_top = ins[0];
    g_config.insets_bottom = ins[1];
    g_config.insets_left = ins[2];
    g_config.insets_right = ins[3];
    rc = gal_video_send_ui_config(ins[0], ins[1], ins[2], ins[3], g_config.ui_theme);
    gal_hook_logf("event=views.switch to=%s insets=%u,%u,%u,%u result=%s",
                  what, ins[0], ins[1], ins[2], ins[3], rc == 0 ? "sent" : "not_sent");
    return rc;
}

/* GAL_PLAYER_NVSS_SURVIVE's "ui" keyframe request: the UiConfig the session
 * already has, sent again. */
int gal_hook_resend_ui_config(void)
{
    return gal_video_send_ui_config(g_config.insets_top, g_config.insets_bottom,
                                    g_config.insets_left, g_config.insets_right,
                                    g_config.ui_theme);
}

/* One line from /tmp/gal_view: a view's name, or top,bottom,left,right. */
int gal_hook_view_command(const char *line)
{
    unsigned i, t, b, l, r, ins[4];
    if (!g_views_on || line == NULL) return -1;
    for (i = 0u; i < VIEW_COUNT; ++i)
        if (strcmp(line, g_view_names[i]) == 0) {
            if (!g_view_set[i]) {
                gal_hook_logf("event=views.switch to=%s result=not_configured", g_view_names[i]);
                return -1;
            }
            g_config.active_view = (gal_vc_view)i;
            return view_send(g_view_ins[i], g_view_names[i]);
        }
    if (sscanf(line, "%u,%u,%u,%u", &t, &b, &l, &r) == 4 && view_translate(t, b, l, r, ins))
        return view_send(ins, "live");
    gal_hook_logf("event=views.command result=not_understood");
    return -1;
}

static pid_t g_main_pid = 0;

static void gal_hook_set_owner_pid(void)
{
    const char *owner = getenv("GAL_HOOK_OWNER_PID");
    char value[32];
    char *end = NULL;
    long parsed;

    if (owner != NULL && *owner != '\0') {
        parsed = strtol(owner, &end, 10);
        if (end != owner && *end == '\0' && parsed > 0) {
            g_main_pid = (pid_t)parsed;
            return;
        }
    }

    g_main_pid = getpid();
    (void)snprintf(value, sizeof(value), "%ld", (long)g_main_pid);
    (void)setenv("GAL_HOOK_OWNER_PID", value, 1);
}

/* QNX loads shared objects without requiring a custom entry point. */
__attribute__((constructor))
static void gal_hook_constructor(void)
{
    if (g_main_pid == 0) gal_hook_set_owner_pid();
    /*
     * fix=helper_init_guard. Processes GAL spawns inherit LD_PRELOAD and
     * GAL_HOOK_OWNER_PID; vc_player_start's system("slay ...") runs sh and
     * slay with both. Each ran a full hook init and probed
     * /tmp/gal_video.sock. On 2026-09-15 (t=170.018) sh's probe connected,
     * slay's was refused, remove_stale_socket took that for a stale path, and
     * slay unlinked and rebound it: every later player reached gal_ack.sock
     * but never the video socket. Read straight from the environment, which
     * already holds the values GAL applied from the config file.
     */
    if (getpid() != g_main_pid &&
        environment_flag_default_on("GAL_FIX_HELPER_INIT_GUARD")) {
        gal_hook_logf("event=init result=skipped reason=helper_process owner_pid=%ld fix=helper_init_guard",
                      (long)g_main_pid);
        return;
    }
    (void)gal_hook_init(NULL);
}

__attribute__((destructor))
static void gal_hook_destructor(void)
{
    if (g_main_pid != 0 && getpid() != g_main_pid) {
        /*
         * Do not tear down sockets, player, or log file from a child process!
         * When gal or smartphone_integrator spawns helper binaries or slay,
         * their C runtimes invoke shared library destructors on exit.
         */
        return;
    }
    fc_shutdown();
    gal_nav_rgd_exit();
    /* gal is exiting: no pings left to answer, so let the player put the
     * Kombi map back itself. */
    vc_player_stop_wait(3000);
    vc_stream_out_close();
    if (g_log_fd >= 0) {
        close(g_log_fd);
        g_log_fd = -1;
    }
}
