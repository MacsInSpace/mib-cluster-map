# Testing the speed badge (and the touchpad cursor)

These features are being tried on as many head units and cockpits as
possible. What you send back becomes built-in places for your car, and
tells us whether your unit's firmware works. It takes one install and a
short drive.

The install adds the speed badge's files (`ClusterMapStart.jar`,
`ClusterMapSpeed.jar`) only once the badge is switched on, and only on a
unit whose interface they were checked against; `update_result.txt` on the
card says which. If Android Auto stops working after the install, uninstall
(green menu > ClusterMap > 4) and tell us your train (first line of
`update_result.txt`).

## 1. Install

1. Switch the badge on: green menu > ClusterMap > ClusterMapSpeed > **1**
   (or set `CLUSTERMAP_SPEED_BADGE=1` in the card's `gal_dualscreen.conf`).
2. Copy the package to the SD card as usual and install it (see
   [Install.md](Install.md)). Reboot.
3. Read `update_result.txt` on the card: the `Own features:` line says
   "added", or why not.

## 2. Speed badge

Green menu > ClusterMap > **ClusterMapSpeed**:

| Entry | What it does |
|---|---|
| 1 / 2 | Speed ON, type 1 (text) or type 2 (white circle) |
| 3 | Speed OFF |
| 4-7 | Start from a corner of the cockpit map |
| 8 / 9 | Move horizontally / vertically: turn the MMI knob, press it to save |
| 10 | Size: turn the knob, press it to save |
| 11 | Back to the built-in place and size |
| 12 / 13 | Red digits over the limit + 10: on / off |
| 14 | Status and the log's last lines |

1. Choose **1** or **2** with the phone connected and the map on the
   cockpit: once the install above has added the jars, the badge shows
   within a few seconds, and the other entries count at once too. With Audi's hardware decoder, 1 and
   2 also switch it to drawing into memory (`GAL_PLAYER_NVSS_DIRECT=0`),
   without which the badge cannot be drawn; only when that changes does
   the badge wait for the next phone connection (unplug, plug in again).
2. If it is in the wrong place, pick the nearest corner (4-7), move it (8,
   9) and size it (10) until it sits where you want it, for example over the
   traffic sign. Each save writes one line to
   `ClusterMap/run_logs/speed_badge_places.txt`: that line is what we turn
   into your car's built-in place.
3. Drive for 10 minutes or more, ideally past a few speed-limit signs. Note
   anything odd: a wrong speed, a limit that differs from the cockpit's sign,
   red digits when not speeding.

## 3. Send the logs

1. Green menu > ClusterMap > **3. Save logs to SD**, before switching off
   (the logs live in memory until then).
2. Send the newest `ClusterMap/run_logs/<number>` folder, the
   `speed_badge_places.txt` next to it and `update_result.txt`, with a photo
   of the cockpit showing the badge if you can. Say which car, which
   cockpit and whether you use Android Auto or CarPlay.

What we read in them:

| File | Tells us |
|---|---|
| `update_result.txt` | your train and its interface build (`lsd.jxe` size) |
| `clustermap-speedbadge.log` | whether the car's speed, the camera's traffic signs and the navigation's limit reach the unit (`speed from:`, `camera sign`, `limit:` lines) |
| `speed_badge_places.txt` | where you placed the badge, on which window size |
| `clustermap-speedbadge.where` | where the player drew it |
