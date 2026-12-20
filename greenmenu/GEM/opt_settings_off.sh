#!/bin/sh
# Green menu: take the on-screen settings page (mib-settings) off the unit again.
. "`dirname "$0"`/common.sh"
. "$PKG/scripts/lib_settings_app.sh"
settings_app_off
exit 0
