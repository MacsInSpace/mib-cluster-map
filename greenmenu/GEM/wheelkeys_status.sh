#!/bin/sh
# Green menu: the wheel keys' settings and the last presses the HMI saw.
. "`dirname "$0"`/common.sh"
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
setting()
{
    v=`sed -n "s/^$1=\([^ 	]*\).*/\1/p" "$CONF" 2>/dev/null | sed -n '1p'`
    echo "${v:-$2}"
}
if sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar; then
    echo "Steering-wheel zoom jar: loaded (it carries the wheel keys)"
else
    echo "Steering-wheel zoom jar: not loaded; the wheel keys need it (AU57x K3663)."
fi
MODE=`setting CLUSTERMAP_WHEEL_KEYS 0`   # off by default
NEXT=`setting CLUSTERMAP_WHEEL_KEYS_NEXT 140001`
PREV=`setting CLUSTERMAP_WHEEL_KEYS_PREV 40961`
DNEXT=`setting CLUSTERMAP_WHEEL_KEYS_DOUBLE_NEXT 1`
DPREV=`setting CLUSTERMAP_WHEEL_KEYS_DOUBLE_PREV 1`
case "$MODE" in
    remap) echo "Wheel keys: ON" ;;
    log) echo "Wheel keys: log only (buttons as stock)" ;;
    *) echo "Wheel keys: OFF" ;;
esac
name()
{
    case "$1" in
        140001) echo "voice key" ;;
        40961) echo "nav-info key" ;;
        *) echo "button $1" ;;
    esac
}
if [ "$NEXT" = 0 ]; then echo "  next track: none"; else echo "  next track: `name $NEXT` ($NEXT)"; fi
if [ "$PREV" = 0 ]; then echo "  previous track: none"; else echo "  previous track: `name $PREV` ($PREV)"; fi
if [ "$DNEXT" = 0 ]; then echo "  double tap of the next-track key: off"; else echo "  double tap of the next-track key: its own job (voice key: Siri)"; fi
if [ "$DPREV" = 0 ]; then echo "  double tap of the previous-track key: off"; else echo "  double tap of the previous-track key: its own job (nav-info key: repeat announcement)"; fi
[ -f /tmp/clustermap-wheelkeys-off ] && echo "  /tmp/clustermap-wheelkeys-off is there: every key stock until a reboot"
if [ -r /tmp/clustermap-wheelkeys.log ]; then
    echo "Last lines of /tmp/clustermap-wheelkeys.log:"
    grep -v ': listening' /tmp/clustermap-wheelkeys.log | tail -8 | sed 's/^/  /'
else
    echo "No wheel keys log yet (it starts about 15 s after the centre screen)."
fi
exit 0
