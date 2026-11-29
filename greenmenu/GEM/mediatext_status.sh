#!/bin/sh
# Green menu: the media screen's three features and the last lines its log has.
. "`dirname "$0"`/common.sh"
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
setting()
{
    sed -n "s/^[ 	]*$1[ 	]*=[ 	]*\([^ 	]*\).*/\1/p" "$CONF" 2>/dev/null | sed -n '1p'
}
# A feature's own line wins; the older CLUSTERMAP_MEDIA_TEXT line counts for
# a feature with none (tab: the tab only, layout: all three); with neither,
# the defaults: tab and rows ON, the Apple CarPlay line kept (opt-in), as
# MediaText reads them.
OLD=`setting CLUSTERMAP_MEDIA_TEXT`
feature()
{
    v=`setting CLUSTERMAP_MEDIA_TEXT_$1`
    if [ -n "$v" ]; then
        [ "$v" = 1 ] && echo ON || echo OFF
        return
    fi
    case "$OLD:$1" in
        layout:*|tab:TAB) echo "ON (old CLUSTERMAP_MEDIA_TEXT=$OLD line)" ;;
        ?*:*) echo OFF ;;
        :HEADER) echo "OFF (default; switch it on with 8)" ;;
        *) echo "ON (default)" ;;
    esac
}
if sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar; then
    echo "Steering-wheel zoom jar: loaded (it carries the media screen features)"
else
    echo "Steering-wheel zoom jar: not loaded; the media screen features need it (AU57x K3663)."
fi
echo "Track title in the orange tab: `feature TAB`"
echo "Plain rows (no Track:/Artist:/Album:): `feature ROWS`"
echo "Hide the Apple CarPlay line: `feature HEADER`"
[ "$OLD" = log ] && echo "  CLUSTERMAP_MEDIA_TEXT=log: the screen's texts are logged"
[ -f /tmp/clustermap-mediatext-off ] && echo "  /tmp/clustermap-mediatext-off is there: stock until a reboot"
if [ -r /tmp/clustermap-mediatext.log ]; then
    echo "Last lines of /tmp/clustermap-mediatext.log:"
    tail -8 /tmp/clustermap-mediatext.log | sed 's/^/  /'
else
    echo "No media screen log yet (it starts about 20 s after the centre screen, when a feature is on)."
fi
exit 0
