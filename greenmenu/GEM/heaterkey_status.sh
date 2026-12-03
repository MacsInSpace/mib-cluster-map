#!/bin/sh
# Green menu: the RADIO key's heater settings and the last lines of its log.
. "`dirname "$0"`/common.sh"
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
setting()
{
    v=`sed -n "s/^$1=\([^ 	]*\).*/\1/p" "$CONF" 2>/dev/null | sed -n '1p'`
    echo "${v:-$2}"
}
if sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar; then
    echo "Steering-wheel zoom jar: loaded (it carries the RADIO key)"
else
    echo "Steering-wheel zoom jar: not loaded; the RADIO key needs it (AU57x K3663)."
fi
MODE=`setting CLUSTERMAP_HEATER_KEY 0`   # off by default
HOLD=`setting CLUSTERMAP_HEATER_KEY_HOLD_MS 1500`
BANNER=`setting CLUSTERMAP_HEATER_KEY_POPUP 1`
case "$MODE" in
    toggle) echo "RADIO key: ON (hold RADIO $HOLD ms to switch the auxiliary heater)" ;;
    log) echo "RADIO key: log only (RADIO as stock, nothing sent)" ;;
    *) echo "RADIO key: OFF (RADIO as stock)" ;;
esac
case "$BANNER" in
    0) echo "Banner: OFF" ;;
    *) echo "Banner: ON (Heater on / Heater off for 3 s)" ;;
esac
[ "$MODE" = toggle ] || [ "$BANNER" = 0 ] || echo "  (the banner follows the RADIO key: it only shows while the RADIO key is ON)"
[ -f /tmp/clustermap-heater-off ] && echo "  /tmp/clustermap-heater-off is there: RADIO stock until a reboot"
if [ -r /tmp/clustermap-heater.log ]; then
    echo "Last lines of /tmp/clustermap-heater.log:"
    tail -8 /tmp/clustermap-heater.log | sed 's/^/  /'
else
    echo "No RADIO key log yet (it starts about 20 s after the centre screen, once the RADIO key is ON)."
fi
exit 0
