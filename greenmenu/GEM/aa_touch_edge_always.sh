#!/bin/sh
# Green menu: a tap at the touchpad's edge on the Android Auto screen,
# CLUSTERMAP_AA_TOUCH_EDGE=2: arrows always (the cursor hides).
# AaTouch reads it again within 2 s.
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_AA_TOUCH_EDGE 2 now "Edge taps: arrows always (the cursor hides)"
exit 0
