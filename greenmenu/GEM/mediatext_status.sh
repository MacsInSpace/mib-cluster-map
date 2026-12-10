#!/bin/sh
# Green menu: the media screen's features, the radio tab, the scrolling, and
# the last lines the log has.
. "`dirname "$0"`/common.sh"
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
setting()
{
    sed -n "s/^[ 	]*$1[ 	]*=[ 	]*\([^ 	]*\).*/\1/p" "$CONF" 2>/dev/null | sed -n '1p'
}
# A feature's own line wins; the older CLUSTERMAP_MEDIA_TEXT line counts for
# a feature with none (tab: the tab only, layout: all three); with neither,
# OFF (the default), as MediaText reads them.
OLD=`setting CLUSTERMAP_MEDIA_TEXT`
feature()
{
    v=`setting CLUSTERMAP_MEDIA_TEXT_$1`
    if [ -n "$v" ]; then
        case "$v" in
            1) echo ON ;;
            *) echo OFF ;;
        esac
        return
    fi
    case "$OLD:$1" in
        layout:*|tab:TAB) echo "ON (old CLUSTERMAP_MEDIA_TEXT=$OLD line)" ;;
        ?*:*) echo OFF ;;
        *) echo "OFF (default)" ;;
    esac
}
if sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar; then
    echo "Steering-wheel zoom jar: loaded (it carries the media screen features)"
else
    echo "Steering-wheel zoom jar: not loaded; the media screen features need it (AU57x K3663)."
fi
echo "Track title in the orange tab: `feature TAB`"
[ "`setting CLUSTERMAP_MEDIA_TEXT_FORMAT`" = artist_title ] && F="Artist - Title" || F="the title alone (default)"
echo "  shown as: $F"
echo "Plain rows (no Track:/Artist:/Album:): `feature ROWS`"
echo "Hide the Apple CarPlay line: `feature HEADER`"
RADIO=`setting CLUSTERMAP_MEDIA_TEXT_RADIO`
[ "$RADIO" = 1 ] && echo "Radio tab, Station: Artist - Title: ON" || echo "Radio tab, Station: Artist - Title: OFF"
W=`setting CLUSTERMAP_MEDIA_TEXT_WIDTH`
case "`setting CLUSTERMAP_MEDIA_TEXT_SCROLL`" in
    loop) S="again and again" ;;
    once) S="once per new text" ;;
    *) S="never, the cockpit cuts them (default)" ;;
esac
[ "`setting CLUSTERMAP_MEDIA_TEXT_STEP`" = word ] && STEP="a word" || STEP="a character"
echo "Long texts scroll: $S, $STEP at a time; the tab holds ${W:-24} characters"
case "`setting CLUSTERMAP_MEDIA_TEXT_ICON`" in
    0) I="none" ;;
    91) I="audio player (91)" ;;
    106) I="music file (106)" ;;
    *) I="media (118, the default)" ;;
esac
echo "Media tab icon with Artist - Title: $I"
[ "`setting CLUSTERMAP_MEDIA_TEXT_CASE`" = 0 ] && C="OFF (as sent)" || C="ON (THE WAR ON DRUGS -> The War on Drugs)"
echo "All-capitals station, artist, title in title case: $C"
[ "$OLD" = log ] && echo "  CLUSTERMAP_MEDIA_TEXT=log: the screen's texts are logged"
[ -f /tmp/clustermap-mediatext-off ] && echo "  /tmp/clustermap-mediatext-off is there: stock until a reboot"
if [ -r /tmp/clustermap-mediatext.log ]; then
    echo "Last lines of /tmp/clustermap-mediatext.log:"
    tail -8 /tmp/clustermap-mediatext.log | sed 's/^/  /'
else
    echo "No media screen log yet (it starts about 20 s after the centre screen, when a feature is on)."
fi
exit 0
