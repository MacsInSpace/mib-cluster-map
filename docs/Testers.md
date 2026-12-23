# Testing the touchpad cursor

The touchpad cursor is being tried on as many head units as possible. What
you send back tells us whether your unit's firmware and touchpad work. It takes one install and a
short drive.

Every install adds the feature's files (`ClusterMapStart.jar`,
`ClusterMapAaTouch.jar`); nothing changes until you switch it on in the
green menu. `update_result.txt` on the card says whether your unit's
interface was checked against them; if not, it is a try. If Android Auto
stops working after the install, uninstall (green menu > ClusterMap > 4)
and tell us your train (first line of `update_result.txt`).

## 1. Install

1. Copy the package to the SD card as usual and install it (see
   [Install.md](Install.md)). Reboot.
2. Read `update_result.txt` on the card: the `Own features:` line says
   "added" (checked) or "added to TRY".

## 2. Touchpad cursor (cars with an MMI touchpad)

Green menu > ClusterMap > **ClusterMapTouchpad**:

| Entry | What it does |
|---|---|
| 1 / 2 | Cursor ON / OFF |
| 3 | Cursor speed: turn the knob, press it to save (40-200 %) |
| 4 | Cursor speed back to normal (120 %) |
| 5 | Status and the log's last lines |
| 6 / 7 / 8 | Test log of keys and touchpad: on / off / status |

1. Choose **1**, then **reboot**: the cursor moves straight away, but the
   phone only accepts taps when it was told of a touchscreen at the unit's
   start.
2. On the Android Auto screen: move a finger on the touchpad and a round
   cursor follows; a tap clicks there. The knob, BACK and the soft keys work
   as before. Try a few apps: maps, media, messages.
   A tap close to the pad's edge (up, down, left, right) moves Android
   Auto's focus instead and hides the cursor, to use with the knob; turning
   the knob hides it too. Tap nearer the middle to click.
   To drag (pan a map, scroll, move a slider): press in the middle, hold
   still for a moment, then move (held without moving it is a long press).
   The dot grows a little for a moment at each click, and stays bigger
   while a drag or long press holds.
   The dot is dark when the cockpit's map is light and white with a dark
   shadow when it is dark, so it follows the phone's look; without the map
   on the cockpit it follows the car's day or night design. As a test, 19
   makes it follow what is under it on the centre screen instead (tell us
   if the cursor feels slower with it, picks the wrong look, or flickers).
   The green menu has other ways to drag (12 to 14), and fixed looks for
   the cursor (16 to 18).
3. Set a speed you like (3) and note it; tell us if it jumps, drags, or
   moves the wrong way.
4. If nothing moves at all, switch the test log on (6), swipe, tap and circle
   on the touchpad for a minute, then save the logs.

A6/A7 C7.5 is car-tested. The newer interface (A4/A5/Q5/Q7, A3, Q2) is built
from its firmware and **not tried in a car yet**, so there please also tell us:
whether the dot shows over Android Auto's picture, whether it runs the same
way as your finger, and whether a tap lands under the dot. A control panel
with only a knob, and VW, SEAT and Skoda units, stay as they are.

## 3. Send the logs

1. Green menu > ClusterMap > **3. Save logs to SD**, before switching off
   (the logs live in memory until then).
2. Send the newest `ClusterMap/run_logs/<number>` folder and
   `update_result.txt`. Say which car and which touchpad (on the console, or
   on top of the knob).

What we read in them:

| File | Tells us |
|---|---|
| `update_result.txt` | your train and its interface build (`lsd.jxe` size) |
| `clustermap-aatouch.log` | whether the touchpad gave finger moves, the cursor's speed, the taps sent, and whether the phone was told of a touchscreen (`announce:`) |
| `clustermap-aainput.log` | (test log) every key and touchpad event as the unit sees it |
