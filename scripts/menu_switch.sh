#!/bin/sh
# The green menu's on/off switches: one setting changed in the unit's own copy
# of the settings, so it can be tried in the car without editing the card and
# installing again. The choice is also written to the owner's saved lines, so
# the next install from a card keeps it unless the card's file says otherwise.
#
#   menu_switch.sh KEY VALUE WHEN "what it is, as a sentence"
# WHEN: phone  = read by gal (the hook) or the player when the phone connects:
#                gal ends when the phone (or wireless adapter) goes and starts
#                again with the next one, reading the settings again (seen on
#                every car's log: a new gal pid per connection, #312's frame
#                size changed in the same boot). No reboot needed.
#       reboot = read by a process that runs the whole time (CarPlay, the HMI)
#       now    = read again by the HMI as soon as it changes (wheel keys,
#                media text)
# Exit 0: switched. 3: nothing to change. Anything else: failed.
HERE=`dirname "$0"`
. "$HERE/lib_app_mount.sh"
CONF="$PRELOAD_WRITE_DIR/gal_dualscreen.conf"
OWNER="$PRELOAD_WRITE_DIR/gal_dualscreen.owner.conf"
KEY=${1:-}
VAL=${2:-}
WHEN=${3:-}
WHAT=${4:-$KEY=$VAL}

