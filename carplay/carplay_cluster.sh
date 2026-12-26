#!/bin/ksh
# CarPlay map on the cluster: runs stream-player while CarPlay sends its
# cluster video, and stops it when CarPlay stops.
#
#   carplay_cluster.sh <dio_manager pid>
#
# Started by libcarplay_cluster.so when dio_manager (CarPlay) starts; ends
# when that dio_manager does. harman-f's libaltscreen111.so, in the same
# process, receives CarPlay's cluster stream and serves it as H.264 on
# 127.0.0.1:19820, at the cluster map window's size (set by the installer).
# While it does, it writes "streaming" to its state file.
# The player draws that stream on the cluster exactly as it draws Android
# Auto's, and on SIGTERM gives the cluster back to the stock map.
# expr is in /mnt/app/armle/usr/bin on this unit (Golf R log: "expr: cannot execute").
PATH=/proc/boot:/bin:/usr/bin:/usr/sbin:/sbin:/eso/bin:/mnt/app/eso/bin:/mnt/app/navigation:/mnt/app/armle/bin:/mnt/app/armle/usr/bin
export PATH

OWNER=${1:-}
PLAYER=/mnt/app/navigation/stream-player
SOURCE=tcp://127.0.0.1:19820
STATE=/tmp/mibr-carplay111.state
PIDFILE=/tmp/carplay_cluster.pid
PLAYER_LOG=/tmp/stream-player-carplay.log
PLAYER_PID=
PLAYER_START=0
PRIVATE_ROUTE=/tmp/k3663-cluster-route
AUDI_PREFERENCE=/tmp/k3663-carplay-audi.$$
# CarPlay's cover art for the cockpit's media page (carplay/cover); optional.
COVER=/mnt/app/eso/lib/gal_dualscreen/carplay_cover
COVER_PID=

log() { echo "carplay_cluster $*"; }

[ -n "$OWNER" ] || { log "no dio_manager pid given"; exit 2; }
[ -x "$PLAYER" ] || { log "no player at $PLAYER"; exit 3; }

# One supervisor at a time: a dio_manager restart starts a new one.
if [ -r "$PIDFILE" ]; then
    OLD=`cat "$PIDFILE" 2>/dev/null`
    if [ -n "$OLD" ] && [ "$OLD" != $$ ] && kill -0 "$OLD" 2>/dev/null; then
        kill "$OLD" 2>/dev/null
        sleep 1
    fi
fi
echo $$ > "$PIDFILE"
# The player records a preference against the existing CarPlay control
# generation. A consumer restart keeps it; a new generation does not.
[ -f "$AUDI_PREFERENCE" ] && rm -f "$AUDI_PREFERENCE"

player_running() { [ -n "$PLAYER_PID" ] && kill -0 "$PLAYER_PID" 2>/dev/null; }

reap_player() {
    wait "$PLAYER_PID" 2>/dev/null
    result=$?
    PLAYER_PID=
    if [ -f "$PRIVATE_ROUTE" ]; then
        log "private route still pending after player exit $result; checking stock restoration"
        "$PLAYER" --no-ack --restore-private-route "$SOURCE" >> "$PLAYER_LOG" 2>&1 ||
            log "private route restoration is unconfirmed"
    fi
}

stop_player() {
    [ -n "$PLAYER_PID" ] || return
    if player_running; then
        log "stopping player $PLAYER_PID ($1)"
        kill -TERM "$PLAYER_PID" 2>/dev/null
        n=0
        # It restores the stock map before it exits; allow it the time.
        while player_running && [ $n -lt 8 ]; do sleep 1; n=`expr $n + 1`; done
        if player_running; then
            kill -9 "$PLAYER_PID" 2>/dev/null
        fi
    fi
    reap_player
}

cleanup() {
    [ -n "$COVER_PID" ] && kill -TERM "$COVER_PID" 2>/dev/null
    stop_player "supervisor exit"
    [ -f "$AUDI_PREFERENCE" ] && rm -f "$AUDI_PREFERENCE"
    [ "`cat $PIDFILE 2>/dev/null`" = $$ ] && rm -f "$PIDFILE"
}
trap cleanup 0
trap 'exit 0' 1 2 15

log "started for dio_manager $OWNER"
if [ -x "$COVER" ]; then
    "$COVER" "$OWNER" &
    COVER_PID=$!
fi
FAILS=0
RETRY_AT=0
while kill -0 "$OWNER" 2>/dev/null; do
    CUR=`cat "$STATE" 2>/dev/null`
    if [ "$CUR" = streaming ]; then
        if ! player_running; then
            if [ -n "$PLAYER_PID" ]; then
                # It ended on its own while CarPlay still streams. Only a
                # player that dies within 30 s counts as a quick failure: one
                # that ran for minutes before the hook reset its stream is
                # not failing, and counting those made the cluster stay on
                # the car's map after the fifth reset of a drive (#10, #43).
                reap_player
                if [ `expr ${SECONDS%%.*} - $PLAYER_START` -ge 30 ]; then
                    FAILS=0
                fi
                FAILS=`expr $FAILS + 1`
                # From the fifth quick failure in a row, wait longer before
                # each new try (5, 10, 20, 40, then every 60 s) for as long as
                # CarPlay streams. Up to v1.2.20 it gave up here, and a lag
                # burst from a wireless adapter (five resets in a minute after
                # an 18-minute run) left the car's map up until CarPlay was
                # reconnected (#307).
                if [ $FAILS -ge 5 ]; then
                    case $FAILS in
                        5) DELAY=5 ;; 6) DELAY=10 ;; 7) DELAY=20 ;; 8) DELAY=40 ;; *) DELAY=60 ;;
                    esac
                    RETRY_AT=`expr ${SECONDS%%.*} + $DELAY`
                    log "player failed $FAILS times in a row; next try in $DELAY s while CarPlay streams"
                else
                    sleep 2
                fi
            fi
            if [ ${SECONDS%%.*} -lt $RETRY_AT ]; then
                sleep 1
                continue
            fi
            log "CarPlay cluster stream is up; starting player"
            # /tmp is the unit's RAM: start the log over past 1 MB, as the
            # Android Auto player does (vc_player_mgr.c).
            if [ -f "$PLAYER_LOG" ] && [ "`wc -c < "$PLAYER_LOG" | sed 's/ //g'`" -gt 1048576 ]; then
                : > "$PLAYER_LOG"
            fi
            echo "==== stream-player for CarPlay ====" >> "$PLAYER_LOG"
            CLUSTER_MENU_CARPLAY_SUPERVISED=1 "$PLAYER" --no-ack "$SOURCE" >> "$PLAYER_LOG" 2>&1 &
            PLAYER_PID=$!
            PLAYER_START=${SECONDS%%.*}
        fi
    else
        [ -n "$PLAYER_PID" ] && stop_player "stream state ${CUR:-none}"
        FAILS=0
        RETRY_AT=0
    fi
    sleep 1
done
log "dio_manager $OWNER is gone"
