#!/bin/sh
# The turn-by-turn arrows jar (adi961's VCAndroidAuto.jar) and the cluster map
# cannot both be active: with the jar loaded, the cluster goes blank when a
# route starts. This script switches the jar on and off through lsd_jar.sh.
#
#   turn_by_turn.sh remove    take its line out (done by the map installer)
#   turn_by_turn.sh restore   put it back, only if "remove" took it out
#   turn_by_turn.sh install   copy the bundled jar if needed and add its line
#   turn_by_turn.sh uninstall take it out again, only if "install" added it
#   turn_by_turn.sh keep_own  before ours goes in: copy the owner's own jar,
#                             which "remove" had parked; "uninstall" puts it back
#
# Reboot afterwards.
PATH=/proc/boot:/bin:/usr/bin:/usr/sbin:/sbin:/mnt/app/armle/bin:/mnt/app/armle/sbin:/mnt/app/armle/usr/bin:/mnt/app/armle/usr/sbin:$PATH
export PATH
set -eu

HERE=`cd "\`dirname "$0"\`" && pwd`
NAME=VCAndroidAuto.jar
MARKER=/mnt/app/eso/hmi/lsd/.aacluster_tbt_removed
ADDED=/mnt/app/eso/hmi/lsd/.aacluster_tbt_added
OWN=/mnt/app/eso/hmi/lsd/.aacluster_tbt_own.jar
JARS=/mnt/app/eso/hmi/lsd/jars
JARS_OFF=/mnt/app/eso/hmi/lsd/jars_off
size() { wc -c < "$1" 2>/dev/null | sed 's/ //g'; }
mark() { mount -uw /mnt/app 2>/dev/null || true; if [ "$1" = set ]; then : > "$MARKER"; else rm -f "$MARKER"; fi; mount -ur /mnt/app 2>/dev/null || true; }
mark_added() { mount -uw /mnt/app 2>/dev/null || true; if [ "$1" = set ]; then : > "$ADDED"; else rm -f "$ADDED"; fi; mount -ur /mnt/app 2>/dev/null || true; }

case "${1:-}" in
    remove)
        if sh "$HERE/lsd_jar.sh" loaded $NAME; then
            sh "$HERE/lsd_jar.sh" remove $NAME
            mark set
        else
            echo "$NAME is not loaded; nothing to remove."
        fi ;;
    restore)
        if [ -f "$MARKER" ]; then
            # No source file: "remove" left the owner's own jar on the unit
            # (or in jars_off on Audi), and that is the one to put back. The
            # bundled build would replace it, on firmware it may not fit.
            sh "$HERE/lsd_jar.sh" add $NAME
            mark clear
        else
            echo "The installer did not remove a turn-by-turn jar on this unit; nothing to restore."
        fi ;;
    install)
        if grep -q 'libgal_hook.so' /mnt/system/etc/eso/production/smartphone_integrator.json 2>/dev/null; then
            echo "The cluster map is installed. Uninstall it first; the two cannot run together." >&2; exit 1
        fi
        if sh "$HERE/lsd_jar.sh" loaded $NAME; then
            if [ -f "$ADDED" ]; then
                # Ours: replaced when the card has another build.
                sh "$HERE/lsd_jar.sh" add $NAME "$HERE/thirdparty/$NAME"
            else
                echo "$NAME is already loaded; nothing to add."
            fi
        else
            sh "$HERE/lsd_jar.sh" add $NAME "$HERE/thirdparty/$NAME"
            mark_added set
        fi
        mark clear ;;
    uninstall)
        if [ -f "$ADDED" ]; then
            sh "$HERE/lsd_jar.sh" remove $NAME
            if [ -f "$OWN" ]; then
                # On Audi a jar out of use is in jars_off, elsewhere it stays put.
                TO="$JARS/$NAME"
                if [ -f "$JARS_OFF/$NAME" ]; then TO="$JARS_OFF/$NAME"; fi
                mount -uw /mnt/app 2>/dev/null || true
                if cp -p "$OWN" "$TO.new" && [ "`size "$TO.new"`" = "`size "$OWN"`" ] && mv "$TO.new" "$TO"; then
                    rm -f "$OWN"
                    echo "Your own $NAME is back in its place."
                else
                    rm -f "$TO.new"
                    mount -ur /mnt/app 2>/dev/null || true
                    echo "Could not put your own $NAME back; it is kept as $OWN." >&2
                    exit 1
                fi
                mount -ur /mnt/app 2>/dev/null || true
            fi
            mark_added clear
        else
            echo "This package did not add the turn-by-turn jar; it was left alone."
        fi ;;
    keep_own)
        # Only a jar that "remove" parked is the owner's; ours has the other marker.
        if [ -f "$MARKER" ] && [ ! -f "$ADDED" ] && [ ! -f "$OWN" ]; then
            FROM=
            if [ -f "$JARS/$NAME" ]; then FROM="$JARS/$NAME"; elif [ -f "$JARS_OFF/$NAME" ]; then FROM="$JARS_OFF/$NAME"; fi
            if [ -n "$FROM" ]; then
                mount -uw /mnt/app 2>/dev/null || true
                if cp -p "$FROM" "$OWN" && [ "`size "$FROM"`" = "`size "$OWN"`" ]; then
                    mount -ur /mnt/app 2>/dev/null || true
                else
                    rm -f "$OWN"
                    mount -ur /mnt/app 2>/dev/null || true
                    exit 1
                fi
            fi
        fi
        exit 0 ;;
    *) echo "usage: $0 remove|restore|install|uninstall|keep_own" >&2; exit 2 ;;
esac
echo "Reboot the unit to apply."
