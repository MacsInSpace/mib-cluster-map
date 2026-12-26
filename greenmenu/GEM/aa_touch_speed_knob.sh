#!/bin/sh
# Green menu: the touchpad cursor's speed with the MMI knob (aa_touch_speed.sh).
. "`dirname "$0"`/common.sh"
sh "$PKG/GEM/aa_touch_speed.sh" knob
exit 0
