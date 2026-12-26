# Runs inside the simulator image, after make_unit.sh. Drives the card the way
# a unit does and prints one "RESULT <name> <PASS|FAIL> <detail>" line per
# check, plus "CODE <script> <exit code>" for every green menu script.
# /card = the card contents (read-only), /simtools = harness-only tools.
# No set -e here: every check must run.
T=/simtools
CARD=/fs/sda0; PKG=$CARD/ClusterMap
sum() { awk -v f="$2" '$2 == f { print $1 }' "$1"; }
res() { echo "RESULT $1 $2 $3"; }
snap() { find /mnt/app /mnt/system -type f | $T/sort | while read f; do $T/md5sum "$f"; done > "$1"; }
# Messages only the shell or a missing program prints.
shell_noise() {
    grep -n -e '\[[0-9][0-9]*\]: ' -e 'parameter not set' -e 'syntax error' -e 'bad substitution' \
         -e 'cannot execute' -e 'bad number' -e 'is not an identifier' "$@" 2>/dev/null
}
run_update() {   # $1 = name; leaves update_result.txt
    PATH=/proc/boot:$PATH sh $PKG/final/update_run.sh $CARD 32 /net/mmx.mibhigh.net/fs/sda0 > /tmp/$1.out 2>&1
    echo $? > /tmp/$1.code
    cp $PKG/update_result.txt /tmp/$1.result 2>/dev/null || : > /tmp/$1.result
    if N=`shell_noise /tmp/$1.out /tmp/$1.result`; then res "$1.shell" FAIL "`echo "$N" | head -3`"; else res "$1.shell" PASS -; fi
}
expect() {   # $1 name, $2 marker
    if grep -q "$2" /tmp/$1.result; then res "$1" PASS "$2"
    else res "$1" FAIL "no $2; last lines: `grep -v '^$' /tmp/$1.result | tail -3`"; fi
}

