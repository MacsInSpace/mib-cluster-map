#!/bin/sh
# carplay/cover/build.sh <compiler> <output>: the unit's carplay_cover.
set -eu
HERE=`dirname "$0"`
# gc-sections: the parts of stb_image_write not used here want libm.
# no-unaligned-access: the unit faults on an unaligned read (docs/Development.md).
"$1" -O2 -mno-unaligned-access -Wall -Wextra -std=gnu99 -ffunction-sections -Wl,--gc-sections "$HERE/carplay_cover.c" -o "$2"
