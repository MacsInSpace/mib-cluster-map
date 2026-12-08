#!/bin/sh
# Green menu: the TEL key's settings and the last lines of its log.
. "`dirname "$0"`/common.sh"
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
setting()
{
    v=`sed -n "s/^$1=\([^ 	]*\).*/\1/p" "$CONF" 2>/dev/null | sed -n '1p'`
    echo "${v:-$2}"
}
if sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar; then
    echo "Steering-wheel zoom jar: loaded (it carries the TEL key)"
else
    echo "Steering-wheel zoom jar: not loaded; the TEL key needs it (AU57x K3663)."
fi
MODE=`setting CLUSTERMAP_TEL_KEY 0`   # off by default
LED=`setting CLUSTERMAP_TEL_KEY_LED any`
PLAY=`setting CLUSTERMAP_TEL_KEY_PLAY 0`
case "$MODE" in
    smartphone) echo "TEL key: ON (TEL opens CarPlay / Android Auto while a phone is connected)" ;;
    log) echo "TEL key: log only (TEL as stock)" ;;
    *) echo "TEL key: OFF (TEL as stock)" ;;
esac
case "$LED" in
    any) echo "TEL light: ON (lit whenever CarPlay / Android Auto is on screen)" ;;
    0) echo "TEL light: OFF (key lights as stock)" ;;
    *) echo "TEL light: lit after a TEL press only" ;;
esac
[ "$MODE" = smartphone ] || [ "$LED" = 0 ] || echo "  (the light follows the TEL key: it only works while the TEL key is ON)"
case "$PLAY" in
    1) echo "TEL starts CarPlay's music: ON (needs CarPlay calls ON, ClusterMapCalls)" ;;
    *) echo "TEL starts CarPlay's music: OFF" ;;
esac
[ -f /tmp/clustermap-telkey-off ] && echo "  /tmp/clustermap-telkey-off is there: TEL stock until a reboot"
if [ -r /tmp/clustermap-telkey.log ]; then
    echo "Last lines of /tmp/clustermap-telkey.log:"
    grep -v ' soft source ' /tmp/clustermap-telkey.log | tail -8 | sed 's/^/  /'
else
    echo "No TEL key log yet (it starts about 20 s after the centre screen, once the TEL key is ON)."
fi
exit 0