mkdir -p $CARD && cp -R /card/. $CARD/
rm -f $PKG/update_result*.txt $PKG/logs/* 2>/dev/null
# The card's helpers are ARM QNX programs; the host build stands in.
if [ -x /sim/profile_check ]; then cp /sim/profile_check $PKG/profile_check; fi
[ -z "${CONF_EDIT:-}" ] || for kv in $CONF_EDIT; do
    sed "s|^#*${kv%%=*}=.*|$kv|" $PKG/gal_dualscreen.conf > /tmp/conf.new && cp /tmp/conf.new $PKG/gal_dualscreen.conf
    grep -q "^$kv\$" $PKG/gal_dualscreen.conf || echo "$kv" >> $PKG/gal_dualscreen.conf
done
snap /tmp/snap0
mkdir -p /out/before /out/after
cp /mnt/app/eso/hmi/lsd/lsd.sh /mnt/system/etc/eso/production/smartphone_integrator.json /out/before/

# 1. collect only: must change nothing on the unit
: > "$PKG/COLLECT.txt"; run_update collect; rm -f "$PKG/COLLECT.txt"
snap /tmp/snapc
if $T/cmp -s /tmp/snap0 /tmp/snapc; then res collect.untouched PASS -; else res collect.untouched FAIL "unit files changed"; fi

# 2. fresh install
: > $CARD/Swdlautorun.txt
run_update install
if [ -f /unit/expect_refuse ]; then
    # A train the package does not support: a clear refusal, nothing changed.
    expect install "NOT SUPPORTED"
    snap /tmp/snap1
    if $T/cmp -s /tmp/snap0 /tmp/snap1; then res refuse.untouched PASS -; else res refuse.untouched FAIL "`$T/diff /tmp/snap0 /tmp/snap1 | grep '^[<>]' | $T/cut -c37- | $T/sort -u | head -5`"; fi
    mkdir -p /out && cp /tmp/*.out /tmp/*.result /out/ 2>/dev/null
    echo "SCENARIOS-DONE"; exit 0
fi
expect install CLUSTERMAP_INSTALL_OK
# No warning about something this unit does not have.
if grep -q "older cluster renderer" /tmp/install.result; then res install.no_false_warning FAIL "`grep -m1 'older cluster renderer' /tmp/install.result | cut -c1-90`"; else res install.no_false_warning PASS -; fi
if [ -f $CARD/_Swdlautorun.txt ] && [ ! -f $CARD/Swdlautorun.txt ]; then res install.autorun_off PASS -; else res install.autorun_off FAIL "Swdlautorun.txt still armed"; fi
# "auto" settings: none left in the installed copy, and on only where the
# train has the word (K3663 wheel keys, P4526 ACK every frame).
IC=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
if grep -q '^[A-Z_]*=auto[ 	]*$' $IC 2>/dev/null && ! grep -q '^GAL_PLAYER_PRIORITY_CAP=auto' $IC; then
    res install.auto_resolved FAIL "`grep -m2 '=auto' $IC | tr '\n' ' '`"
else res install.auto_resolved PASS -; fi
case "`cat /net/rcc/dev/shmem/version.txt`" in
    *K3663*) WANT_WK=remap WANT_ACK=0 ;; *P4526*) WANT_WK=0 WANT_ACK=1 ;; *) WANT_WK=0 WANT_ACK=0 ;;
esac
GOT_WK=`sed -n 's/^CLUSTERMAP_WHEEL_KEYS=//p' $IC | head -1`; GOT_ACK=`sed -n 's/^GAL_ACK_EVERY_FRAME=//p' $IC | head -1`
if [ "$GOT_WK/$GOT_ACK" = "$WANT_WK/$WANT_ACK" ]; then res install.auto_values PASS "$GOT_WK/$GOT_ACK"
else res install.auto_values FAIL "wheel keys $GOT_WK (want $WANT_WK), ack $GOT_ACK (want $WANT_ACK)"; fi
# CarPlay view areas: with the setting and a view's insets, a CarPlay install
# writes one line per view for harman-f's hook.
VA=/mnt/app/root/mibr-carplay111-viewareas.conf
case " $CONF_EDIT " in
    *" CLUSTERMAP_CARPLAY_VIEW_AREAS=1 "*)
        if [ ! -f /mnt/app/root/mibr-carplay111-safearea.conf ]; then res install.view_areas PASS "no CarPlay map here"
        elif grep -q '^sport [0-9]* [0-9]* [0-9]* [0-9]*$' $VA 2>/dev/null; then res install.view_areas PASS "`grep '^sport' $VA`"
        else res install.view_areas FAIL "no sport line in $VA"; fi ;;
    *" CLUSTERMAP_FIT_DIALS=1 "*) ;;   # install.fit below
    *) if [ -f $VA ]; then res install.view_areas FAIL "$VA written without the setting"; else res install.view_areas PASS off; fi ;;
esac
# Fit to dials: lines for the views this car has, in the window installed, and
# none without the setting; the owner's own Large insets stay.
FITL=`grep '^GAL_SECONDARY_FIT_' $IC | tr '\n' ' '`
case " $CONF_EDIT " in
    *" CLUSTERMAP_FIT_DIALS=1 "*)
        W=`sed -n 's/^GAL_PLAYER_WINDOW=//p' $IC | head -1`
        case "`cat /net/rcc/dev/shmem/version.txt`:$W" in
            *_AUG22_*:1440x45[45]|*_AU37x_*:1440x455) WANT=3 ;;
            *_VW*:1010x376|*_SEG*:1010x376|*_SKG*:1010x376) WANT=1 ;;
            *) WANT=0 ;;
        esac
        if grep -q '^GAL_SECONDARY_LARGE_INSETS=[0-9]' $IC; then
            if [ $WANT = 3 ]; then WANT=2; fi
            case "$FITL" in *FIT_LARGE*) WANT=own-large-lost ;; esac
        fi
        N=`grep -c "^GAL_SECONDARY_FIT_[A-Z]*=$W:[0-9]*,[0-9]*,[0-9]*,[0-9]*$" $IC || :`
        if [ "$N" = "$WANT" ]; then res install.fit PASS "$W $FITL"; else res install.fit FAIL "$N lines, want $WANT: $FITL"; fi
        if [ ! -f /mnt/app/root/mibr-carplay111-safearea.conf ]; then res install.fit_carplay PASS "no CarPlay map here"
        elif [ "$WANT" != 2 ] && [ "$WANT" != 3 ]; then
            if [ -f $VA ]; then res install.fit_carplay FAIL "view areas on a one-view cockpit"; else res install.fit_carplay PASS "one area"; fi
        elif grep -q '^large ' $VA 2>/dev/null && grep -q '^sport ' $VA; then res install.fit_carplay PASS "`cat $VA | tr '\n' ' '`"
        else res install.fit_carplay FAIL "no view lines in $VA"; fi ;;
    *) if [ -n "$FITL" ]; then res install.fit FAIL "written without the setting: $FITL"; else res install.fit PASS off; fi ;;
esac
# The cockpit window (#290): an owner's GAL_PLAYER_WINDOW wins, then a
# makewindow train's profile window (K0730 1440x454), then the listed one.
GOT_WIN=`sed -n 's/^Cluster map window: \([0-9]*x[0-9]*\) .*/\1/p' /tmp/install.result | head -1`
WANT_WIN=`echo " $CONF_EDIT " | sed -n 's/.* GAL_PLAYER_WINDOW=\([0-9]*x[0-9]*\) .*/\1/p'`
if [ -z "$WANT_WIN" ]; then
    case "`cat /net/rcc/dev/shmem/version.txt`" in
        *_CN_AUG22_K0730*) WANT_WIN=1440x454 ;;
        *) [ "${SIM_WIN:-none}" = none ] || WANT_WIN=$SIM_WIN ;;
    esac
fi
if [ -z "$WANT_WIN" ]; then res install.window PASS "not listed: $GOT_WIN"
elif [ "$GOT_WIN" = "$WANT_WIN" ]; then res install.window PASS "$GOT_WIN"
else res install.window FAIL "window $GOT_WIN (want $WANT_WIN)"; fi
# A deliberate size is kept from the player's correction (window_keep, #290):
# only when the owner set GAL_PLAYER_WINDOW or the train is makewindow.
GOT_KEEP=`cat /mnt/app/eso/lib/gal_dualscreen/window_keep 2>/dev/null`
WANT_KEEP=`echo " $CONF_EDIT " | sed -n 's/.* GAL_PLAYER_WINDOW=\([0-9]*x[0-9]*\) .*/\1/p'`
if [ -z "$WANT_KEEP" ]; then
    case "`cat /net/rcc/dev/shmem/version.txt`" in *_CN_AUG22_K0730*) WANT_KEEP=1440x454 ;; esac
