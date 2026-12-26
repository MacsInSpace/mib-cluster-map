# Sourced by GEM/opt_settings_on.sh, opt_settings_off.sh and uninstall.sh, after common.sh.
# The settings page is a project of its own (github.com/MacsInSpace/mib2h-settings). The card
# carries its finished install folders as settings/<kind>/, each with a TRAINS list. A marker
# beside the page says this menu installed it: a page from its own card, which other mods may
# use too, is never removed from here.
SETTINGS_APP_DIR=/mnt/app/eso/hmi/lsd/mibsettings
SETTINGS_APP_MARK=$SETTINGS_APP_DIR/BY_CLUSTERMAP

# The folder on the card made for this train.
settings_app_folder()
{
    for sa_d in "$PKG"/settings/*; do
        [ -f "$sa_d/TRAINS" ] && [ -f "$sa_d/install.sh" ] || continue
        while read -r sa_t sa_rest; do
            case "$sa_t" in ''|'#'*) continue ;; esac
            case "$TRAIN" in "$sa_t"|"$sa_t"_[0-9]*) echo "$sa_d"; return 0 ;; esac
        done < "$sa_d/TRAINS"
    done
    return 1
}

settings_app_on()
{
    if [ ! -d "$PKG/settings" ]; then
        echo "Settings page: not on this card. Nothing was changed."
        return 1
    fi
    sa=`settings_app_folder`
    if [ -z "$sa" ]; then
        echo "Settings page: not made for this firmware yet ($TRAIN). Nothing was changed."
        return 1
    fi
    sa_own=
    if [ -d "$SETTINGS_APP_DIR" ] && [ ! -f "$SETTINGS_APP_MARK" ]; then sa_own=1; fi
    if sh "$sa/install.sh"; then :; else
        echo "Settings page: NOT installed. Read the messages above."
        return 1
    fi
    if [ -z "$sa_own" ] && mount -uw /mnt/app 2>/dev/null; then
        : > "$SETTINGS_APP_MARK"
        sync
        mount -ur /mnt/app 2>/dev/null
    fi
    echo "Settings page: ON after a reboot (hold the power button for 10 seconds)."
    return 0
}

settings_app_off()
{
    if [ ! -d "$SETTINGS_APP_DIR" ]; then
        echo "Settings page: not installed. Nothing was changed."
        return 0
    fi
    if [ ! -f "$SETTINGS_APP_MARK" ]; then
        echo "Settings page: it came from its own card, so it stays. Use that card to uninstall it."
        return 0
    fi
    sa=`settings_app_folder`
    if [ -z "$sa" ]; then
        echo "Settings page: this card has no uninstaller for it. Use the card it was installed from."
        return 1
    fi
    sh "$sa/uninstall.sh" || return 1
    echo "Settings page: OFF after a reboot (hold the power button for 10 seconds)."
    return 0
}
