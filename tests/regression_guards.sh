#!/bin/sh
# Static guards for faults that reached a release once. Each check names the
# report it came from. Run from anywhere: sh tests/regression_guards.sh
# build_local.sh runs it before it packs a card. docs/Development.md,
# "Settled parts", says when a guard may be changed.
ROOT=`dirname "$0"`/..
cd "$ROOT" || exit 2
FAIL=0
bad() { echo "GUARD FAILED: $*"; FAIL=1; }

# 1. #101: the installer wrote GAL_DUALSCREEN_ENABLE=1 into gal's start-up
#    whatever the settings said, and the start-up value beats the settings
#    file, so GAL_DUALSCREEN_ENABLE=0 did nothing up to v1.2.5.
#    The injected value must come from the settings.
grep -n '^INJECTION=' scripts/enable_hook.sh | grep -q 'GAL_DUALSCREEN_ENABLE=\$HOOK_ENABLE' ||
    bad "enable_hook.sh: INJECTION must carry GAL_DUALSCREEN_ENABLE=\$HOOK_ENABLE (#101)"
grep -n 'GAL_DUALSCREEN_ENABLE=1\\"' scripts/enable_hook.sh | grep -v '^[0-9]*:[ 	]*#' | grep -q . &&
    bad "enable_hook.sh: a fixed GAL_DUALSCREEN_ENABLE=1 is written into gal's start-up (#101)"

# 2. #109: paths with /fs/sda0 baked in broke the green menu after an install
#    from USB or the second SD slot. The card is not always /fs/sda0. Every
#    mention is counted in tests/sda0.allow: a new one fails here until it is
#    looked at (a fallback after the real card path is fine; the only path is
#    not) and the count is changed on purpose.
NOW=`grep -rc '/fs/sda0' scripts greenmenu config src player 2>/dev/null |
     grep -v '/thirdparty/' | grep -v ':0$' | sort`
WANT=`grep -v '^#' tests/sda0.allow | grep . | sort`
if [ "$NOW" != "$WANT" ]; then
    bad "/fs/sda0 mentions differ from tests/sda0.allow (#109). Now:"
    echo "$NOW"
fi
# The menu file keeps /fs/sda0 only because a successful install rewrites it
# to the card it ran from (install.sh refresh_menu, since rule 14 common.sh
# no longer does it on load); that call has to stay.
awk '/^refresh_menu\(\)/,/^}/' greenmenu/GEM/install.sh | grep -q '^[ 	]*menu_follow_card$' ||
    bad "install.sh refresh_menu no longer calls menu_follow_card (#109)"

# 3. v1.2.0: the installer runs under set -eu on the unit. A test harness
#    without it let a release through that stopped on an unset variable.
for f in scripts/enable_hook.sh scripts/disable_hook.sh; do
    grep -q '^set -eu' "$f" || bad "$f does not start with set -eu any more"
done

# 4. #85: a change for one car switched the picture crop on for every car.
#    Features ship off: every 0/1 feature switch in the shipped settings that
#    is active must be at its documented default.
[ "`sed -n 's/^CLUSTERMAP_FULL_FRAME=//p' config/gal_dualscreen.conf | tail -1`" = auto ] ||
    bad "config/gal_dualscreen.conf must ship CLUSTERMAP_FULL_FRAME=auto (on only where a make line says fullframe)"
[ "`sed -n 's/^CLUSTERMAP_1080P=//p' config/gal_dualscreen.conf | tail -1`" = auto ] ||
    bad "config/gal_dualscreen.conf must ship CLUSTERMAP_1080P=auto (on only where a train says hd1080)"
# 1080p by default only on a train owners drove with it, and with the decoder.
for t in `grep '^train ' config/profiles.conf | grep ' hd1080' | awk '{print $2}'`; do
    grep -qx "$t" tests/hwdecode.allow || bad "$t has hd1080 without a car-tested hwdecode"
done
[ "`grep '^train ' config/profiles.conf | grep ' hd1080' | awk '{print $2}' | sort | tr '\n' ' '`" = "MHI2_ER_AU37x_P4203 MHI2_ER_AU37x_P5089 MHI2_ER_AU37x_P5153 " ] ||
    bad "a train gained or lost the hd1080 word: it needs car tests (P5089 #125, P5153 #155, P4203 hadar20 by email so far)"
