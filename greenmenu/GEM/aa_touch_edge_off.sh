#!/bin/sh
# Green menu: a tap at the touchpad's edge on the Android Auto screen,
# CLUSTERMAP_AA_TOUCH_EDGE=0: off, an edge tap clicks.
# AaTouch reads it again within 2 s.
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_AA_TOUCH_EDGE 0 now "Edge taps: off, an edge tap clicks"
exit 0
