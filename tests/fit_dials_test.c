/* Margins in cockpit pixels to insets, in the three ways a frame is shown. */
#include "../src/fit_dials.h"
#include <assert.h>
#include <string.h>

static void is(const unsigned o[4], unsigned t, unsigned b, unsigned l, unsigned r)
{
    assert(o[0] == t && o[1] == b && o[2] == l && o[3] == r);
}

int main(void)
{
    static const unsigned a3_classic[4] = {75u, 80u, 490u, 490u};
    static const unsigned a3_sport[4] = {75u, 80u, 14u, 966u};
    static const unsigned vw[4] = {105u, 27u, 354u, 354u};
    static const unsigned none[4] = {0u, 0u, 0u, 0u};
    static const unsigned narrow[4] = {0u, 0u, 700u, 700u};
    unsigned o[4];

    /* 1440x455 in 1920x1080: 1:1, behind margins of 312/313 and 240/240 */
    assert(gal_fit_translate(GAL_FIT_HD, 1440u, 455u, a3_sport, 1920u, 1080u, 480u, 625u, o));
    is(o, 387u, 393u, 254u, 1206u);
    /* 1440x455 in 800x480 less 228 lines */
    assert(gal_fit_translate(GAL_FIT_BAND, 1440u, 455u, a3_classic, 800u, 480u, 0u, 228u, o));
    is(o, 156u, 158u, 272u, 272u);
    assert(gal_fit_translate(GAL_FIT_BAND, 1440u, 455u, none, 800u, 480u, 0u, 228u, o));
    is(o, 114u, 114u, 0u, 0u);
    /* 1010x376 full frame: 480 lines, 1289 across, margin count 0 */
    assert(gal_fit_translate(GAL_FIT_FULL, 1010u, 376u, vw, 800u, 480u, 0u, 0u, o));
    is(o, 134u, 34u, 452u, 452u);
    /* The same window, band: 182 lines of margin */
    assert(gal_fit_translate(GAL_FIT_BAND, 1010u, 376u, vw, 800u, 480u, 0u, 182u, o));
    is(o, 174u, 112u, 280u, 280u);
    assert(!gal_fit_translate(GAL_FIT_BAND, 1440u, 455u, narrow, 800u, 480u, 0u, 228u, o));
    assert(!gal_fit_translate(GAL_FIT_BAND, 0u, 0u, none, 800u, 480u, 0u, 0u, o));
    return 0;
}