fi
if [ "$GOT_KEEP" = "$WANT_KEEP" ]; then res install.window_keep PASS "${GOT_KEEP:-none}"
else res install.window_keep FAIL "window_keep '$GOT_KEEP' (want '$WANT_KEEP')"; fi
# CarPlay's frame is even (#301: an odd 455 made the iPhone end every session).
SIJ=/mnt/system/etc/eso/production/smartphone_integrator.json
CPWH="`sed -n 's/.*ALTSCREEN111_WIDTH=\([0-9]*\).*/\1/p' $SIJ | head -1` `sed -n 's/.*ALTSCREEN111_HEIGHT=\([0-9]*\).*/\1/p' $SIJ | head -1`"
if [ "$CPWH" = " " ]; then CPWH=; fi
if [ -z "$CPWH" ]; then res install.carplay_even PASS "no CarPlay map here"
else
    set -- $CPWH
    if [ `expr $1 % 2` = 0 ] && [ `expr $2 % 2` = 0 ]; then res install.carplay_even PASS "${1}x$2"
    else res install.carplay_even FAIL "CarPlay frame ${1}x$2 is odd"; fi
fi
snap /tmp/snap1

# 3. every file the install added is replaced by the next install (the stale
#    jar of v1.2.7: a loaded file was never refreshed). Backups are meant to
#    stay as first written.
$T/cut -c35- /tmp/snap0 > /tmp/files0
STALE=
for f in `$T/cut -c35- /tmp/snap1`; do
    grep -q -x -F "$f" /tmp/files0 && continue
    # NavActiveIgnore.jar: a loaded one may be the owner's own (M.I.B. toolbox
    # installs the same patch) and is left alone on purpose.
    case "$f" in */NavActiveIgnore.jar|*/.aacluster_*|*.original|*.before_*|*.owner.conf|*.bak|*backup*) continue ;; esac
    echo stale-test-junk >> "$f"; STALE="$STALE $f"
done
run_update reinstall; expect reinstall CLUSTERMAP_INSTALL_OK
snap /tmp/snap2
BAD=
for f in $STALE; do
    a=`sum /tmp/snap1 "$f"`; b=`sum /tmp/snap2 "$f"`
    [ "$a" = "$b" ] || BAD="$BAD ${f##*/}"
done
if [ -z "$BAD" ]; then res reinstall.refreshes_files PASS "`echo $STALE | wc -w` files"; else res reinstall.refreshes_files FAIL "kept the old copy:$BAD"; fi
# and a plain second install changes nothing more
run_update again; expect again CLUSTERMAP_INSTALL_OK
snap /tmp/snap3
if $T/cmp -s /tmp/snap2 /tmp/snap3; then res again.idempotent PASS -; else res again.idempotent FAIL "`$T/diff /tmp/snap2 /tmp/snap3 | grep '^[<>]' | $T/cut -c37- | $T/sort -u | head -5`"; fi

# 4. uninstall puts every original file back
: > "$PKG/UNINSTALL.txt"; run_update uninstall; rm -f "$PKG/UNINSTALL.txt"
if grep -q -i "FAILED" /tmp/uninstall.result; then res uninstall FAIL "`grep -i FAILED /tmp/uninstall.result | head -2`"; else res uninstall PASS -; fi
snap /tmp/snap4
cp /mnt/app/eso/hmi/lsd/lsd.sh /mnt/system/etc/eso/production/smartphone_integrator.json /out/after/
BAD=
for f in `$T/cut -c35- /tmp/snap0`; do
    a=`sum /tmp/snap0 "$f"`; b=`sum /tmp/snap4 "$f"`
    # Our own arrows jars, loaded by an earlier release: an install updates
    # them (the stale-jar fix) and an uninstall leaves the newer copy loaded.
    case "$f" in */jars/VCAndroidAuto*.jar) [ -n "$b" ] && continue ;; esac
    # The menu screen the update copied: the uninstall removes it on purpose.
    case "$f" in */engdefs/cluster-map.esd) [ -z "$b" ] && continue ;; esac
    [ "$a" = "$b" ] || BAD="$BAD $f"
done
if [ -z "$BAD" ]; then res uninstall.restores PASS -; else res uninstall.restores FAIL "differs from before install:$BAD"; fi
$T/cut -c35- /tmp/snap4 > /tmp/files4
LEFT=`grep -v -x -F -f /tmp/files0 /tmp/files4 | $T/tr '\n' ' '`
echo "LEFT ${LEFT:-nothing}"
# and an install after an uninstall
run_update back; expect back CLUSTERMAP_INSTALL_OK
# 4a. what the settings page hides its rows by: one CLUSTERMAP_HAS line, known words only
HC=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
if [ -f $HC ]; then
    HN=`grep '^CLUSTERMAP_HAS=' $HC | wc -l | sed 's/ //g'`
    HV=`sed -n 's/^CLUSTERMAP_HAS=//p' $HC`
    HB=
    for w in $HV; do case $w in hwdecode|arrows|carplay|insets|routefix|fit) ;; *) HB="$HB $w" ;; esac; done
    if [ "$HN" = 1 ] && [ -z "$HB" ]; then res facts.line PASS "$HV"; else res facts.line FAIL "lines=$HN unknown=$HB"; fi
