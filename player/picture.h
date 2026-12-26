/*
 * The phone's picture light or dark, for the Android Auto touchpad cursor.
 *
 * The phone picks its own day or night look (Android Auto's setting can
 * force either, whatever the car says), and it never tells the car. The
 * cockpit's map follows the same look as the main screen, so while frames
 * come into memory here the player measures how bright the picture is: the
 * mean luma of a PICTURE_COLS x PICTURE_ROWS grid, every PICTURE_EVERY_US.
 * It turns light at PICTURE_LIGHT and dark again at PICTURE_DARK (a margin,
 * so a park or a lake on the map does not flip it), and writes PICTURE_FILE,
 * "<1 light, 0 dark> <mean luma 0-255>", when that changes and at least
 * every PICTURE_HEARTBEAT_US. AaTouch uses it while it is fresh; without
 * frames in memory (NvSS draws straight to the cockpit, no phone, the map
 * off) the file gets old and the cursor follows the car's design.
 */

#define PICTURE_FILE "/tmp/clustermap-picture.theme"
#define PICTURE_COLS 32
#define PICTURE_ROWS 16
#define PICTURE_EVERY_US 500000ULL
#define PICTURE_HEARTBEAT_US 2000000ULL
#define PICTURE_LIGHT 130
#define PICTURE_DARK 100

static int g_pictureLight = -1;           /* -1 not measured yet, 0 dark, 1 light */
static uint64_t g_pictureAtUs = 0, g_pictureWrittenUs = 0;

static void picture_note(const uint8_t* y, int w, int h, uint64_t now)
{
    if (!y || w < PICTURE_COLS || h < PICTURE_ROWS)
        return;
    if (g_pictureAtUs && now - g_pictureAtUs < PICTURE_EVERY_US)
        return;
    g_pictureAtUs = now;
    unsigned sum = 0;
    for (int r = 0; r < PICTURE_ROWS; r++) {
        const uint8_t* row = y + (size_t)((2 * r + 1) * h / (2 * PICTURE_ROWS)) * w;
        for (int c = 0; c < PICTURE_COLS; c++)
            sum += row[(2 * c + 1) * w / (2 * PICTURE_COLS)];
    }
    int mean = (int)(sum / (PICTURE_COLS * PICTURE_ROWS));
    int light = g_pictureLight;
    if (light != 1 && mean >= PICTURE_LIGHT)
        light = 1;
    else if (light != 0 && mean <= PICTURE_DARK)
        light = 0;
    else if (light < 0)
        light = mean > (PICTURE_LIGHT + PICTURE_DARK) / 2;
    bool changed = light != g_pictureLight;
    if (changed) {
        LOG("picture: %s (mean luma %d)", light ? "light" : "dark", mean);
        g_pictureLight = light;
    }
    if (changed || now - g_pictureWrittenUs >= PICTURE_HEARTBEAT_US) {
        g_pictureWrittenUs = now;
        FILE* f = fopen(PICTURE_FILE, "w");   /* written in place: /tmp cannot rename on the units */
        if (f) {
            fprintf(f, "%d %d\n", light, mean);
            fclose(f);
        }
    }
}