for k in CLUSTERMAP_720P CLUSTERMAP_ADD_NAVIGNORE GAL_FIX_STREAM_TIMING GAL_PLAYER_STATS; do
    v=`sed -n "s/^$k=\(.*\)$/\1/p" config/gal_dualscreen.conf | tail -1`
    [ -z "$v" ] || [ "$v" = 0 ] || bad "config/gal_dualscreen.conf ships $k=$v; it has to ship 0"
done
for k in GAL_PLAYER_REASSERT CLUSTERMAP_CARPLAY_TRIAL GAL_PROFILE_TRIAL CLUSTERMAP_KEEP_SETTINGS; do
    grep -q "^$k=" config/gal_dualscreen.conf && bad "config/gal_dualscreen.conf ships an active $k line"
done
[ "`sed -n 's/^GAL_PLAYER_DECODER=//p' config/gal_dualscreen.conf | tail -1`" = auto ] ||
    bad "config/gal_dualscreen.conf must ship GAL_PLAYER_DECODER=auto (sw unless the train has hwdecode)"
# hw by default only where a car of that train has run it (Development.md).
[ "`grep '^train ' config/profiles.conf | grep -c ' hwdecode'`" = "`grep -c . tests/hwdecode.allow`" ] ||
    bad "a train gained or lost the hwdecode word: it needs a car test, then a line in tests/hwdecode.allow"
for t in `cat tests/hwdecode.allow`; do
    grep "^train $t " config/profiles.conf | grep -q ' hwdecode' || bad "tests/hwdecode.allow lists $t, which has no hwdecode word"
done
grep -q 'strcmp(val, "hw") == 0' player/opengl_gpu.cc || bad "the player must read anything but hw (auto too) as software"
# #195: A3 cover art ships off and only on its tested train. Cover art and
# view sync use separate modules and share one lsd.sh bootstrap replacement.
grep -q '^#CLUSTERMAP_AU37X_COVER=1$' config/gal_dualscreen.conf && ! grep -q '^CLUSTERMAP_AU37X_COVER=' config/gal_dualscreen.conf ||
    bad "config/gal_dualscreen.conf must ship CLUSTERMAP_AU37X_COVER commented out"
grep -q '^#CLUSTERMAP_VC_VIEW_SYNC=1$' config/gal_dualscreen.conf && ! grep -q '^CLUSTERMAP_VC_VIEW_SYNC=' config/gal_dualscreen.conf ||
    bad "config/gal_dualscreen.conf must ship CLUSTERMAP_VC_VIEW_SYNC commented out"
[ "`grep '^train ' config/profiles.conf | grep ' aacover' | awk '{print $2}'`" = MHI2_ER_AU37x_P5089 ] ||
    bad "aacover is only for MHI2_ER_AU37x_P5089 until another car tests it"
# vcviewsync: P5089 (car-tested) and P5098 (#99, owner 2026-12-22: same code
# by fingerprint, opt-in test); any other train needs its own check first.
[ "`grep '^train ' config/profiles.conf | grep ' vcviewsync' | awk '{print $2}' | tr '\n' ' '`" = "MHI2_ER_AU37x_P5089 MHI2_ER_AU43x_P5098 " ] ||
    bad "vcviewsync is only for P5089 and P5098 (#99) until another train is checked"
# viewsync: a train checked offline is named with the exact size of its lsd.jxe.
grep '^viewsync ' config/profiles.conf | grep -vqE '^viewsync MHI2_[A-Z]{2}_[A-Za-z0-9]+_[A-Z][0-9]{4} [0-9]{8}$' &&
    bad "a viewsync line in profiles.conf is not: viewsync TRAIN LSD_JXE_BYTES"
# Fit to dials: opt-in, and every fit line leaves at least 160x100 pixels.
grep -q '^#CLUSTERMAP_FIT_DIALS=1$' config/gal_dualscreen.conf && ! grep -q '^CLUSTERMAP_FIT_DIALS=' config/gal_dualscreen.conf ||
    bad "config/gal_dualscreen.conf must ship CLUSTERMAP_FIT_DIALS commented out"
