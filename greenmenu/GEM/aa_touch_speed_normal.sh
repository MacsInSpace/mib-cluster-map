#!/bin/sh
# Green menu: the Android Auto touchpad cursor back to normal (aa_touch_speed.sh).
. "`dirname "$0"`/common.sh"
sh "$PKG/GEM/aa_touch_speed.sh" normal
exit 0
