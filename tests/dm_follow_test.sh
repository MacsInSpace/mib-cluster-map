#!/bin/sh
# The CLUSTERMAP_DM_FOLLOW boot-line edit (scripts/lib_dm_follow.sh) under the
# unit's shell: install, install again, uninstall, refusals, and what the
# block does at boot. Runs in the unit simulator's image (pdksh 5.2.14):
#   tests/dm_follow_test.sh            (from the repo root, needs docker)
# The start-up script here is made up around the one real line; no firmware
# file is used.
set -eu
ROOT=$(cd "$(dirname "$0")/.." && pwd)
if [ "${DMF_IN_SIM:-}" != 1 ]; then
    command -v docker >/dev/null || { echo "dm_follow_test: docker not found; skipped"; exit 77; }
    sh "$ROOT/tools/docker_image.sh" mib-unit-sim:3 "$ROOT/tests/unit_sim"
    exec docker run --rm --platform linux/amd64 -v "$ROOT":/work:ro -e DMF_IN_SIM=1 mib-unit-sim:3 \
        sh /work/tests/dm_follow_test.sh
fi

T=/tmp/dmf; rm -rf $T; mkdir -p $T/system/etc/boot $T/persist $T/card $T/backups $T/tmp $T/eso
export DMF_DIR=$T/system/clustermap DMF_STARTUP=$T/system/etc/boot/startup.sh \
       DMF_BOOTS=$T/persist/clustermap_dm.boots DMF_DM=$T/eso/displaymanager
. /work/scripts/lib_dm_follow.sh
FAILS=0
# In a subshell: pdksh 5.2.14 ends the whole script on a failing command
# inside eval under set -e, even in an if.
check() { if ( eval "$2" ); then echo "PASS $1"; else echo "FAIL $1"; FAILS=$((FAILS + 1)); fi; }

fixture() {
    cat > $DMF_STARTUP <<'EOF'
#!/bin/sh
start_early_framework()
{
    /eso/bin/broker &
    cd /eso
    LVDS2=
    DM_EXTRA_OPTS=


    MALLOC_ARENA_CACHE_MAXSZ=400000 on -p 15 /eso/bin/apps/displaymanager ${DM_EXTRA_OPTS} ${LVDS2} &
}
normal_startup()
{
    start_early_framework &
}
EOF
}
fixture
cp $DMF_STARTUP $T/stock.sh
dd if=/dev/zero of=$DMF_DM bs=1 count=$DMF_DM_SIZE 2>/dev/null
echo lib > $T/card/libclustermap_dm.so

dmf_install $T/card/libclustermap_dm.so $T/tmp $T/backups "ours 3;map 19" || echo "install failed"
check install.ok 'dmf_installed && [ -f $DMF_LIB ] && [ -f $DMF_ORIG ] && dmf_same $DMF_ORIG $T/stock.sh'
check install.conf '[ "`sed -n 2p $DMF_CONF`" = "map 19" ]'
check install.backup '[ -f $T/backups/startup.sh.original ] && dmf_same $T/backups/startup.sh.original $T/stock.sh'
check install.syntax 'sh -n $DMF_STARTUP'
check install.lines '[ `dmf_lines $DMF_STARTUP` -eq `expr \`dmf_lines $T/stock.sh\` + 9` ]'
check install.indent 'grep -q "^        LD_PRELOAD=$DMF_LIB MALLOC_ARENA" $DMF_STARTUP'
cp $DMF_STARTUP $T/once.sh
dmf_install $T/card/libclustermap_dm.so $T/tmp $T/backups "ours 3" >/dev/null 2>&1 || :
check reinstall.same 'dmf_same $DMF_STARTUP $T/once.sh'
check reinstall.tmp '[ -z "`ls $T/tmp`" ] && ! ls $DMF_DIR/*.new >/dev/null 2>&1'

# What the block does at boot: the line it runs, and the crash guard.
boot() { # RUN_MODE -> prints PRELOAD or STOCK
    sed -e 's|^\( *\)LD_PRELOAD=[^ ]* MALLOC.*|\1echo PRELOAD|' -e 's|^\( *\)MALLOC_ARENA.*|\1echo STOCK|' \
        -e '/broker/d' -e '/cd \/eso/d' $DMF_STARTUP > $T/boot.sh
    # startup.sh runs without set -e
    ( set +e; RUN_MODE=$1; . $T/boot.sh; start_early_framework ) 2>/dev/null
}
rm -f $DMF_BOOTS
check boot.normal '[ "`boot normal`" = PRELOAD ] && [ "`cat $DMF_BOOTS`" = x ]'
check boot.swdl '[ "`boot swdl`" = STOCK ] && [ "`cat $DMF_BOOTS`" = x ]'
boot normal >/dev/null; boot normal >/dev/null
check boot.guard '[ "`cat $DMF_BOOTS`" = xxx ] && [ "`boot normal`" = STOCK ]'
rm -f $DMF_BOOTS
check boot.confirmed '[ "`boot normal`" = PRELOAD ]'
: > $DMF_DIR/off
check boot.off '[ "`boot normal`" = STOCK ]'
rm -f $DMF_DIR/off
mv $DMF_LIB $DMF_LIB.away
check boot.nolib '[ "`boot normal`" = STOCK ]'
mv $DMF_LIB.away $DMF_LIB
chmod 555 $T/persist
if [ "`id -u`" != 0 ]; then
    rm -f $DMF_BOOTS
    check boot.persist_ro '[ "`boot normal`" = STOCK ]'
fi
chmod 755 $T/persist

dmf_uninstall $T/tmp >/dev/null 2>&1 || :
check uninstall.exact 'dmf_same $DMF_STARTUP $T/stock.sh && [ ! -d $DMF_DIR ] && [ ! -f $DMF_BOOTS ]'
dmf_uninstall $T/tmp >/dev/null 2>&1 || :
check uninstall.again 'dmf_same $DMF_STARTUP $T/stock.sh'

# Refusals leave the unit as it was.
sed 's|MALLOC_ARENA_CACHE_MAXSZ=400000|MALLOC_ARENA_CACHE_MAXSZ=500000|' $T/stock.sh > $DMF_STARTUP
cp $DMF_STARTUP $T/other.sh
check refuse.otherline '! dmf_install $T/card/libclustermap_dm.so $T/tmp $T/backups "" 2>/dev/null && dmf_same $DMF_STARTUP $T/other.sh && [ ! -d $DMF_DIR ]'
{ cat $T/stock.sh; echo "    MALLOC_ARENA_CACHE_MAXSZ=400000 on -p 15 /eso/bin/apps/displaymanager \${DM_EXTRA_OPTS} \${LVDS2} &"; } > $DMF_STARTUP
cp $DMF_STARTUP $T/twice.sh
check refuse.twice '! dmf_install $T/card/libclustermap_dm.so $T/tmp $T/backups "" 2>/dev/null && dmf_same $DMF_STARTUP $T/twice.sh'
fixture
dd if=/dev/zero of=$DMF_DM bs=1 count=100 2>/dev/null
check refuse.dmsize '! dmf_install $T/card/libclustermap_dm.so $T/tmp $T/backups "" 2>/dev/null && dmf_same $DMF_STARTUP $T/stock.sh && [ ! -d $DMF_DIR ]'

echo "dm_follow_test: $FAILS failed"
[ "$FAILS" = 0 ]
