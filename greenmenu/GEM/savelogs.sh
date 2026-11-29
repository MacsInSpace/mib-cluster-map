#!/bin/sh
. "`dirname "$0"`/common.sh"
echo "Phone map on the digital cluster: save logs"
# It takes up to two minutes and prints nothing until the end (#157: an
# owner saw no message and took the card out).
echo "Saving logs to the SD card. This takes up to 2 minutes:"
echo "leave the card in until a line starting \"Done:\" appears."
sh "$PKG/collect_logs.sh"
exit 0