awk '$1 == "fit" { w = $3; sub(/x.*/, "", w); h = $3; sub(/.*x/, "", h); gsub(/\[[^]]*\]/, "0", h); w += 0; h += 0
        if (NF != 4 && NF != 6) exit 1
        for (i = 4; i <= NF; i++) if (split($i, m, ",") != 4 || m[1] + m[2] + 100 > h || m[3] + m[4] + 160 > w) exit 1 }' config/profiles.conf ||
    bad "a fit line in profiles.conf is malformed or leaves too little of the window"
grep -q '^PREPEND_JARS=${LSD_JAR_TEST_PREPEND:-A3JavaBootstrap.jar}$' scripts/lsd_jar.sh ||
    bad "only the shared A3 bootstrap may edit an AU37x lsd.sh"
grep -q 'AAcoverart_hook.jar' build_local.sh || bad "build_local.sh does not pack AAcoverart_hook.jar"
grep -q 'A3JavaBootstrap.jar' build_local.sh || bad "build_local.sh does not pack A3JavaBootstrap.jar"
# #290: a make line's window beats the display manager only on a train an
# owner drove with that window (K0730 xmjava); everywhere else the display
# manager's window 33 stays first, and an owner's GAL_PLAYER_WINDOW beats both.
[ "`grep '^train ' config/profiles.conf | grep ' makewindow' | awk '{print $2}'`" = MHI2_CN_AUG22_K0730 ] ||
    bad "makewindow is only for MHI2_CN_AUG22_K0730 until another car tests it (#290)"
grep -q 'train_has "$PROFILES" "$TRAIN" makewindow' scripts/enable_hook.sh ||
    bad "enable_hook.sh no longer reads the makewindow word (#290)"
awk '/^MAP_SET=/,/^fi$/' scripts/enable_hook.sh | grep -q '^if \[ -n "\$MAP_SET" \]; then$' ||
    bad "an owner's GAL_PLAYER_WINDOW no longer wins over the display manager (#290)"
# The CarPlay frame is offered at even sizes: an odd one (1440x455) made the
# iPhone end every session at once (#157, #277, #301).
grep -q '^CP_H=`expr \$CP_H / 2 \\\* 2`$' scripts/enable_hook.sh &&
grep -q '^CP_W=`expr \$CP_W / 2 \\\* 2`$' scripts/enable_hook.sh ||
    bad "enable_hook.sh no longer rounds the CarPlay frame to even sizes (#301)"

# 5. Every script the menu names has to exist, and so does whatever those
#    scripts call from the package's scripts folder (a menu entry whose
#    script was never packed says "script not found" in the car).
for f in `sed -n 's|.*"/fs/sda0/ClusterMap/GEM/\([^"]*\)".*|\1|p' greenmenu/cluster-map.esd`; do
    [ -f "greenmenu/GEM/$f" ] || bad "cluster-map.esd names GEM/$f, which does not exist"
done
for f in `sed -n 's|.*"\$PKG/scripts/\([a-z_]*\.sh\)".*|\1|p' greenmenu/GEM/*.sh | sort -u`; do
    grep -q "scripts/$f" build_local.sh || bad "a menu script calls scripts/$f, which build_local.sh does not pack"
done

