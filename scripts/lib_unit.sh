# Sourced by the installer, the green menu and the log collector. What this
# project knows about a train (profiles.conf), and what this unit really has.

# train_has <profiles.conf> <train> <word>: its "train" line says <word>.
train_has()
{
    while read -r KEY SUB REST; do
        [ "$KEY" = train ] || continue
        case "$2" in
            *$SUB*) case " $REST " in *" $3 "*) return 0 ;; esac ;;
        esac
    done < "$1"
    return 1
}

# carplay_checked <profiles.conf> <train> <size>: a "carplay" line says this
# train's CarPlay library of <size> bytes was checked against its firmware
# package (tools/carplay_check.py). Not a "train" line: it does not make the
# train listed, so the defaults of unlisted trains stay.
carplay_checked()
{
    while read -r KEY SUB SIZE REST; do
        [ "$KEY" = carplay ] && [ "$SIZE" = "$3" ] || continue
        case "$2" in
            *$SUB*) return 0 ;;
        esac
    done < "$1"
    return 1
}

# train_listed <profiles.conf> <train>: some "train" line matches this train.
train_listed()
{
    while read -r KEY SUB REST; do
        [ "$KEY" = train ] || continue
        case "$2" in
            *$SUB*) return 0 ;;
        esac
    done < "$1"
    return 1
}

# unit_make <profiles.conf> <train>: sets CAR_MAKE, CAR_WINDOW, CAR_DPI,
# CAR_INSETS and CAR_CONTEXT from the first "make" line whose pattern matches.
unit_make()
{
    CAR_MAKE=; CAR_WINDOW=; CAR_DPI=125; CAR_INSETS=40,40,127,127; CAR_CONTEXT=70
    CAR_FULLFRAME=0
    # The fields are read into MK_* names: plain DPI here overwrote the
    # installer's own DPI (its --dpi value), which then went into GAL's
    # environment and silently beat the owner's GAL_SECONDARY_DPI.
    while read -r MK_KEY MK_PAT MK_NAME MK_WIN MK_DPI MK_INS MK_CTX MK_MORE; do
        [ "$MK_KEY" = make ] || continue
        case "$2" in
            $MK_PAT) CAR_MAKE=$MK_NAME; CAR_WINDOW=$MK_WIN; CAR_DPI=$MK_DPI
                  CAR_INSETS=$MK_INS; CAR_CONTEXT=$MK_CTX
                  case " $MK_MORE " in *" fullframe "*) CAR_FULLFRAME=1 ;; esac
                  return 0 ;;
        esac
    done < "$1"
    return 1
}

# unit_make_window <profiles.conf> <train> <WxH>: as unit_make, from the
# first "make" line whose pattern matches and whose window is WxH. Returns 1,
# changing nothing, when there is none.
unit_make_window()
{
    while read -r MK_KEY MK_PAT MK_NAME MK_WIN MK_DPI MK_INS MK_CTX MK_MORE; do
        [ "$MK_KEY" = make ] && [ "$MK_WIN" = "$3" ] || continue
        case "$2" in
            $MK_PAT) CAR_MAKE=$MK_NAME; CAR_WINDOW=$MK_WIN; CAR_DPI=$MK_DPI
                  CAR_INSETS=$MK_INS; CAR_CONTEXT=$MK_CTX; CAR_FULLFRAME=0
                  case " $MK_MORE " in *" fullframe "*) CAR_FULLFRAME=1 ;; esac
                  return 0 ;;
        esac
    done < "$1"
    return 1
}

# unit_make_1080 <profiles.conf> <train> <WxH>: CAR_DPI and CAR_INSETS from
# the first "make1080" line whose pattern matches and whose window is WxH, the
# values owners settled on with the 1080p frame. Returns 1, changing nothing,
# when there is none.
unit_make_1080()
{
    while read -r MK_KEY MK_PAT MK_NAME MK_WIN MK_DPI MK_INS MK_CTX MK_MORE; do
        [ "$MK_KEY" = make1080 ] && [ "$MK_WIN" = "$3" ] || continue
        case "$2" in
            $MK_PAT) CAR_DPI=$MK_DPI; CAR_INSETS=$MK_INS
                  return 0 ;;
        esac
    done < "$1"
    return 1
}

# viewsync_checked <profiles.conf> <train> <size>: a "viewsync" line says this
# train's lsd.jxe of <size> bytes was checked for the view detector.
viewsync_checked()
{
    while read -r VS_KEY VS_TRAIN VS_SIZE VS_REST; do
        [ "$VS_KEY" = viewsync ] && [ "$VS_SIZE" = "$3" ] || continue
        case "$2" in *$VS_TRAIN*) return 0 ;; esac
    done < "$1"
    return 1
}

# unit_fit <profiles.conf> <train> <WxH>: FIT_CLASSIC, FIT_LARGE and FIT_SPORT
# (top,bottom,left,right in window pixels; the last two may be empty) from the
# first "fit" line for this train and window. Returns 1 when there is none.
unit_fit()
{
    FIT_CLASSIC=; FIT_LARGE=; FIT_SPORT=
    while read -r FT_KEY FT_PAT FT_WIN FT_C FT_L FT_S FT_REST; do
        [ "$FT_KEY" = fit ] || continue
        case "$2" in $FT_PAT) ;; *) continue ;; esac
        case "$3" in $FT_WIN) ;; *) continue ;; esac
        FIT_CLASSIC=$FT_C; FIT_LARGE=$FT_L; FIT_SPORT=$FT_S
        return 0
    done < "$1"
    return 1
}

# unit_gal_check <package folder>: compare this unit's gal with profiles.conf.
# Sets PROBE_OUT (what it found, kept for the logs) and PROBE_MATCH (profile
# name). The card may not allow running programs, so it runs from /tmp.
unit_gal_check()
{
    PROBE_OUT=; PROBE_MATCH=
    PROBE_BIN=/tmp/clustermap_profile_check
    cp "$1/profile_check" "$PROBE_BIN" 2>/dev/null || return 1
    chmod 755 "$PROBE_BIN" 2>/dev/null
    PROBE_OUT=`"$PROBE_BIN" /mnt/app/eso/bin/apps/gal "$1/profiles.conf" 2>&1`
    rm -f "$PROBE_BIN"
    PROBE_MATCH=`echo "$PROBE_OUT" | sed -n 's/^match=\([A-Za-z0-9_]*\) tested=.*/\1/p'`
    [ -n "$PROBE_OUT" ]
}

# unit_tools: which commands this unit lacks. Units differ, and more than once
# a script has failed on a command that one unit did not have (printf and tr,
# #19 and #28). UNIT_MISSING: needed, nothing may be changed without them.
# UNIT_ABSENT: scripts work without them, kept in the logs.
unit_tools()
{
    UNIT_MISSING=; UNIT_ABSENT=
    command -v sh >/dev/null 2>&1 || { UNIT_ABSENT="(no command -v, not checked)"; return 0; }
    for t in sed grep awk wc cp mv rm mkdir chmod mount expr head tail; do
        command -v $t >/dev/null 2>&1 || UNIT_MISSING="$UNIT_MISSING $t"
    done
    for t in printf tr cmp diff cut sort df; do
        command -v $t >/dev/null 2>&1 || UNIT_ABSENT="$UNIT_ABSENT $t"
    done
    return 0
}
