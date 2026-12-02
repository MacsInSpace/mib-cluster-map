#!/bin/sh
# Green menu: the CAR key's settings and the last lines of its log.
. "`dirname "$0"`/common.sh"
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
setting()
{
    v=`sed -n "s/^$1=\([^ 	]*\).*/\1/p" "$CONF" 2>/dev/null | sed -n '1p'`
    echo "${v:-$2}"
}
if sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar; then
    echo "Steering-wheel zoom jar: loaded (it carries the CAR key)"
else
    echo "Steering-wheel zoom jar: not loaded; the CAR key needs it (AU57x K3663)."
fi
MODE=`setting CLUSTERMAP_CAR_KEY 0`   # off by default
HOLD=`setting CLUSTERMAP_CAR_KEY_HOLD_MS 1500`
BANNER=`setting CLUSTERMAP_CAR_KEY_POPUP 1`
FLASH=`setting CLUSTERMAP_CAR_KEY_FLASH 1`
case "$MODE" in
    lift) echo "CAR key: ON (hold CAR $HOLD ms to raise / lower the car)" ;;
    log) echo "CAR key: log only (CAR as stock, nothing sent)" ;;
    *) echo "CAR key: OFF (CAR as stock)" ;;
esac
case "$BANNER" in
    0) echo "Banner: OFF" ;;
    *) echo "Banner: ON (Raising car / Lowering car for 3 s)" ;;
esac
case "$FLASH" in
    0) echo "CAR light: as stock" ;;
    *) echo "CAR light: flashes while the car changes height" ;;
esac
[ "$MODE" = lift ] || { [ "$BANNER" = 0 ] && [ "$FLASH" = 0 ]; } || echo "  (the banner and the light follow the CAR key: they only work while the CAR key is ON)"
[ -f /tmp/clustermap-carkey-off ] && echo "  /tmp/clustermap-carkey-off is there: CAR stock until a reboot"
if [ -r /tmp/clustermap-carkey.log ]; then
    echo "Last lines of /tmp/clustermap-carkey.log:"
    tail -8 /tmp/clustermap-carkey.log | sed 's/^/  /'
else
    echo "No CAR key log yet (it starts about 20 s after the centre screen, once the CAR key is ON)."
fi
exit 0