# Only the settings that need nothing but their line changed. Anything that
# adds or removes files on the unit belongs to the installer.
case "$KEY=$VAL" in
    GAL_PLAYER_DECODER=hw|GAL_PLAYER_DECODER=sw) ;;
    GAL_PLAYER_REASSERT=0|GAL_PLAYER_REASSERT=1) ;;
    GAL_PLAYER_STATS=0|GAL_PLAYER_STATS=1) ;;
    GAL_DUALSCREEN_ENABLE=0|GAL_DUALSCREEN_ENABLE=1) ;;
    CLUSTERMAP_CARPLAY=0|CLUSTERMAP_CARPLAY=1) ;;
    CLUSTERMAP_CARPLAY_VIEW=full|CLUSTERMAP_CARPLAY_VIEW=map|CLUSTERMAP_CARPLAY_VIEW=card) ;;
    CLUSTERMAP_CARPLAY_CARD_POSITION=iphone|CLUSTERMAP_CARPLAY_CARD_POSITION=left|CLUSTERMAP_CARPLAY_CARD_POSITION=right|CLUSTERMAP_CARPLAY_CARD_POSITION=top) ;;
    CLUSTERMAP_CARPLAY_HIDE_NAV=0|CLUSTERMAP_CARPLAY_HIDE_NAV=1) ;;
    GAL_SECONDARY_UI_THEME=0|GAL_SECONDARY_UI_THEME=1|GAL_SECONDARY_UI_THEME=2) ;;
    CLUSTERMAP_WHEEL_KEYS=0|CLUSTERMAP_WHEEL_KEYS=log|CLUSTERMAP_WHEEL_KEYS=remap) ;;
    CLUSTERMAP_WHEEL_KEYS_NEXT=0|CLUSTERMAP_WHEEL_KEYS_NEXT=140001) ;;
    CLUSTERMAP_WHEEL_KEYS_PREV=0|CLUSTERMAP_WHEEL_KEYS_PREV=40961) ;;
    CLUSTERMAP_WHEEL_KEYS_DOUBLE_NEXT=0|CLUSTERMAP_WHEEL_KEYS_DOUBLE_NEXT=1) ;;
    CLUSTERMAP_WHEEL_KEYS_DOUBLE_PREV=0|CLUSTERMAP_WHEEL_KEYS_DOUBLE_PREV=1) ;;
    CLUSTERMAP_MEDIA_TEXT_TAB=0|CLUSTERMAP_MEDIA_TEXT_TAB=1) ;;
    CLUSTERMAP_MEDIA_TEXT_FORMAT=title|CLUSTERMAP_MEDIA_TEXT_FORMAT=artist_title) ;;
    CLUSTERMAP_MEDIA_TEXT_RADIO=0|CLUSTERMAP_MEDIA_TEXT_RADIO=1) ;;
    CLUSTERMAP_MEDIA_TEXT_SCROLL=0|CLUSTERMAP_MEDIA_TEXT_SCROLL=once|CLUSTERMAP_MEDIA_TEXT_SCROLL=loop) ;;
    CLUSTERMAP_MEDIA_TEXT_WIDTH=[89]|CLUSTERMAP_MEDIA_TEXT_WIDTH=[1-7][0-9]|CLUSTERMAP_MEDIA_TEXT_WIDTH=80) ;;
    CLUSTERMAP_MEDIA_TEXT_STEP=char|CLUSTERMAP_MEDIA_TEXT_STEP=word) ;;
    CLUSTERMAP_MEDIA_TEXT_CASE=0|CLUSTERMAP_MEDIA_TEXT_CASE=1) ;;
    CLUSTERMAP_MEDIA_TEXT_ICON=0|CLUSTERMAP_MEDIA_TEXT_ICON=91|CLUSTERMAP_MEDIA_TEXT_ICON=106|CLUSTERMAP_MEDIA_TEXT_ICON=118) ;;
    CLUSTERMAP_MEDIA_TEXT_ROWS=0|CLUSTERMAP_MEDIA_TEXT_ROWS=1) ;;
    CLUSTERMAP_MEDIA_TEXT_HEADER=0|CLUSTERMAP_MEDIA_TEXT_HEADER=1) ;;
    CLUSTERMAP_TEL_KEY=0|CLUSTERMAP_TEL_KEY=log|CLUSTERMAP_TEL_KEY=smartphone) ;;
    CLUSTERMAP_TEL_KEY_LED=0|CLUSTERMAP_TEL_KEY_LED=1|CLUSTERMAP_TEL_KEY_LED=any) ;;
    CLUSTERMAP_CALL_LOG=0|CLUSTERMAP_CALL_LOG=1) ;;
    CLUSTERMAP_SPEED_BADGE=0|CLUSTERMAP_SPEED_BADGE=1) ;;
    CLUSTERMAP_SPEED_BADGE_STYLE=1|CLUSTERMAP_SPEED_BADGE_STYLE=2) ;;
    CLUSTERMAP_SPEED_BADGE_RED=0|CLUSTERMAP_SPEED_BADGE_RED=1) ;;
    CLUSTERMAP_SPEED_BADGE_SIZE=0|CLUSTERMAP_SPEED_BADGE_SIZE=[3-9][0-9]|CLUSTERMAP_SPEED_BADGE_SIZE=1[01][0-9]|CLUSTERMAP_SPEED_BADGE_SIZE=120) ;;
    CLUSTERMAP_SPEED_BADGE_LEFT=-1|CLUSTERMAP_SPEED_BADGE_LEFT=[0-9]|CLUSTERMAP_SPEED_BADGE_LEFT=[1-9][0-9]|CLUSTERMAP_SPEED_BADGE_LEFT=[1-9][0-9][0-9]) ;;
    CLUSTERMAP_SPEED_BADGE_RIGHT=-1|CLUSTERMAP_SPEED_BADGE_RIGHT=[0-9]|CLUSTERMAP_SPEED_BADGE_RIGHT=[1-9][0-9]|CLUSTERMAP_SPEED_BADGE_RIGHT=[1-9][0-9][0-9]) ;;
    CLUSTERMAP_SPEED_BADGE_TOP=-1|CLUSTERMAP_SPEED_BADGE_TOP=[0-9]|CLUSTERMAP_SPEED_BADGE_TOP=[1-9][0-9]|CLUSTERMAP_SPEED_BADGE_TOP=[1-9][0-9][0-9]) ;;
    CLUSTERMAP_SPEED_BADGE_BOTTOM=-1|CLUSTERMAP_SPEED_BADGE_BOTTOM=[0-9]|CLUSTERMAP_SPEED_BADGE_BOTTOM=[1-9][0-9]|CLUSTERMAP_SPEED_BADGE_BOTTOM=[1-9][0-9][0-9]) ;;
    GAL_PLAYER_NVSS_DIRECT=0|GAL_PLAYER_NVSS_DIRECT=1) ;;
    CLUSTERMAP_MEDIA_TEXT_CALL=0|CLUSTERMAP_MEDIA_TEXT_CALL=1) ;;
    CLUSTERMAP_AUDIO_FIX=0|CLUSTERMAP_AUDIO_FIX=1) ;;
    CLUSTERMAP_TEL_KEY_PLAY=0|CLUSTERMAP_TEL_KEY_PLAY=1) ;;
    CLUSTERMAP_HEATER_KEY=0|CLUSTERMAP_HEATER_KEY=log|CLUSTERMAP_HEATER_KEY=toggle) ;;
    CLUSTERMAP_HEATER_KEY_POPUP=0|CLUSTERMAP_HEATER_KEY_POPUP=1) ;;
    CLUSTERMAP_CAR_KEY=0|CLUSTERMAP_CAR_KEY=log|CLUSTERMAP_CAR_KEY=lift) ;;
    CLUSTERMAP_CAR_KEY_POPUP=0|CLUSTERMAP_CAR_KEY_POPUP=1) ;;
    CLUSTERMAP_CAR_KEY_FLASH=0|CLUSTERMAP_CAR_KEY_FLASH=1) ;;
    *) echo "usage: $0 KEY VALUE phone|reboot|now \"what\"" >&2; exit 2 ;;