# 6. Under set -e, a block may not end in "[ test ] && command": when the test
#    is false the block's status is 1, and the unit's ksh (ksh88 behaviour)
#    then stops the script. v1.2.7-golf5/golf6 stopped the install after the
#    window message this way (FULL_FRAME=auto resolving to 0). Write an if.
for f in scripts/*.sh greenmenu/GEM/*.sh lsd_jar.sh; do
    [ -f "$f" ] || continue
    grep -q '^[ 	]*set -e' "$f" || continue
    awk -v f="$f" '
        function blank(s) { return s ~ /^[ \t]*$/ || s ~ /^[ \t]*#/ }
        { line[NR] = $0 }
        END {
            for (i = 1; i <= NR; i++) {
                s = line[i]
                if (s !~ /^[ \t]*\[ .*\] && / || s ~ /\|\|/ || s ~ /\\$/) continue
                for (j = i + 1; j <= NR && blank(line[j]); j++) ;
                if (line[j] ~ /^[ \t]*(fi|else|elif|done|;;|esac|\})/)
                    print f ":" i ": a block ends in \"[ test ] && ...\" (the unit stops under set -e): use if"
            }
        }' "$f"
done > /tmp/.guard6.$$
if [ -s /tmp/.guard6.$$ ]; then cat /tmp/.guard6.$$ >&2; bad "block ending in [ test ] && ... under set -e"; fi
rm -f /tmp/.guard6.$$

# 7. #62 (v1.2.10): Save logs stopped inside the tool probe on a K3342 and a
#    P3236 (the here-string test hung), so the CarPlay files were never
#    copied. The probes run last and only under the time limit, and the
#    here-string test stays out.
grep -q '^x s_herestring' scripts/unit_probe.sh &&
    bad "unit_probe.sh runs the here-string test again (it hung Save logs, #62)"
for p in unit_probe.sh; do
    grep -n "scripts/$p" scripts/collect_logs.sh | grep -v '^[0-9]*:[ 	]*#' | grep -v -e '-r "' |
        grep -v 'limited ' | grep -q . &&
        bad "collect_logs.sh runs $p without the time limit (#62)"
done
LAST_PROBE=`grep -n 'limited [a-z_]* [0-9]* sh' scripts/collect_logs.sh | tail -1 | cut -d: -f1`
LAST_CP=`grep -n '^[ 	]*cp ' scripts/collect_logs.sh | tail -1 | cut -d: -f1`
if [ -z "$LAST_PROBE" ] || [ -z "$LAST_CP" ] || [ "$LAST_PROBE" -lt "$LAST_CP" ]; then
    bad "collect_logs.sh: the probes must run after the last copy (#62)"
fi

# 8. 2026-11-24: "dmdt gc" waited on the display manager for good on a Golf
#    P4521 and Save logs stopped there. dmdt runs only through dmdt_q, under
#    the time limit when sleep is there.
grep -n 'bin/apps/dmdt' scripts/collect_logs.sh | grep -v '^[0-9]*:[ \t]*#' | grep -v 'exec \./bin/apps/dmdt' | grep -q . &&
    bad "collect_logs.sh runs dmdt outside dmdt_q (no time limit)"
grep -q 'limited dmdt_\$c [0-9]* dmdt_q' scripts/collect_logs.sh ||
    bad "collect_logs.sh: dmdt queries are not under the time limit"

# 9. 2026-11-26: the splash put GL_UNPACK_ALIGNMENT back to 4, and CarPlay
#    pictures whose rows are not a multiple of 4 bytes (1212 or 1010 wide)
#    were read sheared, their colour off the map (#201). The player's planes
#    are tightly packed: the alignment must only ever be 1.
grep -n 'GL_UNPACK_ALIGNMENT' player/*.cc player/*.h | grep -v 'GL_UNPACK_ALIGNMENT, 1)' | grep -q . &&
    bad "player sets GL_UNPACK_ALIGNMENT to something other than 1 (#201)"

# 10. 2026-11-26: insets per cockpit view (#183) are opt-in. Shipped active,
#     the A3's view insets would replace every car's.
grep -q '^GAL_SECONDARY_\(LARGE_INSETS\|SPORT_INSETS\|DEFAULT_VIEW\)=' config/gal_dualscreen.conf &&
    bad "config/gal_dualscreen.conf ships an active per-view insets line (opt-in, #183)"

# 11. 2026-11-29: the HD recovery's smaller frame lasted until the next
#     install, and the green menu's 1080p said "already on" (#169, #94). The
#     player removes it once used, never on a boot that failed (the step is
#     for the next one), and the green menu's frame entries clear it.
#     From beta.2: kept only while the player still runs the frame that
#     failed (the session started before the step was saved); a smaller
#     frame is the step in use, so it goes (wiskiw, #169).
grep -q '^    hd_step_consume(g_streamFrameWidth, g_streamFrameHeight);' player/opengl_gpu.cc ||
    bad "the player no longer removes hd_step once used (#169)"
awk '/^static void hd_step_consume/,/^}/' player/opengl_gpu.cc | grep -q 'if (hd_failed_this_boot(w, h)) return;' ||
    bad "hd_step_consume would remove a step the failed session hasn't used yet (#169)"
grep -q 'rm -f "$PRELOAD_WRITE_DIR/hd_step"' scripts/full_frame.sh ||
    bad "full_frame.sh no longer clears hd_step (#169)"
grep -q '^region[0-9]* = "Korea"' tools/make_metainfo.py ||
    bad "metainfo2.txt lost the Korea region (#164)"

# 12. 2026-12-01: /tmp is the unit's RAM. Every log the package writes there
#     must start over past a cap; a new one is listed here with how it is
#     capped, or this fails. (clustermap_apply.log: one installer run, written
#     anew by each change from the settings page.)
LOGS_CAPPED="clustermap-carkey.log clustermap-calllog.log clustermap-heater.log clustermap-telkey.log clustermap-mediatext.log clustermap-wheelkeys.log gal_dualscreen.log stream-player.log clustermap-gfxstate.log clustermap-wheelzoom.log clustermap-cover.log aacoverart.log vcviewswitch.log carplay_cluster.log stream-player-carplay.log mib-settings-ui.log mib-settings.log clustermap_apply.log"
for L in `grep -rhoE '/tmp/[A-Za-z0-9_.-]+\.log' src carplay java player scripts greenmenu 2>/dev/null | sed 's|.*/||' | sort -u`; do
    case " $LOGS_CAPPED altscreen111.log VCAndroidAuto.log " in
        *" $L "*) ;;
        *) bad "/tmp/$L has no size cap listed in regression_guards.sh (#66 review)" ;;
    esac
