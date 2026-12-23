#!/bin/sh
# Green menu: the Android Auto touchpad cursor's settings, what the phone was
# told at this start, and the log's last lines.
. "`dirname "$0"`/common.sh"
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
f=/tmp/clustermap-aatouch.log
setting()
{
    sed -n "s/^$1=\([0-9]*\).*/\1/p" "$CONF" 2>/dev/null | sed -n '1p'
}
if sh "$PKG/lsd_jar.sh" loaded ClusterMapAaTouch.jar && sh "$PKG/lsd_jar.sh" loaded ClusterMapStart.jar; then
    echo "Cursor jars: loaded (ClusterMapStart.jar, ClusterMapAaTouch.jar)"
else
    echo "Cursor jars: not loaded. Install (ClusterMap > 2) and reboot."
fi
s=`setting CLUSTERMAP_AA_TOUCH_SPEED`
case "`setting CLUSTERMAP_AA_TOUCH_EDGE`" in
    0) e="no arrows, it clicks" ;;
    1) e="focus arrow only while no cursor shows" ;;
    *) e="focus arrow always" ;;
esac
case "`setting CLUSTERMAP_AA_TOUCH_DRAG`" in
    0) d="off" ;;
    2) d="tap, then press and move" ;;
    *) d="hold still, then move" ;;
esac
case "`setting CLUSTERMAP_AA_TOUCH_LOOK`" in
    1) l="the car's design" ;;
    2) l="for a light picture" ;;
    3) l="for a dark picture" ;;
    4) l="the cockpit map, else the car" ;;
    *) l="automatic, the screen under the cursor" ;;
esac
if [ "`setting CLUSTERMAP_AA_TOUCH_CURSOR`" = 1 ]; then
    echo "Cursor: ON, speed ${s:-120}%, edge tap: $e"
    echo "Drag: $d. Look: $l."
else
    echo "Cursor: OFF"
fi
if grep "announce: sent, touchscreen" "$f" >/dev/null 2>&1; then
    echo "The phone was told of a touchscreen: taps work."
else
    echo "The phone was not told of a touchscreen at this start: taps need Cursor ON and a reboot."
fi
if [ -r "$f" ]; then
    echo "Last lines of $f:"
    tail -5 "$f" | sed 's/^/  /'
else
    echo "No $f yet."
fi
exit 0
