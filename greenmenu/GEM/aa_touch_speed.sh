#!/bin/sh
# Green menu: the Android Auto touchpad cursor's speed, in percent
# (CLUSTERMAP_AA_TOUCH_SPEED, 40 to 200, normal 120).
#   aa_touch_speed.sh knob     turn the MMI knob, 5 a detent; the value is
#                              shown as it changes. Pressing the knob or BACK,
#                              or 30 s without a turn, saves it. The jar's
#                              AaTouchKnob has the knob meanwhile.
#   aa_touch_speed.sh normal   back to 120
# AaTouch reads the setting again within 2 s.
. "`dirname "$0"`/common.sh"
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
MOVE=/tmp/clustermap-aatouch.move
KEY=CLUSTERMAP_AA_TOUCH_SPEED
v=`sed -n "s/^$KEY=\([0-9]*\).*/\1/p" "$CONF" 2>/dev/null | sed -n '1p'`
case "$v" in
    [4-9][0-9]|1[0-9][0-9]|200) ;;
    *) v=120 ;;
esac
case "${1:-}" in
    normal) v=120 ;;
    knob)
        if ! sh "$PKG/lsd_jar.sh" loaded ClusterMapAaTouch.jar; then
            echo "The cursor's jar (ClusterMapAaTouch.jar) is not loaded, so the knob cannot set the speed. Install (ClusterMap > 2) and reboot."
            exit 1
        fi
        echo "Cursor speed: $v%. Turn the knob (40 to 200), press it to save."
        shown=$v
        rm -f "$MOVE"
        echo "c $v" > "$MOVE"
        i=0
        state=""
        while [ $i -lt 130 ]; do
            sleep 1
            i=`expr $i + 1`
            state=""
            n=""
            if [ -r "$MOVE" ]; then read state n < "$MOVE"; fi
            case "$n" in
                *[!0-9]*|"") ;;
                "$shown") ;;
                *) shown=$n; echo "Cursor speed: $n%" ;;
            esac
            case "$state" in
                done|failed) break ;;
                c) if [ $i -ge 4 ]; then state=noanswer; break; fi ;;
            esac
        done
        rm -f "$MOVE"
        case "$state" in
            done) v=$shown ;;
            failed) echo "The knob could not be taken over (see /tmp/clustermap-aatouch.log). Nothing changed."; exit 1 ;;
            noanswer) echo "The jar did not answer: it starts with the navigation, so wait a minute after start-up and try again."; exit 1 ;;
            *) echo "No answer from the knob mode in time. Nothing changed."; exit 1 ;;
        esac
        ;;
    *) echo "usage: $0 knob|normal" >&2; exit 2 ;;
esac
sh "$PKG/scripts/menu_switch.sh" $KEY $v now "Cursor speed saved: $v%"
exit 0
