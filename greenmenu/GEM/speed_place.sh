#!/bin/sh
# Green menu: places the speed badge (ClusterMap > ClusterMapSpeed, 4 to 11).
#   speed_place.sh tl|tr|bl|br   start from a corner, GAP from both edges
#   speed_place.sh h|v           move it with the MMI knob (the jar's
#                                SpeedPlace), until the knob or BACK is
#                                pressed or 30 s pass without a turn
#   speed_place.sh s             its size with the knob, the same way
#   speed_place.sh reset         back to the built-in place and size
# The badge moves at once: the player reads PLACE four times a second. The
# gaps and size are then saved as CLUSTERMAP_SPEED_BADGE_LEFT/RIGHT/TOP/
# BOTTOM/SIZE (scripts/menu_switch.sh, gap -1 = none, size 0 = the place's), and one line goes to RECORD on the
# card and to the badge's log, with the car, the cockpit view and the
# window, so owners' places can become built-in ones.
. "`dirname "$0"`/common.sh"
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
PLACE=/tmp/clustermap-speedbadge.place
MOVE=/tmp/clustermap-speedbadge.move
WHERE=/tmp/clustermap-speedbadge.where
BADGE_LOG=/tmp/clustermap-speedbadge.log
RECORD="$PKG/run_logs/speed_badge_places.txt"
GAP=8
WHAT=${1:-}

setting()
{
    v=`sed -n "s/^$1=\([^ 	]*\).*/\1/p" "$CONF" 2>/dev/null | sed -n '1p'`
    case "$v" in
        -1|[0-9]|[1-9][0-9]|[1-9][0-9][0-9]) echo "$v" ;;
        *) echo -1 ;;
    esac
}

# The gaps and size now: the live file, else the settings.
current()
{
    GL=; GR=; GT=; GB=; GS=
    if [ -r "$PLACE" ]; then
        read GL GR GT GB GS < "$PLACE"
    fi
    [ -n "$GS" ] || GL=
    case "$GL" in
        *[!0-9-]*|"")
            GL=`setting CLUSTERMAP_SPEED_BADGE_LEFT`
            GR=`setting CLUSTERMAP_SPEED_BADGE_RIGHT`
            GT=`setting CLUSTERMAP_SPEED_BADGE_TOP`
            GB=`setting CLUSTERMAP_SPEED_BADGE_BOTTOM`
            GS=`setting CLUSTERMAP_SPEED_BADGE_SIZE`
            if [ "$GS" = -1 ]; then GS=0; fi
            ;;
    esac
}

show()
{
    echo "$GL $GR $GT $GB $GS" > "$PLACE"
}

# The gaps and size as settings; only failures are shown.
save()
{
    ok=1
    for kv in LEFT=$GL RIGHT=$GR TOP=$GT BOTTOM=$GB SIZE=$GS; do
        k=${kv%%=*}
        v=${kv#*=}
        out=`sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_SPEED_BADGE_$k "$v" now "Speed badge $k $v" 2>&1`
        case $? in
            0|3) ;;
            *) echo "$out"; ok=0 ;;
        esac
    done
    [ $ok = 1 ]
}

# Words for the gaps, as the menu shows them.
words()
{
    s=""
    [ "$GL" -ge 0 ] && s="$GL px from the left"
    [ "$GR" -ge 0 ] && s="$GR px from the right"
    [ -n "$s" ] || s="centred over the traffic sign"
    if [ "$GT" -ge 0 ]; then s="$s, $GT px from the top"
    elif [ "$GB" -ge 0 ]; then s="$s, $GB px from the bottom"
    fi
    echo "$s"
}

