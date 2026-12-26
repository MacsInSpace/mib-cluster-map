#ifndef FIT_DIALS_H
#define FIT_DIALS_H
/*
 * CLUSTERMAP_FIT_DIALS: margins in pixels of the cockpit window (top, bottom,
 * left, right) to insets of the frame the phone draws. What an inset counts in
 * depends on how the frame is shown (lib_cluster_frame.sh, gal_hook.c):
 *   GAL_FIT_HD    720p/1080p, shown 1:1: window pixels, after the margins
 *   GAL_FIT_FULL  full frame: the phone's 480 lines of square pixels cover
 *                 the window
 *   GAL_FIT_BAND  800x480 less its margins covers the window
 */
#include "hd_frame_geometry.h"

typedef enum { GAL_FIT_BAND = 0, GAL_FIT_FULL, GAL_FIT_HD } gal_fit_mode;

/* 0: margins that leave less than 160x100 pixels, or do not fit the frame. */
static inline int gal_fit_translate(gal_fit_mode mode, unsigned w, unsigned h, const unsigned m[4],
                                    unsigned frame_w, unsigned frame_h,
                                    unsigned margin_w, unsigned margin_h, unsigned out[4])
{
    unsigned vis_w, vis_h, i;

    if (w < 320u || w > 1920u || h < 160u || h > 1080u) return 0;
    if (m[0] >= h || m[1] >= h || m[2] >= w || m[3] >= w) return 0;
    if (m[0] + m[1] + 100u > h || m[2] + m[3] + 160u > w) return 0;
    if (margin_w >= frame_w || margin_h >= frame_h) return 0;
    if (mode == GAL_FIT_HD)
        return gal_hd_frame_translate_insets(frame_w, frame_h, margin_w, margin_h,
                                             m[0], m[1], m[2], m[3],
                                             &out[0], &out[1], &out[2], &out[3]);
    if (mode == GAL_FIT_FULL) {
        for (i = 0u; i < 4u; ++i) out[i] = (m[i] * 480u + h / 2u) / h;
        return 1;
    }
    vis_w = frame_w - margin_w;
    vis_h = frame_h - margin_h;
    out[0] = margin_h / 2u + (m[0] * vis_h + h / 2u) / h;
    out[1] = margin_h - margin_h / 2u + (m[1] * vis_h + h / 2u) / h;
    out[2] = margin_w / 2u + (m[2] * vis_w + w / 2u) / w;
    out[3] = margin_w - margin_w / 2u + (m[3] * vis_w + w / 2u) / w;
    return 1;
}
#endif
