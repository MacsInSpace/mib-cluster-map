/*
 * GAL_PLAYER_NVSS_SPLIT (player/nvss_split.h): every piece fits the unit
 * decoder's 512,000-byte input buffer, the pieces put back together are the
 * picture, and a piece ends before a start code where there is one.
 *
 *   cc -std=c99 -Wall -Wextra -Werror -Iplayer tests/nvss_split_test.c -o /tmp/ns && /tmp/ns
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "nvss_split.h"

static int failures;
static uint8_t buf[2000000];

static void check(int ok, const char *what)
{
    if (!ok) { ++failures; printf("FAIL: %s\n", what); }
}

/* A picture: NAL units of the given sizes, each after a 4-byte start code;
 * the payload has no start codes of its own (as emulation prevention keeps it). */
static size_t picture(const size_t *nals, unsigned n)
{
    size_t off = 0, i, j;
    unsigned seed = 12345u;
    for (i = 0; i < n; ++i) {
        buf[off++] = 0; buf[off++] = 0; buf[off++] = 0; buf[off++] = 1;
        for (j = 0; j < nals[i]; ++j) {
            seed = seed * 1103515245u + 12345u;
            buf[off++] = (uint8_t)((seed >> 16) | 0x04u);   /* never 0 or 1 */
        }
    }
    return off;
}

static void run(const char *name, const size_t *nals, unsigned n, int want_at_start_codes)
{
    size_t size = picture(nals, n), off = 0, len;
    unsigned pieces = 0;
    int all_fit = 1, at_codes = 1;
    static uint8_t again[2000000];
    while (off < size) {
        len = nvss_split_next(buf, size, off, kNvssSplitMax);
        if (len == 0 || len > kNvssSplitMax) all_fit = 0;
        if (len == 0) break;
        memcpy(again + off, buf + off, len);
        off += len;
        ++pieces;
        if (off < size && !(buf[off] == 0 && buf[off + 1] == 0 &&
                            (buf[off + 2] == 1 || (buf[off + 2] == 0 && buf[off + 3] == 1))))
            at_codes = 0;
    }
    printf("%-44s %8zu bytes -> %u pieces%s\n", name, size, pieces,
           at_codes ? ", each at a start code" : "");
    check(all_fit, "every piece fits the decoder's buffer");
    check(off == size && memcmp(again, buf, size) == 0, "the pieces are the picture");
    check(pieces == nvss_split_count(buf, size, kNvssSplitMax), "count agrees");
    if (want_at_start_codes) check(at_codes, "pieces start at start codes");
}

int main(void)
{
    /* wiskiw's refused keyframes (#169), as one slice and as several. */
    static const size_t small[] = { 481890u };
    static const size_t one_683[] = { 683767u };
    static const size_t one_565[] = { 565140u };
    static const size_t sps_pps_idr[] = { 20u, 8u, 683735u };
    static const size_t four_slices[] = { 20u, 8u, 170000u, 170000u, 170000u, 173000u };
    static const size_t huge[] = { 1500000u };

    run("481,894 (taken today): not split", small, 1u, 1);
    run("683,771 one slice", one_683, 1u, 0);
    run("565,144 one slice", one_565, 1u, 0);
    run("683,771 with SPS/PPS before it", sps_pps_idr, 3u, 0);
    run("683,028 in four slices", four_slices, 6u, 1);
    run("1.5 MB one slice", huge, 1u, 0);

    check(nvss_split_count(buf, picture(small, 1u), kNvssSplitMax) == 1u, "a picture that fits is one piece");

    if (failures) { printf("nvss_split_test: %d FAILED\n", failures); return 1; }
    printf("nvss_split_test: ok\n");
    return 0;
}
