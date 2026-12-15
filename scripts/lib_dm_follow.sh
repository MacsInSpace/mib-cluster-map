# CLUSTERMAP_DM_FOLLOW (Audi TT 8S P5098, R8 P5099; off by default, not
# car-tested): the display-manager library (dmfollow/dm_follow.c) and the one
# boot line that loads it. Sourced by enable_hook.sh, disable_hook.sh and the
# green menu's uninstall; runs under the unit's pdksh 5.2.14.
#
# The display manager starts from one line of /etc/boot/startup.sh (on
# /mnt/system):
#     MALLOC_ARENA_CACHE_MAXSZ=400000 on -p 15 /eso/bin/apps/displaymanager ${DM_EXTRA_OPTS} ${LVDS2} &
# The install puts a block in its place that runs the same line, with
# LD_PRELOAD only when all of these hold:
#   - RUN_MODE is normal (a software update and every test mode start stock);
#   - the library is there and $DMF_DIR/off is not;
#   - fewer than three boots in a row have not been confirmed: the block adds
#     one mark to $DMF_BOOTS, the library clears it after the display
#     manager has run with it for 45 seconds. A display manager that dies
#     with the library makes the fourth boot stock.
# The block keeps the original line verbatim after "# clustermap dm-follow
# stock"; the uninstall puts back exactly that line, and the install checks
# that it would before it writes anything (rule 14). No cmp or diff: units
# lack them (tools/check_scripts.py).
DMF_DIR=${DMF_DIR:-/mnt/system/clustermap}
DMF_LIB=$DMF_DIR/libclustermap_dm.so
DMF_CONF=$DMF_DIR/dm_follow.conf
DMF_ORIG=$DMF_DIR/startup.sh.orig
DMF_STARTUP=${DMF_STARTUP:-/mnt/system/etc/boot/startup.sh}
DMF_BOOTS=${DMF_BOOTS:-/mnt/persist/clustermap_dm.boots}
DMF_DM=${DMF_DM:-/eso/bin/apps/displaymanager}
DMF_DM_SIZE=589341
DMF_STOCK='MALLOC_ARENA_CACHE_MAXSZ=400000 on -p 15 /eso/bin/apps/displaymanager ${DM_EXTRA_OPTS} ${LVDS2} &'
DMF_BLOCK_LINES=10

dmf_size()
{
    if [ -r "$1" ]; then wc -c < "$1" | sed 's/ //g'; fi
    return 0
}

dmf_lines()
{
    if [ -r "$1" ]; then wc -l < "$1" | sed 's/ //g'; else echo 0; fi
    return 0
}

# Two files the same, line for line and in size (units have no cmp or diff).
dmf_same()
{
    [ -r "$1" ] && [ -r "$2" ] && [ "`dmf_size "$1"`" = "`dmf_size "$2"`" ] &&
        awk 'NR == FNR { a[FNR] = $0; n = FNR; next } { if (a[FNR] != $0) bad = 1; m = FNR }
             END { exit (bad || n != m) ? 1 : 0 }' "$1" "$2"
}

# Lines that are exactly the stock line (leading blanks aside).
dmf_count_stock()
{
    awk -v stock="$DMF_STOCK" '{ s = $0; sub(/^[ \t]+/, "", s); if (s == stock) n++ } END { print n + 0 }' "$1"
}

dmf_count_marker()
{
    awk -v m="# clustermap dm-follow $2" 'index($0, m) { n++ } END { print n + 0 }' "$1"
}

# IN with the stock line replaced by the block, to OUT.
dmf_make_block()
{
    awk -v stock="$DMF_STOCK" -v lib="$DMF_LIB" -v off="$DMF_DIR/off" -v boots="$DMF_BOOTS" '
    { s = $0; sub(/^[ \t]+/, "", s) }
    s == stock && !done {
        ind = substr($0, 1, length($0) - length(s))
        print ind "# clustermap dm-follow begin: the cockpit map follows the car map (CLUSTERMAP_DM_FOLLOW); the uninstall puts back the line after \"stock\""
        print ind "CM_B="
        print ind "[ -f " boots " ] && read CM_B < " boots
        print ind "if [ \"$RUN_MODE\" = normal ] && [ -f " lib " ] && [ ! -f " off " ] && [ ${#CM_B} -lt 3 ] && echo \"x$CM_B\" > " boots " 2>/dev/null; then"
        print ind "    LD_PRELOAD=" lib " " s
        print ind "else"
        print ind "# clustermap dm-follow stock"
        print $0
        print ind "fi"
        print ind "# clustermap dm-follow end"
        done = 1
        next
    }
    { print }' "$1" > "$2"
}