fi
# 4b. the settings page's picture writer, from the unit's own copy (mib-settings' mset.sh
# runs it as "writer KEY VALUE"): every size the installer listed as fitting is written
# and reads back; 1080p may be refused while the decoder is software, and must say so.
# Here, while the map package is installed (the menu loop below ends in turn-by-turn
# mode on some trains, which removes it).
PW=/mnt/app/eso/lib/gal_dualscreen/full_frame.sh
PC=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
if [ -f $PW ]; then
    cp $PC /tmp/writer_conf.bak; cp ${PC%.conf}.owner.conf /tmp/writer_own4b.bak 2>/dev/null || : > /tmp/writer_own4b.bak
    for v in `sed -n 's/^CLUSTERMAP_PICTURE_FITS=//p' $PC | tail -1`; do
        sh $PW CLUSTERMAP_PICTURE $v > /tmp/gem_writer_$v.out 2>&1; c=$?
        got=`sed -n 's/^CLUSTERMAP_PICTURE=//p' $PC | tail -1`
        if [ $c -eq 0 ] && [ "$got" = "$v" ]; then res writer.$v PASS -
        elif [ $v = 1080p ] && grep -q 'hardware decoder' /tmp/gem_writer_$v.out; then res writer.$v PASS refused-sw-decoder
        else res writer.$v FAIL "rc=$c got=$got `tail -1 /tmp/gem_writer_$v.out`"; fi
        if N=`shell_noise /tmp/gem_writer_$v.out`; then res writer.$v.shell FAIL "`echo "$N" | head -2`"; fi
    done
    # put the installed state back for the menu tests below
    cp /tmp/writer_conf.bak $PC; cp /tmp/writer_own4b.bak ${PC%.conf}.owner.conf; rm -f /tmp/writer_conf.bak /tmp/writer_own4b.bak
else
    res writer FAIL "full_frame.sh not on the unit"
