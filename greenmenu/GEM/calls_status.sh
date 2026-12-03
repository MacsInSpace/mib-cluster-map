#!/bin/sh
# Green menu: the CarPlay call settings and the last lines of the call log.
. "`dirname "$0"`/common.sh"
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
setting()
{
    v=`sed -n "s/^$1=\([^ 	]*\).*/\1/p" "$CONF" 2>/dev/null | sed -n '1p'`
    echo "${v:-$2}"
}
if sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar; then
    echo "Steering-wheel zoom jar: loaded (it carries the call features)"
else
    echo "Steering-wheel zoom jar: not loaded; the call features need it (AU57x K3663)."
fi
CALLS=`setting CLUSTERMAP_CALL_LOG 0`   # off by default
KEYS=`setting CLUSTERMAP_WHEEL_KEYS 0`
COCKPIT=`setting CLUSTERMAP_MEDIA_TEXT_CALL 0`
case "$CALLS" in
    1) echo "CarPlay calls: ON (call state followed and logged)" ;;
    *) echo "CarPlay calls: OFF" ;;
esac
if [ "$CALLS" = 1 ] && [ "$KEYS" = remap ]; then
    echo "Wheel keys in a call: voice answers / hangs up, nav-info refuses / hangs up"
else
    echo "Wheel keys in a call: as outside a call (needs calls ON and wheel keys ON)"
fi
case "$COCKPIT" in
    1) echo "Caller on the cockpit: ON" ;;
    *) echo "Caller on the cockpit: OFF" ;;
esac
[ "$CALLS" = 1 ] || [ "$COCKPIT" = 0 ] || echo "  (the caller on the cockpit needs CarPlay calls ON)"
if [ -r /tmp/clustermap-calllog.log ]; then
    echo "Last lines of /tmp/clustermap-calllog.log:"
    tail -8 /tmp/clustermap-calllog.log | sed 's/^/  /'
else
    echo "No call log yet (it starts about 20 s after the centre screen, once calls are ON)."
fi
exit 0
