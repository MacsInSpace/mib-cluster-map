# Testing the touchpad cursor

The touchpad cursor is being tried on as many head units as possible. What
you send back tells us whether your unit's firmware and touchpad work. It takes one install and a
short drive.

The install adds the cursor's files (`ClusterMapStart.jar`,
`ClusterMapAaTouch.jar`) only once the cursor is switched on, and only on a
unit whose interface they were checked against; `update_result.txt` on the
card says which. If Android Auto stops working after the install, uninstall
(green menu > ClusterMap > 4) and tell us your train (first line of
`update_result.txt`).

## 1. Install

1. Switch the cursor on: green menu > ClusterMap > ClusterMapTouchpad > ON
   (or set `CLUSTERMAP_AA_TOUCH_CURSOR=1` in the card's
   `gal_dualscreen.conf`).
2. Copy the package to the SD card as usual and install it (see
   [Install.md](Install.md)). Reboot.
3. Read `update_result.txt` on the card: the `Own features:` line says
   "added", or why not.

## 2. Touchpad cursor (cars with an MMI touchpad)

Green menu > ClusterMap > **ClusterMapTouchpad**:

| Entry | What it does |
|---|---|
| 1 / 2 | Cursor ON / OFF |
| 3 | Cursor speed: turn the knob, press it to save (40-200 %) |
| 4 | Cursor speed back to normal (115 %) |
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
   On the newer interface hold for half a second, while the dot shows.
   The dot grows a little for a moment at each click, and stays bigger
   while a drag or long press holds.
   The green menu has other ways (12 to 14), and the cursor's look (15 to
   18) for a phone set to a fixed light or dark look.
3. Set a speed you like (3) and note it; tell us if it jumps, drags, or
   moves the wrong way.
4. If nothing moves at all, switch the test log on (6), swipe, tap and circle
   on the touchpad for a minute, then save the logs.

A6/A7 C7.5 is car-tested. The newer interface (A4/A5/Q5/Q7, A3, Q2) has had
one car so far: an A3/RS3 8V (`P5089`), where the cursor and taps work
and drag is new
([what was found](research/touchpad_newer_interface.md)). There please also tell us:
whether the dot shows over Android Auto's picture, whether it runs the same
way as your finger, whether a tap lands under the dot, and whether holding
still, then moving, drags. A control panel with only a knob, and VW, SEAT and
Skoda units, stay as they are.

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