fi
# 4c. every other row of the settings page, from the unit's own copy of the installer,
# with the card out: each value is kept, read back once, and CarPlay's files follow.
AW=/mnt/app/eso/lib/gal_dualscreen/pkg/scripts/apply_setting.sh
OWN=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.owner.conf
if [ -f $AW ]; then
    pv() { sed -n "s/^$1=//p" $PC | tail -1; }
    # The page's own setter and index, as the page runs them: from its card folder,
    # outside /mnt/app. A row whose index line forgets the writer fails here.
    MS=/opt/page; mkdir -p $MS/apps
    cp $PKG/settings/vw/mset.sh $MS/; cp $PKG/settings/vw/apps/*.idx $MS/apps/
    # aw NAME KEY VALUE [ok|no]
    aw() {
        AW_OLD=`pv $2`
        : > /tmp/clustermap_apply.log
        sh $MS/mset.sh set mib-cluster-map $2 $3 > /tmp/gem_apply_$1.out 2>&1; c=$?
        if [ -z "${4:-}" ] && ! grep -q "^W $2 $AW\$" $MS/apps/mib-cluster-map.idx; then res apply.$1.writer FAIL "no W line for $2"; fi
        if N=`shell_noise /tmp/gem_apply_$1.out /tmp/clustermap_apply.log`; then res apply.$1.shell FAIL "`echo "$N" | head -2`"; fi
        if [ "${4:-ok}" = no ]; then
            if [ $c -ne 0 ] && [ "`pv $2`" = "$AW_OLD" ]; then res apply.$1 PASS refused; else res apply.$1 FAIL "rc=$c now=`pv $2`, was $AW_OLD"; fi
        elif [ $c -eq 0 ] && [ "`pv $2`" = "$3" ] && [ "`grep -c "^$2=" $PC`" = 1 ]; then res apply.$1 PASS -
        else res apply.$1 FAIL "rc=$c now=`pv $2`: `tail -1 /tmp/gem_apply_$1.out`"; fi
    }
    mv $PKG $CARD/ClusterMap.out
    snap /tmp/snapw0
    cp $PC /tmp/writer_conf.bak; cp $OWN /tmp/writer_own.bak 2>/dev/null || : > /tmp/writer_own.bak
    AT=`pv CLUSTERMAP_AA_TOP`; AL=`pv CLUSTERMAP_AA_LEFT`
    AN=`expr $AT + 1`
    aw aa_top CLUSTERMAP_AA_TOP $AN
    aw aa_toobig CLUSTERMAP_AA_TOP 400 no
    aw aa_junk CLUSTERMAP_AA_LEFT 1x no
    WANT="$AN,`pv CLUSTERMAP_AA_BOTTOM`,$AL,`pv CLUSTERMAP_AA_RIGHT`"
    if [ "`pv GAL_SECONDARY_INSETS`" = "$WANT" ] && grep -q "^GAL_SECONDARY_INSETS=$WANT\$" $OWN; then res apply.aa_insets PASS "$WANT"
    else res apply.aa_insets FAIL "`pv GAL_SECONDARY_INSETS`, want $WANT"; fi
    NV=/mnt/app/root/mibr-carplay111
    if [ "`pv CLUSTERMAP_CARPLAY`" = 1 ]; then
        aw view_map CLUSTERMAP_CARPLAY_VIEW map
        aw card_left CLUSTERMAP_CARPLAY_CARD_POSITION left
        aw speed_no CLUSTERMAP_CARPLAY_SPEEDLIMIT no
        aw compass_yes CLUSTERMAP_CARPLAY_COMPASS yes
        aw hidenav_1 CLUSTERMAP_CARPLAY_HIDE_NAV 1
        if [ "`cat $NV-nav.surface`/`cat $NV-nav.maneuverLayout`/`cat $NV-nav.showSpeedLimit`/`cat $NV-nav.showCompass`" = map/left/no/yes ] &&
           [ -f $NV-nav-query.enabled ] && [ -f /mnt/app/eso/lib/gal_dualscreen/carplay_hide_nav ]; then res apply.cp_files PASS -
        else res apply.cp_files FAIL "`ls $NV-nav* | $T/tr '\n' ' '`"; fi
        aw cp_top CLUSTERMAP_CARPLAY_TOP 30
        if grep -q '^y=30$' $NV-safearea.conf; then res apply.cp_safearea PASS -; else res apply.cp_safearea FAIL "`cat $NV-safearea.conf | $T/tr '\n' ' '`"; fi
        aw cp_toobig CLUSTERMAP_CARPLAY_LEFT 1900 no
        # through the installer: the choices above must survive it
        aw cp_scale CLUSTERMAP_CARPLAY_SCALE 130
        if grep -q 'ALTSCREEN111_WIDTH_MM=260' $SIJ; then res apply.cp_scale_config PASS -; else res apply.cp_scale_config FAIL "not in the start-up"; fi
        if [ "`pv CLUSTERMAP_CARPLAY_VIEW`/`cat $NV-nav.surface`/`pv CLUSTERMAP_CARPLAY_HIDE_NAV`" = map/map/1 ]; then res apply.kept PASS -
        else res apply.kept FAIL "`pv CLUSTERMAP_CARPLAY_VIEW`/`pv CLUSTERMAP_CARPLAY_HIDE_NAV`"; fi
        aw cp_off CLUSTERMAP_CARPLAY 0
        if grep -q libcarplay_cluster.so $SIJ; then res apply.cp_off_config FAIL "still in the start-up"; else res apply.cp_off_config PASS -; fi
        aw cp_on CLUSTERMAP_CARPLAY 1
        if grep -q libcarplay_cluster.so $SIJ; then res apply.cp_on_config PASS -; else res apply.cp_on_config FAIL "not in the start-up"; fi
    fi
    case " `pv CLUSTERMAP_HAS` " in *" routefix "*)
        aw routefix_1 CLUSTERMAP_ADD_NAVIGNORE 1
        if grep -v '^[ 	]*#' /mnt/app/eso/hmi/lsd/lsd.sh | grep -q NavActiveIgnore || [ -f /mnt/app/eso/hmi/lsd/jars/NavActiveIgnore.jar ]; then res apply.routefix_in PASS -
        else res apply.routefix_in FAIL "not loaded"; fi
        aw routefix_0 CLUSTERMAP_ADD_NAVIGNORE 0
        if [ -f /mnt/app/eso/hmi/lsd/jars/NavActiveIgnore.jar ]; then res apply.routefix_out FAIL "jar left"; else res apply.routefix_out PASS -; fi ;;
    esac
    case " `pv CLUSTERMAP_HAS` " in *" arrows "*)
        aw arrows_1 CLUSTERMAP_KEEP_ARROWS 1
        aw arrows_0 CLUSTERMAP_KEEP_ARROWS 0
        L=/mnt/app/eso/hmi/lsd
        # as before: the same markers and the same jar (the owner's own, where there was one)
        if [ "`grep 'aacluster_tbt\|/VCAndroidAuto.jar$' /tmp/snapw0`" != "`snap /tmp/snapa; grep 'aacluster_tbt\|/VCAndroidAuto.jar$' /tmp/snapa`" ]; then
            res apply.arrows_out FAIL "`grep 'aacluster_tbt\|/VCAndroidAuto.jar$' /tmp/snapa | $T/tr '\n' ' '`"
        else res apply.arrows_out PASS -; fi ;;
    esac
    # the two reset buttons: back to exactly what the install worked out
    sh $MS/mset.sh set mib-cluster-map GAL_SECONDARY_DPI 201 > /tmp/gem_apply_dpi.out 2>&1
    sizes() { grep -E '^(GAL_SECONDARY_DPI|GAL_SECONDARY_INSETS|CLUSTERMAP_AA_[A-Z]*|CLUSTERMAP_CARPLAY_(SCALE|FRAME|FRAME_SCALE|INSETS|INSETS_PX|TOP|BOTTOM|LEFT|RIGHT))=' $1 | $T/sort; }
    if [ "`pv GAL_SECONDARY_DPI`" = 201 ]; then res apply.dpi PASS -; else res apply.dpi FAIL "`tail -1 /tmp/gem_apply_dpi.out`"; fi
    for r in aareset cpreset; do
        sh $MS/mset.sh run mib-cluster-map $r > /tmp/gem_apply_$r.out 2>&1; c=$?
        if [ $c -eq 0 ]; then res apply.$r PASS "`tail -1 /tmp/gem_apply_$r.out`"; else res apply.$r FAIL "rc=$c `tail -1 /tmp/gem_apply_$r.out`"; fi
    done
    sizes /tmp/writer_conf.bak > /tmp/sizes0; sizes $PC > /tmp/sizes1
    if $T/cmp -s /tmp/sizes0 /tmp/sizes1; then res apply.reset PASS -; else res apply.reset FAIL "`$T/diff /tmp/sizes0 /tmp/sizes1 | grep '^[<>]' | $T/tr '\n' ' '`"; fi
    aw aa_top_again CLUSTERMAP_AA_TOP $AN
    # An installer that stops: the setting and the unit go back.
    mv /bin/cp /bin/cp.sim
    { echo '#!/bin/sh'; echo 'for a; do last=$a; done'
      echo 'case "$last" in */gal_dualscreen/profiles.conf) echo "cp: $last: No space left on device" >&2; exit 1 ;; esac'
      echo 'exec /bin/cp.sim "$@"'; } > /bin/cp; chmod 755 /bin/cp
    KA=`pv CLUSTERMAP_KEEP_ARROWS`
    aw stopped CLUSTERMAP_KEEP_ARROWS `expr 1 - $KA` no
    mv -f /bin/cp.sim /bin/cp
    # a card install with the shipped file keeps what the page set
    mv $CARD/ClusterMap.out $PKG
    run_update afterpage; expect afterpage CLUSTERMAP_INSTALL_OK
    if [ "`pv GAL_SECONDARY_INSETS`" = "$WANT" ]; then res apply.survives_install PASS -; else res apply.survives_install FAIL "`pv GAL_SECONDARY_INSETS`, want $WANT"; fi
    # back to the state before, for the menu tests below
    cp /tmp/writer_own.bak $OWN; run_update pageback; expect pageback CLUSTERMAP_INSTALL_OK
    snap /tmp/snapw1
    grep -v 'gal_dualscreen.conf\|owner.conf\|lsd.sh.before_\|before_update' /tmp/snapw0 > /tmp/snapw0.f; grep -v 'gal_dualscreen.conf\|owner.conf\|lsd.sh.before_\|before_update' /tmp/snapw1 > /tmp/snapw1.f
    # the settings themselves: the same active lines, in any order
    grep '^[A-Z]' /tmp/writer_conf.bak | $T/sort > /tmp/wconf0; grep '^[A-Z]' $PC | $T/sort > /tmp/wconf1
    if $T/cmp -s /tmp/wconf0 /tmp/wconf1; then res apply.conf_undone PASS -
    else res apply.conf_undone FAIL "`$T/diff /tmp/wconf0 /tmp/wconf1 | grep '^[<>]' | head -6 | $T/tr '\n' ' '`"; fi
    if $T/cmp -s /tmp/snapw0.f /tmp/snapw1.f; then res apply.undone PASS -
    else res apply.undone FAIL "`$T/diff /tmp/snapw0.f /tmp/snapw1.f | grep '^[<>]' | $T/cut -c37- | $T/sort -u | head -5 | $T/tr '\n' ' '`"; fi