done
grep -q 'GAL_HOOK_LOG_MAX_MB_DEFAULT' src/gal_hook.c || bad "the hook log lost its cap"
grep -q 'PLAYER_LOG_MAX_BYTES' src/vc_player_mgr.c || bad "the player log lost its cap"
grep -q 'O_TRUNC : O_APPEND' carplay/carplay_launcher.c || bad "carplay_cluster.log lost its cap"
grep -q 'st_size > LOG_MAX' carplay/cover/carplay_cover.c || bad "clustermap-cover.log lost its cap"
grep -q -- '-gt 1048576' carplay/carplay_cluster.sh || bad "stream-player-carplay.log lost its cap"
[ `grep -rl 'capped.length() > 65536L' java/androidadio/src java/a3bootstrap/src | wc -l` -ge 4 ] || bad "aacoverart.log lost its cap in a writer"
grep -q 'LOG_MAX = ' java/gfxkeep/src/local/clustermap/GfxKeep.java || bad "clustermap-gfxstate.log lost its cap"
for J in WheelZoom CarKey TelKey MediaText WheelKeys CallLog HeaterKey; do grep -q "LOG_MAX = " java/wheelzoom/src/local/clustermap/$J.java || bad "$J log lost its cap"; done
# mib-settings' own logs: capped at 64 KB in its UiLog.java and mset.sh; the setter is checked when a card carries it.
if [ -d dist/sdcard/ClusterMap/settings ]; then for f in dist/sdcard/ClusterMap/settings/*/mset.sh; do grep -q '^LOG_MAX=65536$' "$f" || bad "$f lost its log cap"; done; fi
#grep -q 'LOG_MAX = ' java/wheelzoom/src/local/clustermap/WheelZoom.java || bad "clustermap-wheelzoom.log lost its cap"

# 13. 2026-12-01: the untouched config is saved before the first write to the
#     unit, and the install checks writes and room first (#66).
awk '/Saved before any change/ { s = NR } /^mount -uw "\$APP_MOUNT" 2>\/dev\/null \|\| \{/ { if (!a) a = NR } END { exit (s && a && s < a) ? 0 : 1 }' scripts/enable_hook.sh ||
    bad "enable_hook.sh writes to /mnt/app before saving the untouched config (#66)"
grep -q 'CONFIG_HOOKED' scripts/disable_hook.sh || bad "disable_hook.sh needs a backup even when the config was never changed (#66)"

# 14. 2026-12-01, a rule (owner, after #66 and five merged pull requests):
#     nothing is written to the unit before the file-system checks and the
#     backup. Before "Saved before any change", enable_hook.sh may only write
#     the card's logs/backups, test writes, remount, and save the backups.
#     common.sh writes nothing when it is loaded; install.sh writes nothing
#     before it starts enable_hook.sh (its writes are in functions run after).
#     The ONLY exception: the menu screen cluster-map.esd, which the SD
#     update itself copies into /mnt/app/eso/hmi/engdefs/ before our scripts
#     run (owner: otherwise a catch-22 that could leave a unit with no menu
#     to uninstall from). The update may copy nothing else to the unit.
WRITE_RE='(^|[;&|({ ]|then |do |else |! )(cp|mv|rm|mkdir|chmod|ln|touch|tee|dd)[ ]|mount -uw|[^0-9&]>>? *"?[$/]'
awk '/Saved before any change/ { exit } !/^[ \t]*#/' scripts/enable_hook.sh | grep -E "$WRITE_RE" |
    grep -vE 'ORIGINAL|PERSISTENT_BACKUP|BACKUP_DIR|LOG_DIR|WRITE_PROBE|CW_PROBE|SYSTEM_TEMP|mount -u[rw] "\$(APP|SYSTEM)_MOUNT"|>&2|/dev/null *(\|\||$)' |
    sed 's/^/    /' > /tmp/guard14.txt
[ -s /tmp/guard14.txt ] && { cat /tmp/guard14.txt; bad "enable_hook.sh writes before the checks and the backup (rule 14)"; }
awk '/^[A-Za-z_]+\(\)/ { f = 1 } f && /^}/ { f = 0; next } !f && !/^[ \t]*#/' greenmenu/GEM/common.sh | grep -E "$WRITE_RE|^[ \t]*menu_follow_card[ \t]*$" | grep -vE '/dev/null *$|>&2' | grep -q . &&
    bad "greenmenu/GEM/common.sh writes when it is loaded (rule 14)"
awk '/^[A-Za-z_]+\(\)/ { f = 1 } f && /^}/ { f = 0; next } /enable_hook\.sh"/ { exit } !f && !/^[ \t]*#/' greenmenu/GEM/install.sh | grep -E "$WRITE_RE" | grep -vE '/dev/null *$|>&2' | grep -q . &&
    bad "greenmenu/GEM/install.sh writes before enable_hook.sh (rule 14)"
rm -f /tmp/guard14.txt
grep '^Destination = ' tools/make_metainfo.py | grep -v '^Destination = "/net/mmx/mnt/app/eso/hmi/engdefs/cluster-map.esd"$' | grep -q . &&
    bad "the SD update copies something other than the menu screen to the unit (rule 14 allows only cluster-map.esd)"
[ `grep -c '^Destination = ' tools/make_metainfo.py` -eq 1 ] ||
    bad "the SD update must copy exactly one file, the menu screen (rule 14)"

# 15. 2026-12-01: replies link to docs anchors (FAQ, Features). An anchor that
#     is renamed or removed breaks every link already posted: keep the old id
#     beside the new one. docs/anchors.txt lists every anchor ever published.
for A in `cat docs/anchors.txt`; do
    grep -q "id=\"$A\"" docs/*.md || bad "docs anchor $A is gone; posted links break (keep it as an alias)"
done

# 16. #279: the K1006 wheel zoom was written for "MHI2_CN_AU57x_K1006_2", so a
#     unit reporting the same firmware as plain "K1006" never got it. Train
#     lines match as a substring: leave the re-release suffix (_1, _2) off, and
#     the line covers both names.
awk '$1=="train" && $2 ~ /_[0-9]$/ { print "    " $0 }' config/profiles.conf > /tmp/guard16.txt
[ -s /tmp/guard16.txt ] && { cat /tmp/guard16.txt; bad "profiles.conf: a train line ends in a re-release suffix; drop it (#279)"; }
rm -f /tmp/guard16.txt

# 17. v1.2.21: the view poll (/tmp/gal_view: view button, green menu) was
#     left only on the ACK thread, which is not started with focus control on
#     (the default), so views stopped switching (Kash, #253). Something that
#     must run in every mode goes where every mode passes: routeMessage.
awk '/^void _ZN13MessageRouter12routeMessageEhRK10shared_ptrI8IoBufferE\(/ { f = 1 } f { print } f && /^}/ { exit }' src/video_sink_hook.c |
    grep -q 'view_switch_poll()' ||
    bad "video_sink_hook.c: routeMessage no longer polls the views; with focus control the ACK thread doesn't run (guard 17, #253)"

# 18. Save logs' pidin_ar.txt held the VIN and SIM IMSI from the Java start-up
#     line (-DmyAudi.VIN=, -DmyAudi.IMSI=), and owners attach it publicly
#     (#277, #322). It is collected only through the redacting sed.
awk '/^pidin ar/ { print; getline; print }' scripts/collect_logs.sh > /tmp/guard18.txt
grep -q 'pidin ar 2>&1 | sed' /tmp/guard18.txt && grep -qF '[Vv][Ii][Nn]' /tmp/guard18.txt && grep -qF '[Ii][Mm][Ss][Ii]' /tmp/guard18.txt ||
    bad "collect_logs.sh: pidin ar must go through the VIN/IMSI redaction (guard 18, #322)"
rm -f /tmp/guard18.txt

# 19. The settings page (mib-settings) replaces a class of the unit's own menu, so
#     it goes on only when the owner picks it in the green menu: never from an
#     install or update. Uninstall takes it off only where this menu put it on.
grep -lE 'settings_app_on|opt_settings_on|settings/(vw|audi)' scripts/*.sh swdl/*.sh greenmenu/GEM/*.sh 2>/dev/null |
    grep -v -e '^scripts/lib_settings_app\.sh$' -e '^greenmenu/GEM/opt_settings_on\.sh$' > /tmp/guard19.txt
[ -s /tmp/guard19.txt ] && { cat /tmp/guard19.txt; bad "the settings page is installed by its green menu switch only (guard 19)"; }
rm -f /tmp/guard19.txt
grep -q 'mibsettings/BY_CLUSTERMAP' greenmenu/GEM/uninstall.sh || bad "uninstall.sh must check who installed the settings page (guard 19)"

# 20. GAL_PLAYER_NVSS_SURVIVE (#169): off by default until car-tested (rule
#     17), and its simulation keeps passing: never the stock map and back,
#     no hold past the limit, every picture acknowledged.
grep -q 'nr->on = 0;' player/nvss_refused.h ||
    bad "nvss_refused.h: GAL_PLAYER_NVSS_SURVIVE must default off (guard 20, rule 17)"
# SPLIT was car-tested (wiskiw, #169) and is on by default from v1.2.23; the
# owner chose every car (2026-12-22): without it the picture is refused anyway.
grep -q 'static bool g_nvssSplit = true;' player/opengl_gpu.cc ||
    bad "opengl_gpu.cc: GAL_PLAYER_NVSS_SPLIT is on by default from v1.2.23 (guard 20, #169)"
if command -v cc >/dev/null 2>&1; then
    cc -std=c99 -Wall -Wextra -Werror -Iplayer tests/nvss_refused_test.c -o /tmp/guard20_nr 2>/dev/null &&
        /tmp/guard20_nr >/dev/null ||
        bad "tests/nvss_refused_test.c fails: a refused picture must keep the map or give up once (guard 20, #169)"
    cc -std=c99 -Wall -Wextra -Werror -Iplayer tests/nvss_split_test.c -o /tmp/guard20_ns 2>/dev/null &&
        /tmp/guard20_ns >/dev/null ||
        bad "tests/nvss_split_test.c fails: every piece must fit the decoder's 512,000-byte buffer (guard 20, #169)"
    rm -f /tmp/guard20_nr /tmp/guard20_ns
fi

# 21. /tmp on the units is /dev/shmem: no rename() (rule 3). The player's
#     keyframe request (GAL_PLAYER_NVSS_SURVIVE) was written to a temporary
#     file and renamed; the rename failed on the car and the hook never saw
#     a request (wiskiw, #169). No rename() in the hook or the player.
if grep -n 'rename *(' player/*.cc player/*.h src/*.c src/*.h 2>/dev/null |
        grep -v -e ':[0-9]*: *\*' -e ':[0-9]*: */[*/]' -e 'has no rename()' >/tmp/guard21.txt; then
    bad "rename() in the hook or player; /tmp has no rename on the unit, write the file in place (guard 21, rule 3): `head -1 /tmp/guard21.txt`"
fi
rm -f /tmp/guard21.txt

# 22. 2026-12-24: docs/Settings.md listed 3 of the green menu's 10 screens and
#     lacked about 30 settings. Every menu switch and screen is on it (rule 20).
#     The settings page is checked when a card is built with it
#     (tools/add_settings_app.sh).
python3 -I tools/menu_docs_check.py > /tmp/guard22.txt 2>&1 ||
    { cat /tmp/guard22.txt; bad "the green menu and docs/Settings.md differ (guard 22, rule 20)"; }
rm -f /tmp/guard22.txt

[ $FAIL = 0 ] && echo "regression guards ok"
exit $FAIL
