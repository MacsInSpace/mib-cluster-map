#!/bin/sh
# Green menu entry: can this unit's own video decoder be used for the map?
# Decodes a one-second test clip into memory and compares every picture with
# the reference. Changes nothing; GAL_PLAYER_DECODER=hw is switched on from
# ClusterMapAndroidAuto.
. "`dirname "$0"`/common.sh"
echo "Phone map on the digital cluster: hardware decoder check"
echo "Firmware train: $TRAIN"
hw_libs
hw_check
HWC_RC=$?
if [ "$HWC_RC" -eq 0 ]; then
    echo "This unit can decode the map with its own decoder, at about a third of"
    echo "the processor time. Switch it on: ClusterMapAndroidAuto > Hardware decoder ON."
elif [ "$HWC_RC" -eq 2 ]; then
    echo "Nothing was decided about this unit's decoder: fix the card and run the check again."
else
    echo "Leave the hardware decoder off on this unit. Please report this screen"
    echo "(the details are in ClusterMap/logs/hw_check.txt on the card)."
fi
# last line: the settings page shows only this one
case "$HWC_RC" in
    0) echo "Result: the hardware decoder works on this unit." ;;
    2) echo "Result: not decided, run the check again." ;;
    *) echo "Result: leave the hardware decoder off on this unit." ;;
esac
exit 0