else
    res apply FAIL "apply_setting.sh not on the unit"
fi
# 5. the green menu scripts, as the menu starts them
for s in status opt_hw_on opt_hw_off opt_keepmap_on opt_keepmap_off opt_map_off opt_map_on opt_stats_on opt_stats_off \
         opt_theme_dark opt_theme_light opt_theme_auto full_frame_on full_frame_off full_frame_720p full_frame_1080p \
         switch_to_turn_by_turn savelogs collect_for_porting status; do
    [ -f $PKG/GEM/$s.sh ] || { res gem.$s FAIL missing; continue; }
    sh $PKG/GEM/$s.sh > /tmp/gem_$s.out 2>&1; c=$?
    echo "CODE $s $c"
    if N=`shell_noise /tmp/gem_$s.out`; then res gem.$s.shell FAIL "`echo "$N" | head -2`"; fi
done
sh $PKG/GEM/install.sh > /tmp/gem_install.out 2>&1; echo "CODE install $?"
# 5a. CarPlay's switches: each saves its line and installs again; the last choice holds.
for s in carplay_view_map carplay_card_top carplay_keepmap_on carplay_view_full carplay_card_iphone carplay_keepmap_off \
         carplay_view_card carplay_card_left carplay_card_right; do
    sh $PKG/GEM/$s.sh > /tmp/gem_$s.out 2>&1; echo "CODE $s $?"
    if N=`shell_noise /tmp/gem_$s.out`; then res gem.$s.shell FAIL "`echo "$N" | head -2`"; fi
done
cp_line() {   # $1 key, $2 value: one active line, in the installed file and the saved choices
    for f in $PC /mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.owner.conf; do
        n=`grep -c "^CLUSTERMAP_CARPLAY_$1=" $f`
        if [ "$n" = 1 ] && grep -q "^CLUSTERMAP_CARPLAY_$1=$2\$" $f; then :; else echo "$f: $n lines of $1"; fi
    done
}
N="`cp_line VIEW card; cp_line CARD_POSITION right; cp_line HIDE_NAV 0`"
if [ -z "$N" ]; then res gem.carplay_choices PASS -; else res gem.carplay_choices FAIL "$N"; fi
if N=`shell_noise /tmp/gem_install.out`; then res gem.install.shell FAIL "`echo "$N" | head -2`"; fi

