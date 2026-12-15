/*
 * libclustermap_dm.so: the cockpit map follows the car's own map (Audi TT 8S
 * P5098 and R8 P5099, which run the same software; CLUSTERMAP_DM_FOLLOW=1,
 * off by default, not car-tested yet).
 *
 * Loaded into the display manager (/eso/bin/apps/displaymanager) by one line
 * of /etc/boot/startup.sh that the installer adds and the uninstall removes.
 * The HMI places and fades its map (displayables 19, 39 and 51) with the
 * display manager's DSI calls setPosition and setOpacity; on these cars the
 * map moves with the cockpit view (full, Sport, Classic). This library sees
 * those calls and:
 *   - writes the view the map is in to /tmp/clustermap_view (state) and
 *     /tmp/gal_view (event), which the Android Auto hook and the CarPlay map
 *     already follow (per-view insets, CLUSTERMAP_CARPLAY_VIEW_AREAS);
 *   - while our picture is up (/tmp/clustermap_shown, written by the player),
 *     gives our displayable the same position and opacity, so it moves and
 *     fades with the car's map.
 * Every call is passed on to the display manager unchanged first.
 *
 * How (research/displaymanager/STEP1_TT_R8.md): the DSI handlers are entries
 * of a table in the program's writable data. The constructor checks that the
 * program is this exact display manager (each table entry and the first
 * instructions of each handler hold the expected values) and only then swaps
 * two entries. Any difference, an off file, or any other process: nothing is
 * changed. No code of the display manager is patched or copied.
 *
 * Crash guard: the boot line arms /mnt/persist/clustermap_dm.boots and loads
 * this library at most three boots in a row without a confirmation; this
 * library confirms (removes the file) once the display manager has run with
 * it for CONFIRM_AFTER_S seconds and passed a call through. Firmware updates
 * (RUN_MODE swdl) never load it.
 */
#include <errno.h>
#include <fcntl.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#define DM_EXE          "/eso/bin/apps/displaymanager"
#define CONF_PATH       "/mnt/system/clustermap/dm_follow.conf"
#define OFF_PATH        "/mnt/system/clustermap/off"
#define BOOTS_PATH      "/mnt/persist/clustermap_dm.boots"
#define SHOWN_PATH      "/tmp/clustermap_shown"
#define VIEW_STATE      "/tmp/clustermap_view"
#define VIEW_EVENT      "/tmp/gal_view"
#define LOG_PATH        "/tmp/clustermap_dm.log"
#define DEBUG_PATH      "/tmp/clustermap_dm_debug"
#define LOG_MAX         (64 * 1024)
#define CONFIRM_AFTER_S 45

/* MHI2_ER_AU43X_P5098_MU1339 = MHI2_ER_AU62X_P5099_MU1340 displaymanager
 * (589341 bytes). The DSIDisplayManagement table, in the interface's order. */
#define SLOT_BASE        0x0018d1b8u
#define SLOT_SET_OPACITY 2
#define SLOT_SET_POS     4
static const uint32_t k_slots[6] = {
    0x00114c84u, /* declareContexts */
    0x00114bf0u, /* switchContext */
    0x00114b68u, /* setOpacity(displayable, display, opacity) */
    0x00113c30u, /* fadeToOpacity: not implemented by this firmware */
    0x00114ae0u, /* setPosition(displayable, display, x, y) */
    0x00114a78u, /* getExtents */
};
/* The first three instructions of setOpacity and setPosition. */
static const uint32_t k_head_opacity[3] = { 0xe92d41f0u, 0xe59f406cu, 0xe1a05000u };
static const uint32_t k_head_pos[3]     = { 0xe92d41f0u, 0xe59f406cu, 0xe1a05000u };

typedef void (*opacity_fn)(void *self, int displayable, int display, int opacity);
typedef void (*position_fn)(void *self, int displayable, int display, int x, int y);

static opacity_fn  g_orig_opacity;
static position_fn g_orig_position;