# One line for presets: car, view, window, type, size, gaps, centre.
record()
{
    # No date: the units have no date command, and their clock starts in 1970.
    # The view is known only with the view sync (/tmp/gal_view).
    view=`cat /tmp/gal_view 2>/dev/null`
    if [ -n "$view" ]; then view="view $view, "; fi
    WW=?; WH=?; X=?; Y=?; BW=?; BH=?; ST=?
    if [ -r "$WHERE" ]; then
        read WW WH X Y BW BH ST < "$WHERE"
    fi
    centre="?"
    case "$X$Y$BW$BH" in
        *[!0-9]*|"") ;;
        *) centre="`expr $X + $BW / 2`,`expr $Y + $BH / 2`" ;;
    esac
    line="speed badge place ($1): train $TRAIN, ${view}window ${WW}x$WH, type $ST, size $GS (drawn $BH), left $GL right $GR top $GT bottom $GB, at $X,$Y, centre $centre"
    mkdir -p "$PKG/run_logs" 2>/dev/null
    echo "$line" >> "$RECORD" 2>/dev/null || echo "Note: could not write $RECORD."
    echo "$line" >> "$BADGE_LOG" 2>/dev/null
}

on_cockpit()
{
    [ -r "$WHERE" ] || return 1
    [ "`setting CLUSTERMAP_SPEED_BADGE`" = 1 ]
}

case "$WHAT" in
    tl|tr|bl|br)
        current # the size stays
        GL=-1; GR=-1; GT=-1; GB=-1
        case "$WHAT" in
            tl) GL=$GAP; GT=$GAP; NAME="top left" ;;
            tr) GR=$GAP; GT=$GAP; NAME="top right" ;;
            bl) GL=$GAP; GB=$GAP; NAME="bottom left" ;;
            br) GR=$GAP; GB=$GAP; NAME="bottom right" ;;
        esac
        show
        save || exit 1
        sleep 1
        record "start $NAME"
        echo "Speed badge: $NAME corner, `words`. Saved."
        ;;
    reset)
        GL=-1; GR=-1; GT=-1; GB=-1; GS=0
        show
        save || exit 1
        sleep 1
        record "built-in place"
        echo "Speed badge: back to its built-in place and size. Saved."
        ;;
    h|v|s)
        if ! sh "$PKG/lsd_jar.sh" loaded ClusterMapSpeed.jar; then
            echo "The speed badge's jar (ClusterMapSpeed.jar) is not loaded, so the knob cannot move the badge. Turn the badge ON, install again (ClusterMap > 2) and reboot."
            exit 1
        fi
        if ! on_cockpit; then
            echo "The speed badge is not on the cockpit now. Turn it ON (ClusterMapSpeed 1 or 2), connect the phone so the map shows, then try again."
            exit 1
        fi
        current
        show
        rm -f "$MOVE"
        echo "$WHAT" > "$MOVE"
        # The jar answers "busy" within a second, then "done" when finished.
        i=0
        state=""
        while [ $i -lt 130 ]; do
            sleep 1
            i=`expr $i + 1`
            state=`cat "$MOVE" 2>/dev/null`
            [ "$state" = done ] && break
            [ "$state" = failed ] && break
            if [ $i -ge 4 ] && [ "$state" = "$WHAT" ]; then
                state=noanswer
                break
            fi
        done
        rm -f "$MOVE"
        case "$state" in
            done) ;;
            failed) echo "The knob could not be taken over (see $BADGE_LOG). Nothing changed."; exit 1 ;;
            noanswer) echo "The jar did not answer: it starts with the navigation, so wait a minute after start-up and try again."; exit 1 ;;
            *) echo "No answer from the knob mode in time. The badge stays where it is now, not saved."; exit 1 ;;
        esac
        current
        save || exit 1
        sleep 1 # the player redraws within a quarter second: then its WHERE is the new place
        case "$WHAT" in
            h) record "moved horizontally" ;;
            v) record "moved vertically" ;;
            s) record "size" ;;
        esac
        SZ="$GS px high"
        if [ "$GS" = 0 ]; then SZ="the built-in size"; fi
        echo "Speed badge saved: `words`, $SZ."
        ;;
    *)
        echo "usage: $0 tl|tr|bl|br|h|v|s|reset" >&2
        exit 2
        ;;
esac
exit 0