# 5b. the settings page: not there after an install, on and off by its own switch, and the
#     uninstall takes it along. Only on cards that carry it.
L=/mnt/app/eso/hmi/lsd
settings_there() { [ -f $L/jars/MibSettings.jar ] || [ -d $L/mibsettings ] || grep -q 'mib-settings' $L/lsd.sh; }
if [ -d $PKG/settings ]; then
    if settings_there; then res settings.off_by_default FAIL "installed without asking"; else res settings.off_by_default PASS -; fi
    snap /tmp/snaps0
    sh $PKG/GEM/opt_settings_on.sh > /tmp/gem_settings_on.out 2>&1
    if grep -q 'not made for this firmware' /tmp/gem_settings_on.out; then
        snap /tmp/snaps1
        if $T/cmp -s /tmp/snaps0 /tmp/snaps1; then res settings.refused PASS -; else res settings.refused FAIL "unit files changed"; fi
    else
        if grep -q '^MSET_INSTALL_OK' /tmp/gem_settings_on.out && [ -f $L/mibsettings/BY_CLUSTERMAP ]; then res settings.on PASS -
        else res settings.on FAIL "`tail -3 /tmp/gem_settings_on.out`"; fi
        sh $PKG/GEM/opt_settings_off.sh > /tmp/gem_settings_off.out 2>&1
        snap /tmp/snaps1
        if settings_there; then res settings.off FAIL "still there"; else res settings.off PASS -; fi
        $T/diff /tmp/snaps0 /tmp/snaps1 | grep '^[<>]' > /tmp/settings_diff
        if [ -s /tmp/settings_diff ]; then res settings.restores FAIL "`$T/cut -c37- /tmp/settings_diff | $T/tr '\n' ' '`"; else res settings.restores PASS -; fi
        # from its own card: neither the switch nor the uninstall removes it
        mkdir -p $L/mibsettings; sh $PKG/GEM/opt_settings_off.sh > /tmp/gem_settings_own.out 2>&1
        if [ -d $L/mibsettings ]; then res settings.own_card_kept PASS -; else res settings.own_card_kept FAIL removed; fi
        rmdir $L/mibsettings
        sh $PKG/GEM/opt_settings_on.sh >> /tmp/gem_settings_on.out 2>&1
    fi
    if N=`shell_noise /tmp/gem_settings_*.out`; then res settings.shell FAIL "`echo "$N" | head -2`"; fi
fi
sh $PKG/GEM/uninstall.sh > /tmp/gem_uninstall.out 2>&1; echo "CODE uninstall $?"
if [ -d $PKG/settings ]; then
    if settings_there; then res settings.uninstalled FAIL "left behind"; else res settings.uninstalled PASS -; fi
fi
if N=`shell_noise /tmp/gem_uninstall.out`; then res gem.uninstall.shell FAIL "`echo "$N" | head -2`"; fi

# 6-10: every state a unit can be left in (#66). The unit is uninstalled here.
CFG=/mnt/system/etc/eso/production/smartphone_integrator.json
same() {   # $1 name, $2 $3 snapshots; .original backups may differ
    grep -v 'gal-dualscreen\.original' "$2" > /tmp/same.a; grep -v 'gal-dualscreen\.original' "$3" > /tmp/same.b
    if $T/cmp -s /tmp/same.a /tmp/same.b; then res "$1" PASS -
    else res "$1" FAIL "`$T/diff /tmp/same.a /tmp/same.b | grep '^[<>]' | $T/cut -c37- | $T/sort -u | head -5 | $T/tr '\n' ' '`"; fi
}
nohook() { if grep -q libgal_hook.so $CFG; then res "$1" FAIL "config loads the hook"; else res "$1" PASS -; fi; }
rm -f $CFG.gal-dualscreen.original $PKG/backups/*.original
mkdir -p /mnt/app/eso/hmi/engdefs
snap /tmp/snap6a
# 6. v1.2.0 stopped part way: our files and the menu, no backup, config untouched.
mkdir -p /mnt/app/eso/lib/gal_dualscreen
cp $PKG/libgal_hook.so $PKG/lib/libdmdt_flush.so /mnt/app/eso/lib/gal_dualscreen/
cp $PKG/lib/libdmdt_flush.so /mnt/app/eso/lib/
cp $PKG/GEM/cluster-map.esd /mnt/app/eso/hmi/engdefs/cluster-map.esd
: > "$PKG/UNINSTALL.txt"; run_update partial; rm -f "$PKG/UNINSTALL.txt"
expect partial CLUSTERMAP_UNINSTALL_OK
expect partial "never changed by this package"
snap /tmp/snap6b; same partial.clean /tmp/snap6a /tmp/snap6b; nohook partial.config
# 7. a fresh install whose copy fails half way (the #66 step, a full /mnt/app):
#    it removes what it copied; the config is untouched.
mv /bin/cp /bin/cp.sim
{ echo '#!/bin/sh'; echo 'for a; do last=$a; done'
  echo 'case "$last" in */gal_dualscreen/profiles.conf) echo "cp: $last: No space left on device" >&2; exit 1 ;; esac'
  echo 'exec /bin/cp.sim "$@"'; } > /bin/cp; chmod 755 /bin/cp