esac
case "$WHEN" in
    phone|reboot|now) ;;
    *) echo "usage: $0 KEY VALUE phone|reboot|now \"what\"" >&2; exit 2 ;;
esac

if [ ! -r "$CONF" ]; then
    echo "The cluster map is not installed: install it first."
    exit 1
fi
NOW=`sed -n "s/^[ 	]*$KEY[ 	]*=[ 	]*\([^ 	]*\)[ 	]*\$/\1/p" "$CONF" | sed -n '1p'`
if [ "$NOW" = "$VAL" ]; then
    echo "$WHAT: already set. Nothing changed."
    exit 3
fi

mount -uw "$APP_MOUNT" 2>/dev/null || { echo "Cannot remount $APP_MOUNT read-write. Nothing changed."; exit 1; }
APP_WRITABLE=1
trap app_mount_finish 0 1 2 15

# Every active line of the key goes, one new line is added: the hook and the
# player both take the first line they find.
set_line()
{
    if [ -f "$1" ]; then
        sed "/^[ 	]*$KEY[ 	]*=/d" "$1" > "$1.new" 2>/dev/null || { rm -f "$1.new"; return 1; }
    else
        : > "$1.new" 2>/dev/null || return 1
    fi
    echo "$KEY=$VAL" >> "$1.new" || { rm -f "$1.new"; return 1; }
    grep "^$KEY=$VAL\$" "$1.new" >/dev/null 2>&1 || { rm -f "$1.new"; return 1; }
    mv "$1.new" "$1" 2>/dev/null || { rm -f "$1.new"; return 1; }
    chmod 644 "$1" 2>/dev/null
    return 0
}
if ! set_line "$CONF"; then
    echo "Could not write $CONF. Nothing changed."
    exit 1
fi
set_line "$OWNER" || echo "Note: the choice could not be saved for the next install; it holds until then."
sync
echo "$WHAT."
if [ "$WHEN" = reboot ]; then
    echo "Hold the power button for 10 seconds to reboot the unit."
elif [ "$WHEN" = now ]; then
    echo "Counts within a few seconds, no reboot needed."
else
    echo "Reconnect the phone: unplug it and plug it in again (or the wireless"
    echo "adapter). Or: ClusterMapAndroidAuto > Restart the Android Auto map now."
fi
exit 0
