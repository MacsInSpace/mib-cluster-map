/*
 * GAL_PLAYER_NVSS_SPLIT (#169, #312, #232): the unit's libnvss_video.so
 * opens its decoder with 40 input buffers of a fixed 512,000 bytes each and
 * refuses any picture longer than one buffer ("Buffer is too large to
 * process"). Nothing in its open or configure parameters changes that size.
 * At 1080p a keyframe of a busy map is sometimes bigger.
 *
 * With the setting on, a picture over kNvssSplitMax bytes goes to the decoder
 * in pieces, each under the buffer size. Each piece ends just before an
 * H.264 start code where there is one, otherwise at kNvssSplitMax. Whether
 * the decoder's parser joins the pieces into one picture is what the car
 * test is to show (its parser reads a byte stream, so it should).
 *
 * Pure logic, no I/O: the player and tests/nvss_split_test.c share it.
 */
#ifndef NVSS_SPLIT_H
#define NVSS_SPLIT_H

#include <stddef.h>
#include <stdint.h>

/* Under the library's 512,000-byte input buffer, with room to spare. */
#define kNvssSplitMax 500000

/*
 * Length of the next piece of data[off..size), at most max bytes. A piece
 * that would not reach the end stops before the last start code
 * (00 00 01, or 00 00 00 01) inside it, when that leaves a piece of at
 * least max / 4 bytes; otherwise it stops at max.
 */
static inline size_t nvss_split_next(const uint8_t *data, size_t size, size_t off, size_t max)
{
    size_t left = size - off;
    size_t i, cut;

    if (left <= max) return left;
    cut = max;
    /* A start code at i means data[off+i..off+i+2] == 00 00 01; look back
     * from the furthest one that would still begin the next piece. */
    for (i = max; i >= max / 4u && i >= 1u; --i) {
        const uint8_t *p = data + off + i;
        if (off + i + 2u < size && p[0] == 0u && p[1] == 0u && p[2] == 1u) {
            cut = i;
            /* A four-byte start code: keep its leading zero with it. */
            if (cut > 0u && p[-1] == 0u) --cut;
            break;
        }
    }
    if (cut == 0u) cut = max;
    return cut;
}

/* How many pieces a picture takes. */
static inline unsigned nvss_split_count(const uint8_t *data, size_t size, size_t max)
{
    size_t off = 0u;
    unsigned n = 0u;
    while (off < size) {
        off += nvss_split_next(data, size, off, max);
        ++n;
    }
    return n;
}

#endif /* NVSS_SPLIT_H */
