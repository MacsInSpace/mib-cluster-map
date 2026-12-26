#!/bin/sh
# Green menu switch: CLUSTERMAP_FIT_DIALS=0 through the unit's own copy of the
# installer, as the settings page does it.
. "`dirname "$0"`/common.sh"
W=/mnt/app/eso/lib/gal_dualscreen/pkg/scripts/apply_setting.sh
if [ -r $W ]; then
    echo "Applying: up to a minute. Leave the car on."
    sh $W CLUSTERMAP_FIT_DIALS 0
    # What it did on this car: the area per view, or that it has no numbers.
    grep '^Fit to dials:' /tmp/clustermap_apply.log 2>/dev/null
else
    echo "The cluster map is not installed, or is an older release: install it from this card first."
fi
exit 0
