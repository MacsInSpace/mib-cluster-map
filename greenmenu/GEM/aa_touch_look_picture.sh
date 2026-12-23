#!/bin/sh
# Green menu: the Android Auto touchpad cursor, CLUSTERMAP_AA_TOUCH_LOOK=4:
# the cockpit map's picture while it runs, else the car's design (no read of
# the centre screen, lighter for gal).
# AaTouch reads it again within 2 s.
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_AA_TOUCH_LOOK 4 now "Cursor look: the cockpit map, else the car"
exit 0