run_update failcopy
mv -f /bin/cp.sim /bin/cp
expect failcopy CLUSTERMAP_INSTALL_FAILED
expect failcopy "The unit is as it was before the install"
expect failcopy "Saved before any change"
snap /tmp/snap7; same failcopy.undone /tmp/snap6a /tmp/snap7; nohook failcopy.config
if [ -f $CFG.gal-dualscreen.original ]; then res failcopy.backup_first PASS -; else res failcopy.backup_first FAIL "no unit backup"; fi
# 8, 9. no room on /mnt/app or /mnt/system: refused before any write.
rm -f $CFG.gal-dualscreen.original $PKG/backups/*.original
for P in app sys; do
    if [ $P = app ]; then echo 1000 > /tmp/sim_free_app; else echo 20 > /tmp/sim_free_sys; fi
    run_update full_$P; rm -f /tmp/sim_free_app /tmp/sim_free_sys
    expect full_$P "Nothing on the unit was changed"
    expect full_$P CLUSTERMAP_INSTALL_FAILED
    snap /tmp/snap8; same full_$P.untouched /tmp/snap6a /tmp/snap8
    if [ -f $CFG.gal-dualscreen.original ]; then res full_$P.no_write FAIL "backup written"; else res full_$P.no_write PASS -; fi
done
# 10. installed, then both backups lost: the uninstall removes nothing (the
#     config still loads the hook) and says so.
run_update lost; expect lost CLUSTERMAP_INSTALL_OK
rm -f $CFG.gal-dualscreen.original $PKG/backups/*.original
cp $PKG/GEM/cluster-map.esd /mnt/app/eso/hmi/engdefs/cluster-map.esd
: > "$PKG/UNINSTALL.txt"; run_update lostun; rm -f "$PKG/UNINSTALL.txt"
expect lostun CLUSTERMAP_UNINSTALL_FAILED
expect lostun "Nothing was removed"
if [ -f /mnt/app/eso/lib/gal_dualscreen/libgal_hook.so ] && grep -q libgal_hook.so $CFG; then res lostun.kept PASS -
else res lostun.kept FAIL "hook removed while the config still loads it"; fi
if [ -f /mnt/app/eso/hmi/engdefs/cluster-map.esd ]; then res lostun.menu_removed FAIL "menu screen kept"; else res lostun.menu_removed PASS -; fi
# 11. still installed; the unit's backup is empty (a /mnt/system that filled
#     up), the card's is good: the uninstall uses the card's.
: > $CFG.gal-dualscreen.original
cp /out/before/smartphone_integrator.json $PKG/backups/smartphone_integrator.json.original
: > "$PKG/UNINSTALL.txt"; run_update badbak; rm -f "$PKG/UNINSTALL.txt"
expect badbak CLUSTERMAP_UNINSTALL_OK
if [ "`$T/md5sum < $CFG`" = "`$T/md5sum < /out/before/smartphone_integrator.json`" ]; then res badbak.restored PASS -
else res badbak.restored FAIL "config differs from before the install"; fi
# 12. CarPlay cover art (CLUSTERMAP_CARPLAY_COVER), uninstalled before: only
#     beside a track-info jar that has the class, gone when switched off, and
#     gone with an uninstall. The card's jars are stand-ins from here on.
COVER_BIN=/mnt/app/eso/lib/gal_dualscreen/carplay_cover
setconf() { sed "s|^#*$1=.*|$1=$2|" $PKG/gal_dualscreen.conf > /tmp/conf.new && cp /tmp/conf.new $PKG/gal_dualscreen.conf; }
jars() { for j in $PKG/thirdparty/VCAndroidAuto*.jar; do echo "$1" > $j; done; }
gone() { if [ -f $COVER_BIN ]; then res "$1" FAIL "carplay_cover is there"; else res "$1" PASS -; fi; }
setconf CLUSTERMAP_MUSIC_INFO 1; setconf CLUSTERMAP_CARPLAY_COVER 1
jars "a build without it"
run_update cover_oldjar; expect cover_oldjar CLUSTERMAP_INSTALL_OK
expect cover_oldjar "CarPlay cover art: not installed"
gone cover_oldjar.absent
jars "a build with CarPlayCover.class"
run_update cover; expect cover CLUSTERMAP_INSTALL_OK
# Only a jar lsd.sh starts counts: one that is just lying there shows nothing
# (a unit with its owner's own older jar loaded keeps that one).
CVJ=/mnt/app/eso/hmi/lsd; CVLOADED=; CVDISK=
for j in VCAndroidAuto.jar VCAndroidAutoMusic.jar VCAndroidAutoTurns.jar; do
    grep -q CarPlayCover $CVJ/jars/$j 2>/dev/null || continue
    CVDISK="$CVDISK $j"
    if grep -v '^[ 	]*#' $CVJ/lsd.sh | grep -q "lsd/jars/$j"; then CVLOADED="$CVLOADED $j"; fi
done
echo "cover: jars with CarPlayCover on the unit:${CVDISK:- none}; loaded:${CVLOADED:- none}"
if [ -n "$CPWH" ] && [ -n "$CVLOADED" ]; then
    expect cover "CarPlay cover art: on"
    if [ -x $COVER_BIN ] && $T/cmp -s $PKG/carplay/carplay_cover $COVER_BIN; then res cover.installed PASS -
    else res cover.installed FAIL "carplay_cover missing or not the card's"; fi
else
    expect cover "CarPlay cover art: not installed"
    gone cover.absent
fi
setconf CLUSTERMAP_CARPLAY_COVER 0
run_update cover_off; expect cover_off CLUSTERMAP_INSTALL_OK; gone cover_off.removed
setconf CLUSTERMAP_CARPLAY_COVER 1
run_update cover_on; expect cover_on CLUSTERMAP_INSTALL_OK
: > "$PKG/UNINSTALL.txt"; run_update cover_un; rm -f "$PKG/UNINSTALL.txt"
expect cover_un CLUSTERMAP_UNINSTALL_OK; gone cover_un.removed
mkdir -p /out && cp /tmp/*.out /tmp/*.result /tmp/snap* /tmp/stub_calls.txt /out/ 2>/dev/null
echo "SCENARIOS-DONE"