# IN with the block replaced by the line it kept, to OUT.
dmf_drop_block()
{
    awk '
    index($0, "# clustermap dm-follow begin") { inb = 1; next }
    inb && index($0, "# clustermap dm-follow stock") { if ((getline line) > 0) print line; next }
    inb && index($0, "# clustermap dm-follow end") { inb = 0; next }
    inb { next }
    { print }' "$1" > "$2"
}

# A start-up script without the block: exactly one stock line, no marker.
# (No "sh -n" here: the units' sh does not list it. tests/dm_follow_test.sh
# checks the block's syntax under the same pdksh.)
dmf_check_plain()
{
    [ "`dmf_count_stock "$1"`" = 1 ] && [ "`dmf_count_marker "$1" begin`" = 0 ] &&
        [ "`dmf_count_marker "$1" end`" = 0 ]
}

# A start-up script with the block: one of each marker, the stock line once
# (kept under "stock"), DMF_BLOCK_LINES - 1 more lines than PLAIN, and taking
# the block out gives PLAIN back byte for byte.
dmf_check_block()
{
    dmf_rc=1
    if [ "`dmf_count_stock "$1"`" = 1 ] && [ "`dmf_count_marker "$1" begin`" = 1 ] &&
       [ "`dmf_count_marker "$1" stock`" = 1 ] && [ "`dmf_count_marker "$1" end`" = 1 ] &&
       [ "`dmf_lines "$1"`" -eq "`expr \`dmf_lines "$2"\` + $DMF_BLOCK_LINES - 1`" ] &&
       dmf_drop_block "$1" "$1.check" && dmf_same "$1.check" "$2"; then
        dmf_rc=0
    fi
    rm -f "$1.check"
    return $dmf_rc
}

# Puts NEW in place of the start-up script: staged beside it, same size
# checked, then renamed.
dmf_replace_startup()
{
    cp "$1" "$DMF_STARTUP.clustermap-new" 2>/dev/null &&
        [ "`dmf_size "$DMF_STARTUP.clustermap-new"`" = "`dmf_size "$1"`" ] &&
        chmod 755 "$DMF_STARTUP.clustermap-new" 2>/dev/null &&
        mv "$DMF_STARTUP.clustermap-new" "$DMF_STARTUP" && return 0
    rm -f "$DMF_STARTUP.clustermap-new" 2>/dev/null
    return 1
}

# Whether the unit has the block now.
dmf_installed()
{
    [ -r "$DMF_STARTUP" ] && [ "`dmf_count_marker "$DMF_STARTUP" begin`" != 0 ]
}

