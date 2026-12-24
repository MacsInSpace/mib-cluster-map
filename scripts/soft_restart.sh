#!/bin/sh
# Restart the cluster map without a reboot (test, green menu and settings page).
#
# The hook lives in gal, the unit's Android Auto program. smartphone_integrator
# starts gal when a phone (or wireless adapter) connects, gal ends when it goes,
# and the next gal reads gal_dualscreen.conf again: every car's log shows a new
# gal pid per connection, and #312's frame size changed within one boot. So a
# setting changed in the menu counts at the next connection. This script makes
# that connection happen when unplugging isn't handy (a wireless adapter in the
# glovebox): it ends gal, and smartphone_integrator starts it again at once
# (children.gal in smartphone_integrator.json: restartDelay 0). Android Auto
# drops and comes back, as if the cable had been pulled.
#
# smartphone_integrator gives gal only a few restarts before it waits
# (maxRuntimeRetries 2, retriesBeforeDowntime 3, downtime 10 s), so this runs at
# most 3 times per boot; after that, unplug the phone. Nothing is written
# anywhere but /tmp (RAM).
#
# Exit 0: restarted. 3: nothing to restart (no phone connected). 1: failed.
PATH=/proc/boot:/bin:/usr/bin:/usr/sbin:/sbin:/mnt/app/armle/bin:/mnt/app/armle/sbin:/mnt/app/armle/usr/bin:/mnt/app/armle/usr/sbin:$PATH
export PATH
COUNT_FILE=/tmp/clustermap_restarts
MAX_PER_BOOT=3

# gal's pid from the process list: the line whose program ends in /apps/gal.
gal_pid()
{
    pidin ar 2>/dev/null | awk '$2 ~ /\/apps\/gal$/ { print $1; exit }'
}

PID=`gal_pid`
if [ -z "$PID" ]; then
    echo "Android Auto is not running (no phone connected), so there is nothing to"
    echo "restart: changed settings count when the phone connects."
    exit 3
fi
N=0
if [ -f "$COUNT_FILE" ]; then
    N=`wc -l < "$COUNT_FILE" | sed 's/ //g'`
fi
if [ "$N" -ge "$MAX_PER_BOOT" ]; then
    echo "The cluster map was restarted $N times since the unit started; the unit"
    echo "allows Android Auto only a few. Unplug the phone and plug it in again instead."
    exit 1
fi
echo "restart pid=$PID" >> "$COUNT_FILE" 2>/dev/null

echo "Restarting the cluster map: Android Auto stops and comes back (about 10 s)."
kill -TERM "$PID" 2>/dev/null || {
    echo "Could not stop Android Auto (pid $PID). Nothing changed: unplug the phone instead."
    exit 1
}
if ! command -v sleep >/dev/null 2>&1; then
    echo "Asked Android Auto to stop. It starts again by itself."
    exit 0
fi
# gal has 6 s to stop (stopTimeout); then the unit starts a new one.
I=0
while [ $I -lt 20 ]; do
    sleep 1
    I=`expr $I + 1`
    NEW=`gal_pid`
    if [ -n "$NEW" ] && [ "$NEW" != "$PID" ]; then
        echo "Android Auto started again (pid $NEW): the cluster map uses the current settings."
        exit 0
    fi
done
NEW=`gal_pid`
if [ "$NEW" = "$PID" ]; then
    echo "Android Auto did not stop within 20 s. Unplug the phone and plug it in again."
    exit 1
fi
echo "Android Auto stopped and has not started again yet. If the phone does not"
echo "reconnect within a minute, unplug it and plug it in again."
exit 0
