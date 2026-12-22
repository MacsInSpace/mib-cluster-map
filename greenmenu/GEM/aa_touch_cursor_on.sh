#!/bin/sh
# Green menu switch for the Android Auto touchpad cursor (AaTouch, in
# ClusterMapAaTouch.jar, started by ClusterMapStart.jar), which reads its line
# again within 2 s; every install adds the jar. The phone
# is told of a touchscreen only when the unit starts Android Auto's service,
# once a start, so taps need a reboot.
. "`dirname "$0"`/common.sh"
sh "$PKG/lsd_jar.sh" loaded ClusterMapAaTouch.jar ||
    echo "Note: the cursor's jar (ClusterMapAaTouch.jar) is not loaded yet. Install (ClusterMap > 2) and reboot."
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_AA_TOUCH_CURSOR 1 reboot "AA touchpad cursor: ON (/tmp/clustermap-aatouch.log). On the Android Auto screen swipes move a cursor and a tap touches; OFF is 2, the speed 3 and 4. The cursor works at once, taps only after a reboot"
exit 0