#define VIEW_COUNT 3
static const char *const k_view_names[VIEW_COUNT] = { "large", "sport", "classic" };
static int g_map = 19; /* map viewer; 39 and 51 are placed with it */
static int g_ours = 3;
static int g_view_x[VIEW_COUNT] = { 360, 100, 498 }; /* R8 1440x540, tayler-king */
static int g_view_tol = 40;
static int g_move = 1;
static int g_dx, g_dy;
static int g_view = -1;
static int g_confirmed;
static time_t g_start;

/* Seconds on a clock the car's time setting does not move. */
static time_t mono_s(void)
{
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) return 0;
    return ts.tv_sec;
}

static void dm_log(const char *fmt, ...)
{
    struct stat st;
    char line[256];
    va_list ap;
    int n, fd;

    if (stat(LOG_PATH, &st) == 0 && st.st_size > LOG_MAX) return;
    va_start(ap, fmt);
    n = vsnprintf(line, sizeof line - 1, fmt, ap);
    va_end(ap);
    if (n < 0) return;
    if (n > (int)sizeof line - 2) n = (int)sizeof line - 2;
    line[n++] = '\n';
    fd = open(LOG_PATH, O_WRONLY | O_CREAT | O_APPEND, 0644);
    if (fd < 0) return;
    (void)write(fd, line, (size_t)n);
    close(fd);
}

static int debug_on(void) { return access(DEBUG_PATH, F_OK) == 0; }

/* Small "key numbers" file; unknown lines are ignored, values are range-checked. */
static void read_conf(void)
{
    char buf[128];
    FILE *f = fopen(CONF_PATH, "r");

    if (f == NULL) return;
    while (fgets(buf, sizeof buf, f) != NULL) {
        int a = 0, b = 0;
        if (sscanf(buf, "ours %d", &a) == 1 && a > 0 && a < 1000) g_ours = a;
        else if (sscanf(buf, "map %d", &a) == 1 && a > 0 && a < 1000) g_map = a;
        else if (sscanf(buf, "large %d", &a) == 1 && a >= 0 && a < 4096) g_view_x[0] = a;
        else if (sscanf(buf, "sport %d", &a) == 1 && a >= 0 && a < 4096) g_view_x[1] = a;
        else if (sscanf(buf, "classic %d", &a) == 1 && a >= 0 && a < 4096) g_view_x[2] = a;
        else if (sscanf(buf, "tolerance %d", &a) == 1 && a >= 0 && a < 1000) g_view_tol = a;
        else if (sscanf(buf, "move %d", &a) == 1) g_move = a != 0;
        else if (sscanf(buf, "offset %d %d", &a, &b) == 2 && a > -2000 && a < 2000 && b > -2000 && b < 2000) {
            g_dx = a;
            g_dy = b;
        }
    }
    fclose(f);
}

