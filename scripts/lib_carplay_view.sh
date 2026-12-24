# Sourced by enable_hook.sh and apply_setting.sh (the settings page's writer):
# what the iPhone draws on the cluster, as the files harman-f's hook reads
# when the iPhone connects. One place, so an install and a change on the page
# always write the same thing. Needs lib_app_mount.sh; $APP_MOUNT writable.
#   CLUSTERMAP_CARPLAY_VIEW=full|map|card   map and card, the map only, or the card only
#   CLUSTERMAP_CARPLAY_SPEEDLIMIT, _COMPASS, _ETA = yes|no
#   CLUSTERMAP_CARPLAY_CARD_POSITION=left|right|top
# "iphone" for any of them, or no line: the iPhone decides.
CP_NAV=$APP_MOUNT/root/mibr-carplay111-nav
CARPLAY_SAFEAREA=$APP_MOUNT/root/mibr-carplay111-safearea.conf

# cp_setting NAME: CLUSTERMAP_CARPLAY_<NAME> in the unit's settings copy
cp_setting()
{
    sed -n "s/^CLUSTERMAP_CARPLAY_$1=\\([a-z]*\\)[ 	]*\$/\\1/p" \
        "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1
}

carplay_view_clear()
{
    rm -f "$CP_NAV-query.enabled" "$CP_NAV.surface" "$CP_NAV.showSpeedLimit" \
          "$CP_NAV.showCompass" "$CP_NAV.showETA" "$CP_NAV.maneuverLayout" 2>/dev/null || true
}

# carplay_view_files MAKE: writes the files; sets CP_VIEW, CP_CARD, CP_QUERY
carplay_view_files()
{
    carplay_view_clear
    CP_VIEW=`cp_setting VIEW`
    case "$CP_VIEW" in
        map)  echo map > "$CP_NAV.surface" ;;
        card) echo instructioncard > "$CP_NAV.surface" ;;
        full) echo base > "$CP_NAV.surface" ;;
        iphone) CP_VIEW= ;;
        '')   ;;
        *)    echo "CarPlay map: CLUSTERMAP_CARPLAY_VIEW=$CP_VIEW not understood (iphone, full, map or card); ignored"; CP_VIEW= ;;
    esac
    CP_QUERY=
    for k in SPEEDLIMIT:showSpeedLimit COMPASS:showCompass ETA:showETA; do
        v=`cp_setting ${k%%:*}`
        case "$v" in
            yes|no) echo "$v" > "$CP_NAV.${k#*:}"; CP_QUERY="$CP_QUERY ${k#*:}=$v" ;;
            ''|iphone) ;;
            *) echo "CarPlay map: CLUSTERMAP_CARPLAY_${k%%:*}=$v not understood (iphone, yes or no); ignored" ;;
        esac
    done
    CP_CARD=`cp_setting CARD_POSITION`
    # Unset on SEAT: top. With a route the iPhone otherwise puts the card on
    # the left and the car under the right dial; owners found top keeps the
    # car centred (#19). "iphone" leaves it to the iPhone, as before.
    if [ -z "$CP_CARD" ] && [ "$1" = SEAT ]; then
        CP_CARD=top
        echo "CarPlay map: card at the top by default on SEAT (CLUSTERMAP_CARPLAY_CARD_POSITION=iphone to leave it to the iPhone)"
    fi
    case "$CP_CARD" in
        left|right|top) echo "$CP_CARD" > "$CP_NAV.maneuverLayout"; CP_QUERY="$CP_QUERY card=$CP_CARD" ;;
        ''|iphone) CP_CARD=iphone ;;
        *) echo "CarPlay map: CLUSTERMAP_CARPLAY_CARD_POSITION=$CP_CARD not understood (left, right, top or iphone); ignored"; CP_CARD=iphone ;;
    esac
    # if, not "[ ] &&": as the last command of this block a false test would
    # end the install under set -e (beta14, #52).
    if [ -n "$CP_QUERY" ]; then
        : > "$CP_NAV-query.enabled"
    fi
    return 0
}

# carplay_safearea W H TOP BOTTOM LEFT RIGHT: the part of the W x H frame the
# dials leave free. Sets SAFE_W and SAFE_H; 1, and no file, when too little is left.
carplay_safearea()
{
    SAFE_W=`expr $1 - $5 - $6 || :`
    SAFE_H=`expr $2 - $3 - $4 || :`
    # echo, not printf: some units have no printf binary
    if [ "$SAFE_W" -ge 160 ] && [ "$SAFE_H" -ge 120 ] &&
       { echo "x=$5"; echo "y=$3"; echo "w=$SAFE_W"; echo "h=$SAFE_H"; } > "$CARPLAY_SAFEAREA"; then
        return 0
    fi
    rm -f "$CARPLAY_SAFEAREA"
    return 1
}

# conf_line FILE KEY VALUE: every active line of KEY goes, one new line is added
conf_line()
{
    if [ -f "$1" ]; then
        sed "/^[ 	]*$2[ 	]*=/d" "$1" > "$1.new" 2>/dev/null || { rm -f "$1.new"; return 1; }
    else
        : > "$1.new" 2>/dev/null || return 1
    fi
    echo "$2=$3" >> "$1.new" || { rm -f "$1.new"; return 1; }
    grep "^$2=$3\$" "$1.new" >/dev/null 2>&1 || { rm -f "$1.new"; return 1; }
    mv "$1.new" "$1" 2>/dev/null || { rm -f "$1.new"; return 1; }
    chmod 644 "$1" 2>/dev/null
    return 0
}
