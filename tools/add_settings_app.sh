#!/bin/sh
# Put mib-settings' finished install folders on the card, as ClusterMap/settings/<kind>/.
#   tools/add_settings_app.sh <ClusterMap dir> <mib-settings build dir>
# The build dir is the one mib-settings' tools/package_vw.sh and package_audi.sh write (sd/, sd_audi/).
# Jars must be the ones in thirdparty/mib-settings/PINS, so a card never carries an unknown build.
set -eu
ROOT=$(cd "$(dirname "$0")/.." && pwd)
D=$1 B=$2
# the green menu, this page and the docs list the same things (rule 20)
python3 -I "$ROOT/tools/menu_docs_check.py" --page "$B/sd/MibSettings/apps/mib-cluster-map.msd" ||
    { echo "REJECTED: the green menu, the settings page and the docs differ"; exit 1; }
rm -rf "$D/settings"; mkdir -p "$D/settings"
for pair in vw:sd audi:sd_audi; do
    kind=${pair%%:*}; src=$B/${pair#*:}/MibSettings; to=$D/settings/$kind
    [ -f "$src/install.sh" ] || { echo "REJECTED: no $src"; exit 1; }
    mkdir -p "$to"
    # its own menu screen and update files stay out: this card has one menu and one update
    cp "$src"/*.jar "$src/install.sh" "$src/uninstall.sh" "$src/status.sh" "$src/mset.sh" "$src/TRAINS" "$to/"
    cp -R "$src/apps" "$to/apps"
    if [ -d "$src/icons" ]; then cp -R "$src/icons" "$to/icons"; fi
    for j in "$to"/*.jar; do
        n=$kind/$(basename "$j"); h=$(shasum -a 256 "$j" | cut -d' ' -f1)
        grep -qx "$h  $n" "$ROOT/thirdparty/mib-settings/PINS" || { echo "REJECTED: $n is not the pinned build ($h)"; exit 1; }
    done
done
cp "$ROOT/LICENSE" "$D/settings/LICENSE"
echo "Settings page added to the card (vw, audi)."
