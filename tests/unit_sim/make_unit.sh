# Runs inside the simulator image. Lays out a fake head unit from /unit (one
# real unit's files: gal, lsd.sh, smartphone_integrator.json and, when the
# unit has them, libautoreceiver.so, gal.json) and stubs the unit-only
# programs. Stub calls are logged to /tmp/stub_calls.txt.
#   make_unit.sh <train> <cockpit window WxH | none>
set -eu
TRAIN=$1; WIN=${2:-none}
mkdir -p /mnt/app/eso/bin/apps /mnt/app/eso/lib /mnt/app/eso/hmi/lsd/jars /mnt/app/navigation /mnt/app/root \
         /mnt/app/armle/bin /mnt/system/etc/eso/production /net/rcc/dev/shmem /net/mmx.mibhigh.net/fs /fs /ifs
[ -e /eso ] || ln -s /mnt/app/eso /eso
[ -e /etc/eso ] || ln -s /mnt/system/etc/eso /etc/eso
cp /unit/gal /mnt/app/eso/bin/apps/gal
cp /unit/smartphone_integrator.json /mnt/system/etc/eso/production/
if [ -f /unit/gal.json ]; then cp /unit/gal.json /mnt/system/etc/eso/production/; fi
cp /unit/lsd.sh /mnt/app/eso/hmi/lsd/lsd.sh
if [ -f /unit/libautoreceiver.so ]; then cp /unit/libautoreceiver.so /mnt/app/eso/lib/; fi
if [ -f /unit/libairplay.so ]; then cp /unit/libairplay.so /mnt/app/eso/lib/; fi
if [ -f /unit/libautoreceiver_qnx.so.1 ]; then cp /unit/libautoreceiver_qnx.so.1 /mnt/app/eso/lib/; fi
# Every jar lsd.sh starts exists on a real unit; collections do not carry them.
for j in `sed -n 's|.*lsd/jars/\([A-Za-z0-9_.-]*\.jar\).*|\1|p' /unit/lsd.sh`; do
    if [ -f "/unit/jars/$j" ]; then cp "/unit/jars/$j" /mnt/app/eso/hmi/lsd/jars/
    else echo "placeholder for $j, as found on the unit" > "/mnt/app/eso/hmi/lsd/jars/$j"; fi
done
echo "Current train = '$TRAIN'" > /net/rcc/dev/shmem/version.txt
# The unit's own lsd.jxe when its folder has one: the installer picks jars
# by its size (wheel zoom, cover art, view sync). Empty otherwise.
if [ -f /unit/lsd.jxe ]; then cp /unit/lsd.jxe /ifs/lsd.jxe; else : > /ifs/lsd.jxe; fi
[ -e /net/mmx.mibhigh.net/fs/sda0 ] || ln -s /fs/sda0 /net/mmx.mibhigh.net/fs/sda0
stub() {
    f=$1; n=${f##*/}; shift
    rm -f "$f" "/usr/bin/$n" "/sbin/$n" "/bin/$n"
    { echo '#!/bin/sh'; echo "echo \"$n \$*\" >> /tmp/stub_calls.txt"
      for l in "$@"; do echo "$l"; done; } > "$f"
    chmod 755 "$f"
}
# The menu screen, as the SD update copies it before the final script runs,
# pointing at another card slot: a script that rewrites it before the checks
# and the backup (rule 14) changes the unit during "collect".
if [ -f /card/ClusterMap/GEM/cluster-map.esd ]; then
    mkdir -p /mnt/app/eso/hmi/engdefs
    sed 's|"/[^"]*/ClusterMap/GEM/|"/fs/sdb0/ClusterMap/GEM/|' /card/ClusterMap/GEM/cluster-map.esd > /mnt/app/eso/hmi/engdefs/cluster-map.esd
fi
stub /bin/mount 'exit 0'
# df -k as the owner's Golf prints it (unit_dump/state/df.txt), including the
# read-only image mounted inside /mnt/app/eso/lib that is always 100% full.
# /tmp/sim_free_app and /tmp/sim_free_sys set the free KB for a scenario.
stub /bin/df 'A=`cat /tmp/sim_free_app 2>/dev/null || echo 492689`; S=`cat /tmp/sim_free_sys 2>/dev/null || echo 572`' \
     'echo "/dev/fs0p1                  1920      1347       $S      71%  /mnt/system     "' \
     'echo "/dev/mnand0t177          1404880    912191    $A      65%  /mnt/app/       "' \
     'echo "/mnt/app/eso/lib/ic        25584     25584         0     100%  /mnt/app/eso/lib"' \
     'echo "/dev/sda0t11             7709824    211264   7498560       3%  /fs/sda0/       "'
stub /bin/sync 'exit 0'
# /tmp on a unit is a link to /dev/shmem (shared memory): no folder can be made
# there, and "mkdir -p /tmp" itself fails with "File exists" (Golf, 2026-12-24).
cp /bin/mkdir /simtools/mkdir.real
stub /bin/mkdir 'for a; do case "$a" in /tmp|/tmp/*) echo "mkdir: $a: File exists" >&2; exit 1 ;; esac; done' 'exec /simtools/mkdir.real "$@"'
stub /bin/slay 'exit 1'
stub /bin/on 'while [ $# -gt 0 ]; do case "$1" in -p|-P) shift; shift ;; -*) shift ;; *) break ;; esac; done; exec "$@"'
# The real process list, as pidin ar shows it (pid, program, arguments), so a
# check that greps it also finds its own grep, as on a unit.
stub /bin/pidin 'echo "     pid name"; echo "  12345 /mnt/app/eso/bin/apps/gal"; for d in /proc/[0-9]*; do a=`/simtools/tr "\\000" " " < $d/cmdline 2>/dev/null`; [ -z "$a" ] || echo "  ${d#/proc/} $a"; done; exit 0'
stub /mnt/app/eso/bin/jsonlint 'echo "[jsonlint]: checking file $2  OK, time=6[ms]"; exit 0'
if [ "$WIN" = none ]; then KOMBI=
else KOMBI="echo \"	33  	window    	${WIN%x*}  x ${WIN#*x} 	2   		DISPLAYABLE_KOMBI_MAP_VIEW\""
fi
stub /mnt/app/eso/bin/apps/dmdt 'case "$1" in gd)' \
    'echo "displaymanager knows 3 displayables:"' \
    'echo "	ID:	type:		size:		#buffer:	dsi-name (guessed using ID & dsi 2.11.27):"' \
    'echo "	16  	window    	1280 x 640 	2   		DISPLAYABLE_HMI"' \
    "$KOMBI" \
    'echo "	3   	window    	800  x 480 	2   		--" ;;' \
    '*) echo "display 4: context 70" ;; esac; exit 0'
echo "fake unit: $TRAIN, cockpit window $WIN"
