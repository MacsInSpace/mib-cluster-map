#!/bin/sh
# Green menu: the Android Auto input test log's setting and its last lines.
. "`dirname "$0"`/common.sh"
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
v=`sed -n "s/^CLUSTERMAP_AA_INPUT_LOG=\([^ 	]*\).*/\1/p" "$CONF" 2>/dev/null | sed -n '1p'`
if sh "$PKG/lsd_jar.sh" loaded ClusterMapAaTouch.jar; then
    echo "ClusterMapAaTouch.jar: loaded (it carries the test log)"
else
    echo "ClusterMapAaTouch.jar: not loaded. Install (ClusterMap > 2) and reboot."
fi
case "$v" in
    1) echo "CLUSTERMAP_AA_INPUT_LOG: ON" ;;
    *) echo "CLUSTERMAP_AA_INPUT_LOG: OFF" ;;
esac
f=/tmp/clustermap-aainput.log
if [ -r "$f" ]; then
    echo "Last lines of $f:"
    tail -5 "$f" | sed 's/^/  /'
else
    echo "No $f yet (it starts about 20 s after the centre screen, once ON)."
fi
exit 0