# dmf_install CARD_LIB TMPDIR BACKUP_DIR CONF_LINES
# The caller has /mnt/system mounted read-write and checked the train. Every
# check runs before the first write; returns 1 with the reason on stderr and
# the unit as it was.
dmf_install()
{
    dmf_src=$1; dmf_tmp=$2; dmf_bak=$3; dmf_conf=$4
    dmf_plain=$dmf_tmp/startup.plain.$$; dmf_new=$dmf_tmp/startup.new.$$
    rm -f "$dmf_plain" "$dmf_new"
    [ -r "$DMF_STARTUP" ] || { echo "DM follow: $DMF_STARTUP not found" >&2; return 1; }
    [ -r "$dmf_src" ] || { echo "DM follow: $dmf_src not on the card" >&2; return 1; }
    [ "`dmf_size "$DMF_DM"`" = "$DMF_DM_SIZE" ] ||
        { echo "DM follow: the display manager is not the TT/R8 one it was made for (`dmf_size "$DMF_DM"` bytes)" >&2; return 1; }
    if dmf_installed; then
        dmf_drop_block "$DMF_STARTUP" "$dmf_plain" || return 1
    else
        cp "$DMF_STARTUP" "$dmf_plain" || return 1
    fi
    dmf_check_plain "$dmf_plain" ||
        { echo "DM follow: $DMF_STARTUP does not hold the display manager's start line exactly once" >&2; rm -f "$dmf_plain"; return 1; }
    dmf_make_block "$dmf_plain" "$dmf_new" && dmf_check_block "$dmf_new" "$dmf_plain" ||
        { echo "DM follow: the new start-up script failed its checks" >&2; rm -f "$dmf_plain" "$dmf_new"; return 1; }
    # Backups first: the card keeps every version, the unit the untouched one.
    cp "$DMF_STARTUP" "$dmf_bak/startup.sh.before_dm_follow.$$" ||
        { echo "DM follow: could not save $DMF_STARTUP on the card" >&2; rm -f "$dmf_plain" "$dmf_new"; return 1; }
    [ -f "$dmf_bak/startup.sh.original" ] || cp "$dmf_plain" "$dmf_bak/startup.sh.original" 2>/dev/null || :
    mkdir -p "$DMF_DIR" 2>/dev/null || :
    if ! cp "$dmf_plain" "$DMF_ORIG.new" 2>/dev/null ||
       [ "`dmf_size "$DMF_ORIG.new"`" != "`dmf_size "$dmf_plain"`" ] || ! mv "$DMF_ORIG.new" "$DMF_ORIG"; then
        rm -f "$DMF_ORIG.new" "$dmf_plain" "$dmf_new"
        echo "DM follow: could not save $DMF_ORIG" >&2; return 1
    fi
    if ! cp "$dmf_src" "$DMF_LIB.new" 2>/dev/null ||
       [ "`dmf_size "$DMF_LIB.new"`" != "`dmf_size "$dmf_src"`" ] || ! mv "$DMF_LIB.new" "$DMF_LIB"; then
        rm -f "$DMF_LIB.new" "$dmf_plain" "$dmf_new"
        echo "DM follow: could not copy the library to $DMF_DIR" >&2; return 1
    fi
    # One line per ";"-separated entry (no tr: units lack a dependable one).
    if ! ( IFS=';'; for dmf_l in $dmf_conf; do echo "$dmf_l"; done ) > "$DMF_CONF.new" 2>/dev/null ||
       ! mv "$DMF_CONF.new" "$DMF_CONF"; then
        rm -f "$DMF_CONF.new" "$dmf_plain" "$dmf_new"
        echo "DM follow: could not write $DMF_CONF" >&2; return 1
    fi
    if ! dmf_replace_startup "$dmf_new" || ! dmf_check_block "$DMF_STARTUP" "$dmf_plain"; then
        # Put the plain script back; it passed its checks above.
        dmf_replace_startup "$dmf_plain" || echo "CRITICAL: put back $DMF_STARTUP from $DMF_ORIG before the next restart" >&2
        rm -f "$dmf_plain" "$dmf_new"
        echo "DM follow: the start-up script could not be replaced; left as it was" >&2; return 1
    fi
    rm -f "$dmf_plain" "$dmf_new" "$DMF_BOOTS" 2>/dev/null
    sync
    return 0
}

# dmf_uninstall TMPDIR: the start line back as it was, the folder removed.
# The caller has /mnt/system mounted read-write. Returns 1 when the script
# could not be put back (it is left as it was).
dmf_uninstall()
{
    dmf_tmp=$1; dmf_plain=$dmf_tmp/startup.plain.$$
    rm -f "$dmf_plain"
    if dmf_installed; then
        dmf_drop_block "$DMF_STARTUP" "$dmf_plain" && dmf_check_plain "$dmf_plain" &&
            [ "`dmf_lines "$dmf_plain"`" -eq "`expr \`dmf_lines "$DMF_STARTUP"\` - $DMF_BLOCK_LINES + 1`" ] ||
            { echo "DM follow: could not take the block out of $DMF_STARTUP; left as it was (saved copy: $DMF_ORIG)" >&2; rm -f "$dmf_plain"; return 1; }
        dmf_replace_startup "$dmf_plain" && dmf_check_plain "$DMF_STARTUP" ||
            { echo "CRITICAL: $DMF_STARTUP could not be put back; copy $DMF_ORIG over it before the next restart" >&2; rm -f "$dmf_plain"; return 1; }
        rm -f "$dmf_plain"
        echo "DM follow: the display manager's start line is back as it was"
    fi
    rm -f "$DMF_LIB" "$DMF_LIB.new" "$DMF_CONF" "$DMF_CONF.new" "$DMF_ORIG" "$DMF_ORIG.new" "$DMF_DIR/off" "$DMF_BOOTS" 2>/dev/null
    rmdir "$DMF_DIR" 2>/dev/null || :
    sync
    return 0
}