static void write_file(const char *path, const char *text)
{
    char tmp[64];
    int fd;

    snprintf(tmp, sizeof tmp, "%s.dm", path);
    fd = open(tmp, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (fd < 0) return;
    (void)write(fd, text, strlen(text));
    close(fd);
    if (rename(tmp, path) != 0) unlink(tmp);
}

/* After the display manager has run with us for a while and passed a call
 * through: this boot counts as good. */
static void maybe_confirm(void)
{
    if (g_confirmed || mono_s() - g_start < CONFIRM_AFTER_S) return;
    g_confirmed = 1;
    unlink(BOOTS_PATH);
    dm_log("dm_follow: confirmed after %d s", CONFIRM_AFTER_S);
}

static void note_view(int x)
{
    int i, best = -1, dist = g_view_tol + 1;
    char line[16];

    for (i = 0; i < VIEW_COUNT; i++) {
        int d = x > g_view_x[i] ? x - g_view_x[i] : g_view_x[i] - x;
        if (d < dist) {
            dist = d;
            best = i;
        }
    }
    if (best < 0) {
        /* A map position none of the views match (other car, other
         * numbers): log each new one once, so a Save logs from a tester
         * without a shell shows the numbers for CLUSTERMAP_DM_VIEWS_X. */
        static int last_unknown = -100000;
        if (x != last_unknown) {
            last_unknown = x;
            dm_log("dm_follow: map x %d matches no view (CLUSTERMAP_DM_VIEWS_X)", x);
        }
        return;
    }
    if (best == g_view) return;
    g_view = best;
    snprintf(line, sizeof line, "%s\n", k_view_names[best]);
    write_file(VIEW_STATE, line);
    write_file(VIEW_EVENT, line);
    dm_log("dm_follow: view %s (map x %d)", k_view_names[best], x);
}

static void hook_opacity(void *self, int displayable, int display, int opacity)
{
    g_orig_opacity(self, displayable, display, opacity);
    if (debug_on()) dm_log("setOpacity(%d, %d, %d)", displayable, display, opacity);
    if (displayable == g_map && access(SHOWN_PATH, F_OK) == 0)
        g_orig_opacity(self, g_ours, display, opacity);
    maybe_confirm();
}

static void hook_position(void *self, int displayable, int display, int x, int y)
{
    g_orig_position(self, displayable, display, x, y);
    if (debug_on()) dm_log("setPosition(%d, %d, %d, %d)", displayable, display, x, y);
    if (displayable == g_map) {
        note_view(x);
        if (g_move && access(SHOWN_PATH, F_OK) == 0)
            g_orig_position(self, g_ours, display, x + g_dx, y + g_dy);
    }
    maybe_confirm();
}

static int words_are(uint32_t addr, const uint32_t *want, int n)
{
    const volatile uint32_t *p = (const volatile uint32_t *)(uintptr_t)addr;
    int i;
    for (i = 0; i < n; i++)
        if (p[i] != want[i]) return 0;
    return 1;
}

static int in_display_manager(void)
{
    char exe[128];
    ssize_t n;
    int fd = open("/proc/self/exefile", O_RDONLY);

    if (fd < 0) return 0;
    n = read(fd, exe, sizeof exe - 1);
    close(fd);
    if (n <= 0) return 0;
    exe[n] = 0;
    while (n > 0 && (exe[n - 1] == '\n' || exe[n - 1] == 0)) exe[--n] = 0;
    return strcmp(exe, DM_EXE) == 0;
}

__attribute__((constructor)) static void dm_follow_init(void)
{
    volatile uint32_t *slots = (volatile uint32_t *)(uintptr_t)SLOT_BASE;
    long page = sysconf(_SC_PAGESIZE);
    uintptr_t first, last;

    /* The boot line's "on" and anything the display manager starts also see
     * LD_PRELOAD: only the display manager itself goes further. */
    if (!in_display_manager()) return;
    g_start = mono_s();
    if (access(OFF_PATH, F_OK) == 0) {
        dm_log("dm_follow: off (%s)", OFF_PATH);
        return;
    }
    if (!words_are(SLOT_BASE, k_slots, 6) ||
        !words_are(k_slots[SLOT_SET_OPACITY], k_head_opacity, 3) ||
        !words_are(k_slots[SLOT_SET_POS], k_head_pos, 3)) {
        dm_log("dm_follow: not the TT/R8 display manager it was made for, nothing changed");
        return;
    }
    if (page <= 0) page = 4096;
    first = (uintptr_t)SLOT_BASE & ~(uintptr_t)(page - 1);
    last = ((uintptr_t)SLOT_BASE + sizeof k_slots - 1) & ~(uintptr_t)(page - 1);
    if (mprotect((void *)first, (size_t)(last - first) + (size_t)page, PROT_READ | PROT_WRITE) != 0) {
        dm_log("dm_follow: table not writable (errno %d), nothing changed", errno);
        return;
    }
    read_conf();
    g_orig_opacity = (opacity_fn)(uintptr_t)k_slots[SLOT_SET_OPACITY];
    g_orig_position = (position_fn)(uintptr_t)k_slots[SLOT_SET_POS];
    slots[SLOT_SET_OPACITY] = (uint32_t)(uintptr_t)hook_opacity;
    slots[SLOT_SET_POS] = (uint32_t)(uintptr_t)hook_position;
    dm_log("dm_follow: on (ours %d, map %d, views x %d/%d/%d, move %d)",
           g_ours, g_map, g_view_x[0], g_view_x[1], g_view_x[2], g_move);
}
