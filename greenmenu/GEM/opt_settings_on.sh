#!/bin/sh
# Green menu: put the on-screen settings page (mib-settings) on the unit. Off unless the owner
# picks this. The page's own installer does the work: it checks the train, writes, reads back.
. "`dirname "$0"`/common.sh"
. "$PKG/scripts/lib_settings_app.sh"
settings_app_on
exit 0
