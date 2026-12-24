# Settings

**Most owners never change anything.** The installer recognises your car and
uses the values other owners of the same car have already tested. This page
is for when something on your cockpit isn't quite right.

## Why there are settings at all

One installer covers VW, SEAT, Skoda and Audi head units, and the cars it
draws into are not alike:

- **The cockpit windows differ.** The map window is 800×480 on most VW
  cockpits, 1010×376 on SEAT, Skoda and some VWs, 1440×455 on the Audi A3, A4,
  Q2 and Q5, and 800×298 on the A6/A7. Different dials sit around it.
- **The phones decide how they draw.** Android Auto and CarPlay choose their
  text size, cards and layout from what the car tells them about the screen.
  Those numbers have to be tuned per cockpit, by eye, on the road.
- **Waze and Google Maps behave differently**, and so do iPhones and Android
  phones.
- **Some fixes only suit some cars.** A change that cures one car can break
  another (the turn-arrows jar works on SEAT but blanks the map on VW), so
  those changes ship switched off.
- **Some features are new.** They stay off until owners have tested them on
  that car. Once a car is tested, the setting becomes that car's `auto`
  value in the next release.

So most settings ship as `auto` (the installer fills in your car's tested
value) or switched off.

## How to change a setting

1. On the SD card, open `ClusterMap/gal_dualscreen.conf` in a plain text
   editor. The file is grouped into the same sections as this page.
2. **A line that starts with `#` is switched off.** To use one, delete the `#`
   at the very start of the line and set the value. Keep only one active line
   per setting.
   ```ini
   #CLUSTERMAP_CARPLAY_CARD_POSITION=left    <- off: no effect
   CLUSTERMAP_CARPLAY_CARD_POSITION=top      <- on
   ```
3. Save, put the card back, **install again**, then reboot. Editing the file
   alone changes nothing on the unit.
4. `ClusterMap/update_result.txt` on the card says what the installer used.

**Your changes are kept.** Each install remembers the lines you changed and
puts them back at the next install (even from a new release's fresh file),
unless you change that line again on the new card. `update_result.txt` lists
what was kept. `CLUSTERMAP_KEEP_SETTINGS=0` installs only what the card says:
use it once if a setting from an older release keeps coming back. Settings
from before v1.1.1-beta19 are not carried over. Uninstall forgets them.

## Three places to change a setting

| Where | Good for |
|---|---|
| [The page on the car's screen](SettingsPage.md) | The common settings, by touch. Off until you switch it on; not on every car |
| [The green menu](#the-green-menu) | The common settings on every car, and the Audi A6/A7 button and media extras |
| The file on the card (above) | Everything on this page |

All three change the same settings, and all are kept at the next install.

### The green menu

Hold MENU > `Testmode` > `Green Developer Menu` > `ClusterMap`. No editing
needed. Most switches count when the phone connects again; the menu line says
when it needs more.

| Screen | What it has |
|---|---|
| `ClusterMap` | Status check, install, save logs, uninstall |
| `ClusterMapAndroidAuto` | Android Auto map off/on (`GAL_DUALSCREEN_ENABLE`), light / dark / headlights (`GAL_SECONDARY_UI_THEME`), picture: standard, sharper (`CLUSTERMAP_FULL_FRAME`), 720p, 1080p, hardware decoder (`GAL_PLAYER_DECODER`), keep the phone's map (`GAL_PLAYER_REASSERT`), restart the map now, map insets per cockpit view |
| `ClusterMapCarPlay` | CarPlay map off/on (`CLUSTERMAP_CARPLAY`), what it shows (`CLUSTERMAP_CARPLAY_VIEW`), where the turn card goes (`CLUSTERMAP_CARPLAY_CARD_POSITION`), keep the map during a route (`CLUSTERMAP_CARPLAY_HIDE_NAV`). These install again from the card, then reboot; the settings page needs no card |
| `ClusterMapSupport` | Collect files for porting, switch to turn arrows, hardware decoder check, performance figures in the log, **the [settings page](SettingsPage.md) on/off** |
| `ClusterMapWheelKeys` | A6/A7: [wheel buttons](#wheel-keys) as next / previous song |
| `ClusterMapMediaText` | A6/A7: [song and radio text](#media-text) on the cockpit |
| `ClusterMapTelKey` | A6/A7: [TEL button](#tel-key) opens CarPlay / Android Auto |
| `ClusterMapCalls` | A6/A7: [CarPlay calls](#carplay-calls) |
| `ClusterMapHeaterKey` | A6/A7: [hold RADIO](#heater-key) for the auxiliary heater |
| `ClusterMapCarKey` | A6/A7: [hold CAR](#car-key) to raise / lower the car |

## Every setting

Click a setting below to open it.

- [1. Map on/off and day/night](#1-map-onoff-and-daynight)
- [2. Android Auto map: size and position](#2-android-auto-map-size-and-position)
- [3. Picture and decoder](#3-picture-and-decoder)
- [4. Android Auto extras: turn info, music, keeping the map during a route](#4-android-auto-extras-turn-info-music-keeping-the-map-during-a-route)
- [5. CarPlay map](#5-carplay-map)
- [6. Audi A6/A7 C7.5 CarPlay extras](#6-audi-a6a7-c75-carplay-extras): wheel zoom, wheel keys, media text, calls, TEL, CAR and RADIO buttons
- [7. Logs](#7-logs)
- [8. Porting and developer settings](#8-porting-and-developer-settings)
- [Values owners have settled on](Install.md#settings-owners-have-settled-on)

## 1. Map on/off and day/night

<details>
<summary><code>GAL_DUALSCREEN_ENABLE</code>: the cockpit map on or off (shipped: <code>1</code>)</summary>

`0` leaves everything installed but switches the cockpit map off: Android
Auto works as before, with no map in the cockpit. Use it to compare with
stock without uninstalling, or if a wireless Android Auto adapter stops
working with the map (#101). Also in the green menu: `ClusterMapAndroidAuto` >
Android Auto map OFF / ON (reconnect the phone after).

</details>

<details>
<summary><code>CLUSTERMAP_CARPLAY</code>: the CarPlay map on or off (shipped: on)</summary>

`0` installs the Android Auto map only and leaves CarPlay completely stock.
Use it if a **wireless CarPlay adapter** stops working, drops, or loses the
cockpit map with the CarPlay map installed (#55, #56, #196, #207). Some
adapters work fine with it: a Carlinkit 5.0, and an Ottocast Mini Pico on a
VW `K3342` (#58).

</details>

<details>
<summary><code>GAL_SECONDARY_UI_THEME</code>: day/night (shipped: <code>0</code>, follows the headlights)</summary>

`0` follows the headlights like the centre screen, `1` is always light, `2`
always dark. Google Maps follows it. **Waze before 5.28 draws its cockpit map
dark**, whatever is set (a Waze bug, reported to Google); Waze 5.28 (beta,
November 2026) follows the headlights on at least one VW (#239). `1` or `2` uses two
bytes of the insets message, so fewer insets can go above 127. Also in the
green menu: `ClusterMapAndroidAuto`.

</details>

<details>
<summary><code>CLUSTERMAP_SPLASH</code>: start-up splash (shipped: <code>1</code>)</summary>

When the cockpit switches to the phone's map it shows the project's mark for
about 2.5 s, then fades into the map. Not shown with Audi's direct hardware
decoder. `0` turns it off.

</details>

<details>
<summary><code>CLUSTERMAP_SPEED_BADGE</code>: speed over the map (shipped: off)</summary>

`1` draws the car's speed at the top of the map (centred over the traffic
sign on the A6/A7 cockpit, top right elsewhere): the number with the unit
(`km/h` or `mph`, as the MMI is set) small under it, in one of two types
(`CLUSTERMAP_SPEED_BADGE_STYLE`). More than `CLUSTERMAP_SPEED_BADGE_OVER`
over the speed limit, the number and unit turn
`CLUSTERMAP_SPEED_BADGE_OVER_COLOR` (`CLUSTERMAP_SPEED_BADGE_RED=0`: never).
The limit is the one the car's traffic sign recognition gives (camera, map
or both, as the cockpit's sign) where the car sends it to the MMI, else the
navigation's; the log says which.

The speed comes through the package's own `ClusterMapSpeed.jar`, started by
`ClusterMapStart.jar` (one stock Android Auto class, as stock otherwise).
The install adds both only while `CLUSTERMAP_SPEED_BADGE=1`: switch the
badge on in the green menu (or set the line on the card), then install and
reboot once; with it off, an install takes them out again. Only on the
interfaces (`lsd.jxe`) they were checked against, the ones that have the
stock class: **A6/A7 C7.5 K3663** (car-tested),
A6 C7.5 P3634, US AU57x K3341, CN AU57x K1006, AUG22 K3346 and P3241
(A3/Q2), AU62x K3331, AU276
P5088, AU37x P5089, AU43x P5098; more as owners' firmware is checked. VW,
Skoda, SEAT and the older Audi firmwares have no such class, and any other
build is skipped: `update_result.txt` says why. Sending the unit's
`lsd.jxe` size and train (green menu > Save logs) lets a build be added;
what to send is in
[Testers.md](Testers.md). The speed is the car's own speed where the car sends it (the data
the MMI gives Audi's tablets), else the navigation's (true speed, in 2 km/h
steps, about once a second, a little under the needle); `0` whenever the car
stands still. No speed for 30 s and the badge goes. Drawn
where the player draws with OpenGL, as the splash. With Audi's hardware
decoder drawing straight to the cockpit it also needs
`GAL_PLAYER_NVSS_DIRECT=0`, which decodes into memory instead and costs more
CPU. Green menu: `ClusterMapSpeed`: 1 turns it on as type 1, 2 as
type 2, both also setting the decoder; 3 turns it off and puts the decoder
back only if 1 or 2 changed it; 12 / 13 switch red over the limit on or
off; 14 shows the settings, the speed now, the last limit line and the
log's last lines.

- `CLUSTERMAP_SPEED_BADGE_SOURCE`: `shown` (shipped) the car's speed as
  the cockpit shows it, `real` the car's true speed, `nav` the
  navigation's only.
- `CLUSTERMAP_SPEED_BADGE_STYLE`: `1` (shipped) the text alone, no
  background: on a dark map white with a soft dark shadow, on a light map
  dark grey with a soft light glow; red over the limit, always with the
  light glow. The map's own brightness under the badge decides, not the
  car's day or night design. `2` a white circle with the text in
  black.
- `CLUSTERMAP_SPEED_BADGE_SIZE`: height in pixels of the map's window,
  30-120 and at most a third of the window, the width 1.5 times that.
- `CLUSTERMAP_SPEED_BADGE_LEFT`, `CLUSTERMAP_SPEED_BADGE_RIGHT`,
  `CLUSTERMAP_SPEED_BADGE_TOP`, `CLUSTERMAP_SPEED_BADGE_BOTTOM`: gaps to
  the window's left, right, top and bottom edges in pixels; a left gap wins
  over a right one, a top gap over a bottom one. Green menu:
  `ClusterMapSpeed` sets them. 4-7 start from a corner (8 px
  from both edges); 8 and 9 move the badge with the MMI knob, live on the
  cockpit (2 px a detent, more when turned fast); pressing the knob or BACK
  saves, and so do 30 s without a turn; 10 changes the size the same way (1 px a
  detent, within the size limits above, saved as `CLUSTERMAP_SPEED_BADGE_SIZE`); 11 goes back
  to the built-in place and size.
  Every save also adds a line to `ClusterMap/run_logs/speed_badge_places.txt`
  on the card (car, cockpit view, window size, type, gaps), which Save logs
  copies: send it in, and the place can become the built-in one for that
  cockpit.
- These default to the cockpit's own place: the 800x298 Audi MOST cockpit
  (A6/A7 C7.5) has it top left, centred over the traffic sign between the
  tab bar and the sign's box, clear of the speedometer (44 high, centre 155
  from the left, 5 from the top); any other window gets 15% of its height
  in the top-right corner.
- `CLUSTERMAP_SPEED_BADGE_RED`: `1` (shipped) the text turns red over the
  limit, `0` never. Green menu `ClusterMapSpeed` 12 / 13.
- `CLUSTERMAP_SPEED_BADGE_OVER`: how far over the limit turns it, in the
  badge's unit (shipped `10`).
- `CLUSTERMAP_SPEED_BADGE_OVER_COLOR`: the text's colour over the limit,
  `RRGGBB` (shipped `CC0000`).

The player log says where it drew it and when it turned (`speed badge:`);
`/tmp/clustermap-speedbadge.log` has the jar's side (unit, limits).

</details>

## 2. Android Auto map: size and position

These change **Android Auto only**. CarPlay has its own in section 5.
Start from the [values owners have settled on](Install.md#settings-owners-have-settled-on)
for your car.

<details>
<summary><code>GAL_SECONDARY_DPI</code>: map text and card size (shipped: <code>auto</code>)</summary>

Lower draws the map's text, icons and cards smaller, so more map shows.
Higher draws them larger. Below about 140, Google Maps changes from two
cards to one in the middle. `auto` is what owners settled on for your make:
SEAT 125, Skoda 125, VW 138, Audi A4 B9 140, the A3 8V with 1080p 160,
otherwise 125. A number here is kept as it is. Not used by CarPlay.

</details>

<details>
<summary><code>GAL_SECONDARY_INSETS</code>: keeping buttons and cards clear of the dials (shipped: <code>auto</code>)</summary>

Four numbers, **top, bottom, left, right**: how far from each edge the phone
keeps its buttons, cards and the car. Change it when the arrival time, the
turn card or the car hides behind a dial or warning light. The phone keeps
the car near the middle of the space left over, so to move the car **down**,
raise the first number or lower the second, in steps of 10 (#96). Raising
the second number moves it up.

`auto` is SEAT `105,127,127,127`, Skoda `40,127,127,127`, VW `52,82,127,127`,
`K3341` `110,127,127,127`, and `40,40,127,127` otherwise. On 800×480 at most
three of the four can be above 127 (only one with `GAL_SECONDARY_UI_THEME`
1 or 2); larger ones are cut to 127.

With **Sharper map** on a 1440×455 Audi, a top or bottom inset of 114 or less
comes out as 0 (#96): use a larger value, or `CLUSTERMAP_FULL_FRAME=0`. The
installer says so when it happens. Without its own CarPlay insets, CarPlay
uses these too.

On the [settings page](SettingsPage.md) each side has its own row (**Android
Auto: size and position**). The page writes this line for you. The four rows
are stored as `CLUSTERMAP_AA_TOP`, `CLUSTERMAP_AA_BOTTOM`,
`CLUSTERMAP_AA_LEFT` and `CLUSTERMAP_AA_RIGHT`; they only mirror this
setting, so on the card change `GAL_SECONDARY_INSETS`, not those.

</details>

<details>
<summary><code>GAL_SECONDARY_LARGE_INSETS</code>, <code>_SPORT_INSETS</code>, <code>_DEFAULT_VIEW</code>: insets per cockpit view (shipped: off)</summary>

Some cockpits show the map in differently shaped spaces: an A3 8V has
Classic, Large and Sport views, and a SEAT has standard and large dials
(#211). One set of insets can't keep the card and car clear of the dials in
all of them. Set `GAL_SECONDARY_LARGE_INSETS` and/or
`GAL_SECONDARY_SPORT_INSETS` (four numbers, as `GAL_SECONDARY_INSETS`, which
becomes the Classic view), and `GAL_SECONDARY_DEFAULT_VIEW` for the view at
start. Then green menu > `ClusterMapAndroidAuto` > **15**, **16** or **17** tells
the cluster map which view is showing, and the phone redraws with that
view's insets straight away. By kashavsehra (#183), car-tested on his A3.
On the A3 8V, `CLUSTERMAP_VC_VIEW_SYNC=1` follows the cockpit's own View
button and writes the detected view to `/tmp/gal_view`; install again after
changing it. This Java feature is independently enabled from Android Auto
cover art, and either or both can be selected in the settings.

</details>

<details>
<summary><code>CLUSTERMAP_FULL_FRAME</code>: Sharper map (shipped: <code>auto</code>)</summary>

On a wide window the phone normally leaves margins, and only part of the
picture carries map. `1` has the phone draw on the whole frame with wide
pixels instead: more detail, same layout. From AMDFX60's fork, car-tested on
his Skoda Superb. `auto` is 1 where owners settled on it (VW 1010×376) and 0
elsewhere. Also in the green menu: `ClusterMapAndroidAuto` > **7**.

</details>

<details>
<summary><code>CLUSTERMAP_720P</code>, <code>CLUSTERMAP_1080P</code>: sharpest map (shipped: <code>0</code>, <code>auto</code>)</summary>

The phone sends a 1280×720 or 1920×1080 picture and the player keeps the
cockpit window's pixels 1:1. Only worth it on a window larger than 800×480,
and it costs processor time. Use one or the other; both take precedence over
`CLUSTERMAP_FULL_FRAME`.

- **1080p** needs the hardware decoder (`GAL_PLAYER_DECODER=hw`). `auto` is 1
  on the Audi A3/S3/RS3 8V `P5089` (with DPI 160 and insets `50,100,75,75`),
  and 0 elsewhere.
- **720p on VW, Skoda and SEAT is always decoded in software**, even with
  `GAL_PLAYER_DECODER=hw` (see `GAL_PLAYER_HW_HD`). That is heavy work for the
  unit, and the 1010×376 cockpits gain little from it.

</details>

<details>
<summary><code>CLUSTERMAP_HD_RECOVERY</code>: when 720p/1080p decoding fails (shipped: <code>nextboot</code>)</summary>

Every mode first retries once. On a second failure: `stock` goes back to the
car's own map until the next reboot; `nextboot` does that, and the phone's
next connection (plugging it in again, or the next boot) runs one size
smaller (1080p > 720p > 800×480), once; after that the chosen size is tried
again. `restart` restarts Android Auto straight away one size smaller (the
centre screen is without it for about 15 s). With `GAL_PLAYER_NVSS_SPLIT=1`
the usual cause, a picture too big for the decoder, no longer fails.

</details>

<details>
<summary><code>GAL_CROP_TOP</code>, <code>GAL_CROP_BOTTOM</code>: manual crop (shipped: off)</summary>

Crop rows from the top and bottom of Android Auto's 800×480 picture and
stretch the rest to the window. For a 1440×455 window, 15 and 10 leave
exactly 455 rows. Remove the `#` from both lines. Tested on an Audi A3 8V
(#85).

</details>

<details>
<summary><code>GAL_PLAYER_WINDOW</code>: the cockpit window's size (shipped: off)</summary>

Set, it wins over the size the display manager lists for the cockpit map
(window 33); `update_result.txt` then shows both. Only if the cluster map
window was not listed and the installer guessed wrong, or the listed size
gives no map. It assumes 1010×376 on SEAT and Skoda and 800×480 on VW, but
some VW cockpits are 1010×376 (#52). The Q7 4M `K0730` lists 1440×455; the
installer uses 1440×454 there by itself from v1.2.21 (1440×542 from v1.2.19,
#290).
Example: `GAL_PLAYER_WINDOW=1010x376`.

A size set here (or the K0730's own) is kept. Up to v1.2.22 the player
changed it to the window it found at its first start, so on the K0730 the
next drive was 1440×542 again (#290). The player now logs
`keeping ... chosen on purpose (window_keep)` instead.

</details>

<details>
<summary><code>GAL_PRIMARY_DPI</code>: Android Auto on the centre screen (shipped: off)</summary>

Not the cockpit: the **centre screen**. Lower shows smaller text and more on
screen, higher larger, 60 to 400. The unit's own value is 213. The same as
aawireless's DPI setting, which its passthrough mode loses. Reconnect the
phone after installing. Car-tested in #71.

</details>

## 3. Picture and decoder

<details>
<summary><code>GAL_PLAYER_DECODER</code>: hardware or software decoding (shipped: <code>auto</code>)</summary>

- `hw` uses the unit's own video decoder, at about a third of the processor
  time. It is car-tested on the Golf `P4521` and the Audi A3 8V `P5089`.
- `sw` decodes on the processor. It works everywhere.
- `auto` is `hw` on the trains where owners have tested it, and `sw` on every
  other.

On any other car, run the green menu's **Hardware decoder check**
(`ClusterMapSupport`) first: it says `usable` or `not usable` and changes
nothing. If `hw` won't open, the player uses software; if it fails while
decoding, it stays off until the next reboot. Also a green menu switch:
`ClusterMapAndroidAuto`. `update_result.txt` says which one it chose.

</details>

<details>
<summary><code>GAL_PLAYER_HW_HD</code>: hardware decoding for 720p/1080p on VW, Skoda, SEAT (shipped: off)</summary>

On VW, Skoda and SEAT the unit's decoder is used for the 800×480 picture
only; 720p and 1080p are decoded in software. At 720p it blacked out a
Skoda's centre screen each time Android Auto came back to it (#145). `1` uses
it for them anyway (not recommended). Audi's direct path is not affected.
`update_result.txt` says when this applies ("decoded in SOFTWARE on this
car").

</details>

<details>
<summary><code>GAL_PLAYER_HW_VISIBLE</code>: copy only the visible part of a hardware-decoded 720p/1080p picture (shipped: off)</summary>

When the unit's decoder works into memory at 720p or 1080p (with
`GAL_PLAYER_HW_HD=1`, or `GAL_PLAYER_NVSS_DIRECT=0` on the Audi TT), the
player copied the whole frame although the cockpit shows only part of it: on
the TT 1440×542 of 1920×1080, and the copy held it at about 14 pictures a
second (#99). `1` copies only the shown part (the frame less
`GAL_SECONDARY_MARGINS`), as smondejar did on his TT (about 25). The stream
player's log then says "copying only the visible …". Not car-tested yet.

</details>

<details>
<summary><code>GAL_PLAYER_NVSS_OUTPUT</code>: the decoder's output (shipped: 1, line off)</summary>

Which output the unit's decoder draws to when it draws straight to the
cockpit. With the line off the player uses 1, which is car-tested for Audi
hardware decoding with 1080p. If the cluster stays black with `hw`, try `0`.
On Skoda, output 1 reports as 0×0.

</details>

<details>
<summary><code>GAL_PLAYER_NVSS_DIRECT</code>: Android Auto's own screen gives up with <code>hw</code> (shipped: on, line off)</summary>

With `GAL_PLAYER_DECODER=hw` the player can draw straight to the cockpit.
On an Audi TT 8S (#99) that held the decoder Android Auto's own screen
needs, and that screen closed after a few seconds. `0` decodes into memory
instead (about 25 fps there, with `GAL_PLAYER_HW_HD=1` for 1080p).

</details>

<details id="gal_player_nvss_split">
<summary><code>GAL_PLAYER_NVSS_SPLIT</code>: the car's map comes back mid-drive at 1080p, "Buffer is too large" in the log (shipped: on)</summary>

The unit's decoder holds each incoming picture in a buffer of exactly
512,000 bytes. The size is fixed inside the unit's own library, and nothing
the player passes to it changes it. Now and then, at 1080p on a busy map,
the phone sends a bigger keyframe (#169: 565,144 and 683,771 bytes), the
decoder refuses it, and the car's map comes back for the rest of the drive.

A picture over 500,000 bytes goes to the decoder in as many pieces as it
needs, each cut just before the next part of the picture where it can be,
and the decoder puts them back together. On wiskiw's A4 B9 (#169) the
pieces were taken every time, with no smeared picture and no change in frame
rate, so it is on by default from v1.2.23; `0` turns it off. The beta tested
three ways round the limit, one drive each:

| Test | Lines | What it does |
|---|---|---|
| A | `GAL_PLAYER_NVSS_SPLIT=1` | big pictures in pieces |
| B | `GAL_PLAYER_NVSS_DIRECT=0` and `GAL_PLAYER_HW_HD=1` | decodes into memory, which has no 512,000-byte limit, but is slower (about 25 fps on the TT) |
| C | `GAL_PLAYER_NVSS_SURVIVE=1` | keeps the last picture and asks the phone for a new one (below) |

What to send back for A: Save logs. `stream-player.log` has `giving it N
pieces` and `all N pieces taken`, or which piece failed. Also tell us
whether the map ever showed a smeared or blocky picture for a moment.

</details>

<details id="gal_player_nvss_survive">
<summary><code>GAL_PLAYER_NVSS_SURVIVE</code>: the car's map comes back mid-drive and stays, "Buffer is too large" in the log (shipped: off, test build)</summary>

The unit's decoder takes pictures up to about 512 KiB. Now and then a phone
sends a bigger one, most often a keyframe on a busy map (wiskiw's A4, #169:
565 and 684 KB refused, 482 KB the largest taken). Until now the player then
stopped, the car's map came back for the rest of the drive, and the next
start used a smaller picture.

With `1` the player keeps the last picture on the cockpit, skips the
pictures that need the refused one, and carries on from the next keyframe.
It never switches to the car's map and back. It asks the phone for that
keyframe (`GAL_PLAYER_NVSS_ASK_IDR`):

- `focus` (default): grants the video focus again. Phones answer the
  grant with a keyframe when a session starts.
- `ui`: sends the safe area again.
- `off`: waits for the phone's own keyframe. Most phones send one every
  60 s, the TT's 80-120 s (#99), and one phone in #232 none in two minutes,
  so `off` needs a long `GAL_PLAYER_NVSS_HOLD_S` and a long frozen picture.

If no keyframe comes in `GAL_PLAYER_NVSS_HOLD_S` seconds (1-120, default 3),
or the decoder refuses three pictures in a row, it gives up as before.

What to send back: Save logs after a drive. `stream-player.log` has
`refused ... picture skipped`, `asked the phone for a keyframe` and
`decoding again; the last picture was held N ms`, and `gal_dualscreen.log`
has `event=idr.request` and the `event=stream.idr` that answered it.

</details>

<details>
<summary><code>GAL_ACK_EVERY_FRAME</code>: cockpit map lagging the centre screen (shipped: <code>auto</code>)</summary>

If the cockpit map runs a second or more behind (most with 720p), `1` makes
the player acknowledge every picture so the phone never runs ahead of the
decoder. AMDFX60's Skoda fork went from about 2 s to 34-308 ms. `auto` uses
1 on Skoda `P4526`, where two owners run it (#224), and 0 elsewhere; `1` or
`0` decides on any car.

</details>

<details>
<summary><code>GAL_PLAYER_PRIORITY_CAP</code>: centre screen black after leaving a menu (shipped: <code>auto</code>)</summary>

On a Skoda `P4526`, a busy cockpit player sometimes left the centre screen
black after leaving the green menu or the radio (#125). `12` keeps the
player below the display driver, which made it rare. `auto` uses 12 on the
trains where it was needed; `0` is off. Try 12 if your centre screen goes
black that way.

</details>

<details>
<summary><code>GAL_PLAYER_PRIORITY</code>, <code>GAL_PLAYER_NEON</code>, <code>GAL_PLAYER_REASSERT</code>, <code>GAL_PLAYER_COLOR</code>: rarely needed</summary>

- `GAL_PLAYER_PRIORITY=12`: raises the player a little if the map stutters
  when the unit is busy. Never lowers it. Not car-tested.
- `GAL_PLAYER_NEON=0`: decodes without the processor's NEON instructions, as
  up to v1.2.3 (slower). The player does this by itself after a crash; set it
  only if the map keeps dropping back to the car's own.
- `GAL_PLAYER_REASSERT=1`: if the phone's map shows for a moment and then the
  car's own map comes back while the phone is still connected (#105), the
  player switches back to the phone's picture, at most ten times a session.
  Not car-tested.
- `GAL_PLAYER_COLOR=old`: the colours as before v1.2.1 (greyer blacks), to
  compare.

</details>

## 4. Android Auto extras: turn info, music, keeping the map during a route

Use at most one of `CLUSTERMAP_KEEP_ARROWS`, `CLUSTERMAP_TURN_INFO` and
`CLUSTERMAP_MUSIC_INFO`. Each of these installs or removes a small Java
add-on, so **install again and reboot** after changing them; uninstall
removes them.

<details>
<summary><code>CLUSTERMAP_ADD_NAVIGNORE</code>: the map goes when a route starts (shipped: <code>0</code>)</summary>

Without the NavActiveIgnore patch, the cockpit drops the map as soon as the
phone starts a route ("navigation on mobile device is active"). The
installer adds it by itself on most supported trains; `update_result.txt`
says whether it did. `1` adds it on the others, with a backup, and uninstall
removes it. It edits the script that starts the centre screen, so check
that SSH works first.

**VW `K3342` with an iPhone: leave it at 0.** With it loaded, CarPlay stops
connecting there (#62, #106, #111). Use `CLUSTERMAP_CARPLAY_HIDE_NAV` for
CarPlay instead.

</details>

<details>
<summary><code>CLUSTERMAP_TURN_INFO</code>: turn arrow and distance in the dials, with the map (shipped: off)</summary>

`1` sends Android Auto's turn info to the cockpit while keeping the map: the
cockpit draws its own arrow and distance beside it. Includes the music info
below. Tested on a Golf R `P4521` (arrow in the right dial, road name above
the map; a second car also shows it on the head-up display). If the cockpit
switches to its arrow view instead, press OK to go back and tell us.

</details>

<details>
<summary><code>CLUSTERMAP_TURN_TEXT</code>: when the road name shows (shipped: <code>auto</code>)</summary>

With `CLUSTERMAP_TURN_INFO=1`. `auto` sends the road name only while the
cockpit is not showing the map (Google's card already shows it there),
`always` every time, `never` arrow and distance only.

</details>

<details>
<summary><code>CLUSTERMAP_MUSIC_INFO</code>: track info on the media screen (shipped: off)</summary>

`1` shows the track playing (title, artist, cover) on the cockpit's media
screen, with the map. With CarPlay it shows title, artist and album instead
of "Apple CarPlay". Sends no turn data, so the map stays up on a route. On
VW, SEAT and Skoda trains and VW `K3342`; `update_result.txt` says whether it
was added.

</details>

<details>
<summary><code>CLUSTERMAP_CARPLAY_COVER</code>: album cover with CarPlay (shipped: off)</summary>

`1` adds the album cover when the music comes from CarPlay, a few seconds after
the title. Needs the CarPlay map and `CLUSTERMAP_MUSIC_INFO=1` (or
`CLUSTERMAP_TURN_INFO=1`). Tested on one SEAT `P4709`. `update_result.txt` says
whether it was added. How it works: [CarPlay map](CarPlay.md#cover-art).

</details>

<details>
<summary><code>CLUSTERMAP_KEEP_ARROWS</code>: the full turn-arrows jar (shipped: <code>0</code>)</summary>

`1` keeps the original turn-arrows jar with the map (map, arrows and music
together). Works on SEAT. **Leave it at 0 on VW**: the map has gone blank
when a route starts, and a Golf cockpit switched to its own arrow view and
stayed there. `CLUSTERMAP_TURN_INFO` is the safer way to get arrows.

</details>

<details>
<summary><code>CLUSTERMAP_AU37X_COVER</code>: cover art on the Audi A3 8V (shipped: off)</summary>

Audi A3 8V `P5089` only: `1` shows Android Auto's cover art, title, artist,
album and playback time on the cockpit's media tab. By kashavsehra (#195),
car-tested on his A3. Added only on the exact interface build it was made
for. Track text is sent immediately; a complete cover image is attached as
soon as it is available, and later artwork updates are still accepted.

</details>

<details>
<summary><code>CLUSTERMAP_VC_VIEW_SYNC</code>: follow the Virtual Cockpit View button (shipped: off)</summary>

Audi A3 8V `P5089`, and as a test the Audi TT 8S `P5098` (#99: every class
and method the detector uses is the same code there; not car-tested on a TT
yet): `1` enables the optional Java detector for Classic, Large and Sport view
changes. It adds one option to `lsd.sh`'s Java line (a copy of the file is
kept), the same edit as on the A3; uninstall takes it out. It writes the active view to `/tmp/gal_view`,
which the hook uses to select per-view insets. It can be enabled without
`CLUSTERMAP_AU37X_COVER`, or alongside it; install again after changing.
Requires per-view insets to be configured for different inset values to take
effect. The cover-art and view-sync modules are separate jars with separate
settings; they share one listener bootstrap so enabling both cannot shadow
one module with the other.

</details>

## 5. CarPlay map

CarPlay ignores the Android Auto DPI. **Install again, then plug the iPhone
in again** after changing any of these.

<details>
<summary><code>CLUSTERMAP_CARPLAY_SCALE</code>: smaller text and icons, more map (shipped: 100)</summary>

The iPhone sizes its text and icons from the screen's size in millimetres;
this declares it larger. Above 100: smaller text and icons, more map. Below
100: larger. 70 to 200; try 130, then 160. The picture stays the window's
own size, so it costs nothing. Try it first, but it may do nothing: on a
SEAT `P4709` with Google Maps, declaring 300 mm (what 150 does) left the card
and the text exactly the same size. Then use
`CLUSTERMAP_CARPLAY_FRAME_SCALE`.

</details>

<details>
<summary><code>CLUSTERMAP_CARPLAY_FRAME_SCALE</code>: the older way to fit more (shipped: off; SEAT P4709: 130)</summary>

The iPhone draws a larger picture and the player shrinks it into the window,
100 to 200. Replaces `CLUSTERMAP_CARPLAY_SCALE` when set. **It costs
decoding time**: on a SEAT 1010×376 window, 160 made the iPhone send 1616×600,
the player fell behind, and the map jumped every few seconds (Discussion
#193). Keep it low: 130 (1312×488) on a SEAT `P4709` made everything about a
quarter smaller at the same 18 to 19 pictures a second, parked; once the
player fell up to a second behind, twice in two minutes, and caught up.

On a SEAT `P4709` with the 1010×376 window the installer uses 130 and the
insets below by itself, as long as `CLUSTERMAP_CARPLAY_SCALE`, `_FRAME_SCALE`
and `_INSETS` are all unset. `CLUSTERMAP_CARPLAY_FRAME_SCALE=100` turns that
off.

</details>

<details>
<summary><code>CLUSTERMAP_CARPLAY_INSETS</code>: keeping CarPlay's card and arrival line clear (shipped: off; SEAT P4709: 123,161,290,291)</summary>

Top, bottom, left, right, like `GAL_SECONDARY_INSETS`, but for CarPlay only,
and each may go above 127. Unset, CarPlay uses `GAL_SECONDARY_INSETS`. If the
arrival time is cut off at the bottom, raise the second number in small
steps. Too large and the iPhone drops the arrival line altogether. Example
from an A6: `40,80,140,127` (#200).

On a SEAT `P4709`, a safe area of 360×322 at 476,52 in the 1312×488 picture of
`CLUSTERMAP_CARPLAY_FRAME_SCALE=130` keeps Google Maps' card and arrival line
clear in all three cockpit views. `123,161,290,291` gives that area (within a
pixel). It was set by hand there, not through these two settings. 314 high
instead of 322, the arrival line was gone.

These numbers count in Android Auto's 800×480 picture, margins included,
and are then scaled to CarPlay's. On a wide, short cockpit the margins take
a big bite: on a Q7 K0730 (1440×454) a top inset under 114 comes out as 0
(#290). `CLUSTERMAP_CARPLAY_INSETS_PX` takes the same four numbers in
pixels of CarPlay's own picture, used as they are, and wins when both are
set. The install log prints the picture's size ("CarPlay map: installed,
1440x454").

On the [settings page](SettingsPage.md) each side has its own row (**CarPlay:
size and position**), in cockpit pixels: the page writes
`CLUSTERMAP_CARPLAY_INSETS_PX`. The four rows are stored as
`CLUSTERMAP_CARPLAY_TOP`, `CLUSTERMAP_CARPLAY_BOTTOM`,
`CLUSTERMAP_CARPLAY_LEFT` and `CLUSTERMAP_CARPLAY_RIGHT`; they only mirror
it, so on the card change `CLUSTERMAP_CARPLAY_INSETS_PX`.

</details>

<details>
<summary><code>CLUSTERMAP_CARPLAY_VIEW</code>, <code>_CARD_POSITION</code>, <code>_SPEEDLIMIT</code>, <code>_COMPASS</code>, <code>_ETA</code>: what CarPlay shows</summary>

- `VIEW`: `full` (map and card), `map` (map only) or `card` (card only).
- `CARD_POSITION`: `left`, `right` or `top`, or `iphone` to let the iPhone
  decide. The turn arrow is inside the card, so it moves with it. On SEAT
  the installer uses `top`, which keeps the car centred during a route
  (#19).
- `SPEEDLIMIT`, `COMPASS`, `ETA`: `yes` or `no`.

Unset, the iPhone decides.

Each of the five also takes `iphone`: the iPhone decides, the same as leaving
the line out.

</details>

<details>
<summary><code>CLUSTERMAP_CARPLAY_RECENTER</code>: a CarPlay map that stays off-centre (shipped: off)</summary>

`1` sends the iPhone a second view and then the first again, a second after
the CarPlay map appears on the cockpit. On the MHI2Q units that centres a
map that stayed off-centre since connecting (progist1,
kamgurgul/mib2q-carplay#100). It does not cover a shift later in the drive.
Not car-tested on these units yet (#290); the log shows `gen2 recenter`
lines. Install again after changing it.

</details>

<details>
<summary><code>CLUSTERMAP_CARPLAY_HIDE_NAV</code>: the CarPlay map goes when a route starts (shipped: auto per car)</summary>

If the cockpit leaves the CarPlay map when the iPhone starts a route, `1`
stops the car being told the iPhone is navigating. The car's own navigation
is then not stopped by an iPhone route either. Car-tested on a VW `K3342`
(#111). On by itself on VW Discover Pro 8 in (`VWG11`) and some Audi A6/A7
trains; `0` turns it off there. Reboot after installing.

</details>

<details>
<summary><code>CLUSTERMAP_CARPLAY_ZOOM</code>: zoom factor hint (shipped: off)</summary>

Tells the iPhone the cockpit's zoom factor, 50 to 200 (another project's
SEAT port sends 70). Below 100 may show more map; what changes is up to
iOS and the app. Not car-tested here.

</details>

<details>
<summary><code>CLUSTERMAP_CARPLAY_TRIAL</code>: CarPlay on an untested library (shipped: off)</summary>

Lets the CarPlay map install on a `libairplay.so` build it isn't accepted on
yet, given as its size in bytes. Use it only when asked in an issue, as a
test you can undo: on an Audi `K3346` one build gave a black centre screen.
`update_result.txt` says when the CarPlay map was not installed and which
library you have. See [CarPlay](CarPlay.md).

</details>

## 6. Audi A6/A7 C7.5 CarPlay extras

These patch the centre screen's navigation, so they go on only on the exact
interface build they were made for. Reboot after installing.

<details>
<summary><code>CLUSTERMAP_CARPLAY_WHEEL_ZOOM</code>: the steering-wheel roller zooms CarPlay (shipped: <code>auto</code>)</summary>

A6/A7 C7.5 `K3663` and the Chinese `K1006_2`: the roller zooms the CarPlay
map on the cockpit, as it zooms the car's own map. `reverse` if it zooms
the wrong way round, `0` to leave the roller to the car's map. Zooming in
not working on some cars is being looked at (#171).

**US A6/A7 `K3341` and `P3237`:** checked against those interface builds,
but not car-tested yet, so it goes on only when you ask: `1` (or `reverse`).
`update_result.txt` says so. The same jar brings the wheel keys, TEL key and
media title (green menu `ClusterMapWheelKeys`, `ClusterMapTelKey`,
`ClusterMapMediaText`); on these trains, try the wheel keys' log mode first
(`CLUSTERMAP_WHEEL_KEYS=log`).

</details>

<details>
<summary><code>CLUSTERMAP_CARPLAY_WHEEL_ZOOM_ID</code>: roller id (Chinese A6/A7, shipped: 82137)</summary>

Chinese A6/A7 C7.5 (`K1006_2`) only. Change it only if
`carplay/clustermap-wheelzoom.log` in Save logs shows the roller with
another id.

</details>

<details>
<summary><code>CLUSTERMAP_CARPLAY_GFX_KEEP</code>: put the cockpit's nav tab in map view (shipped: off)</summary>

`K3663` only: while the CarPlay map is up, the cockpit's nav tab is put in
map view (from compass or the route map) and put back afterwards. By
coffee-coco (#170), car-tested on one RS7.

</details>

<details>
<summary><code>GAL_NAV_RGD_STATE</code>, <code>CLUSTERMAP_RGD_PATH</code>, <code>CLUSTERMAP_RGD_SIDESTREETS</code>: Android Auto turn arrows on the HUD (shipped: off)</summary>

`GAL_NAV_RGD_STATE=1` shows the phone's next turn on the factory HUD and in
the cockpit, with the distance and the bar counting down (#215). Install
again and reboot. The other two are for testing when asked: `_PATH=direct`
writes to the HUD directly, `_SIDESTREETS=0` leaves out the side streets.

</details>

The settings below come with the wheel zoom above, for `K3663`. Each has its
own green menu screen that switches it without a reboot; a change in the file
needs an install.

<a id="wheel-keys"></a>
<details>
<summary><code>CLUSTERMAP_WHEEL_KEYS</code>, <code>_NEXT</code>, <code>_PREV</code>, <code>_DOUBLE_NEXT</code>, <code>_DOUBLE_PREV</code>: wheel buttons as next / previous song (shipped: <code>auto</code>)</summary>

`remap`: the voice button is next song (hold: fast forward), the nav-info
button is previous (hold: rewind). `log` leaves the buttons as stock and
writes their numbers to a log. `0` is stock. `auto` is `remap` on `K3663`.

- `_NEXT` (140001) and `_PREV` (40961): which buttons, by number; `0` leaves
  that one stock.
- `_DOUBLE_NEXT` and `_DOUBLE_PREV` (both `1`): a double tap does the
  button's own job (Siri; repeat the last announcement).

Confirmed with CarPlay on three cars (#171, #254, #258). Android Auto is
untested.

</details>

<a id="media-text"></a>
<details>
<summary><code>CLUSTERMAP_MEDIA_TEXT_TAB</code>, <code>_ROWS</code>, <code>_HEADER</code>: song title on the cockpit's media screen (shipped: <code>auto</code>)</summary>

While CarPlay or Android Auto plays: `_TAB` puts the title in the orange
Media tab, `_ROWS` drops "Track:", "Artist:" and "Album:", `_HEADER` hides
the "Apple CarPlay" line. `auto` is on for `K3663`; `0` is stock.

</details>

<details>
<summary><code>CLUSTERMAP_MEDIA_TEXT_FORMAT</code>, <code>_RADIO</code>, <code>_SCROLL</code>, <code>_STEP</code>, <code>_WIDTH</code>, <code>_ICON</code>, <code>_CASE</code>: how the tab's text looks</summary>

| Setting | Values | Default |
|---|---|---|
| `_FORMAT` | `title`, or `artist_title` for "Artist - Title" | `title` |
| `_RADIO` | `1`: the radio tab shows "Station: Artist - Title" when the station sends it | `0` |
| `_SCROLL` | `0` never, `once` per new text, `loop` | `0` |
| `_STEP` | scroll by `char` or `word` | `char` |
| `_WIDTH` | characters the tab holds, 8 to 80; says when scrolling stops | `24` |
| `_ICON` | `118` media, `91` player, `106` music file, `0` none | `118` |
| `_CASE` | `1`: names sent all in capitals show in title case | `1` |

The last five apply to `artist_title` and the radio tab, except `_ICON`,
which is for `artist_title` only.

</details>

<a id="carplay-calls"></a>
<details>
<summary><code>CLUSTERMAP_CALL_LOG</code>, <code>CLUSTERMAP_MEDIA_TEXT_CALL</code>, <code>CLUSTERMAP_AUDIO_FIX</code>: CarPlay calls (shipped: off)</summary>

`CLUSTERMAP_CALL_LOG=1` follows CarPlay's call state. With the wheel keys on,
the voice button then answers and hangs up, and the nav-info button refuses
or hangs up. The other two need it on:

- `CLUSTERMAP_MEDIA_TEXT_CALL=1`: caller, number and call time on the cockpit.
- `CLUSTERMAP_AUDIO_FIX=1`: puts CarPlay's music back on the speakers when a
  call leaves it silent.

Switching it off counts after a reboot. The log keeps only the last three
digits of a number, and no names.

</details>

<a id="tel-key"></a>
<details>
<summary><code>CLUSTERMAP_TEL_KEY</code>, <code>_LED</code>, <code>_PLAY</code>: the TEL button opens CarPlay / Android Auto (shipped: <code>auto</code>)</summary>

`smartphone`: TEL opens the phone's screen instead of the "phone is in
CarPlay mode" note. `log` only records button presses, `0` is stock. `auto`
is `smartphone` on `K3663`.

- `_LED`: `any` (default) lights TEL whenever the phone's screen is up, `1`
  only when TEL opened it, `0` leaves the lights as stock.
- `_PLAY=1`: TEL also starts CarPlay's music. Needs `CLUSTERMAP_CALL_LOG=1`.

</details>

<a id="car-key"></a>
<details>
<summary><code>CLUSTERMAP_CAR_KEY</code>, <code>_HOLD_MS</code>, <code>_POPUP</code>, <code>_FLASH</code>: hold CAR to raise / lower the car (shipped: off)</summary>

For air suspension. `lift`: holding CAR presses the Car menu's raise / lower
button, only while the car offers it; the suspension keeps its own limits. A
short press is stock. `log` only records. `_HOLD_MS` is how long to hold (1500), `_POPUP`
the banner and `_FLASH` the flashing CAR light (both on with `lift`). Tested
on one A7.

</details>

<a id="heater-key"></a>
<details>
<summary><code>CLUSTERMAP_HEATER_KEY</code>, <code>_HOLD_MS</code>, <code>_POPUP</code>: hold RADIO for the auxiliary heater (shipped: off)</summary>

`toggle`: holding RADIO switches the heater on or off, as the joker button
would; its run time is the one set in the Car menu. A short press is stock.
`log` only records. `_HOLD_MS` is how long to hold (1500), `_POPUP` the banner (on). Tested
on one A7.

</details>

## 7. Logs

<details>
<summary><code>GAL_DUALSCREEN_DEBUG</code>, <code>GAL_FIX_STREAM_TIMING</code>, <code>GAL_PLAYER_STATS</code>, <code>GAL_HOOK_LOG_MAX_MB</code>: full trace</summary>

Shipped 0, 0, 0 and 1. For a bug report when asked: set 1, 1, 1 and 10,
then install again. The logs live in the unit's memory and are lost at
reboot: take green menu > `ClusterMap` > **Save logs** before switching
off. Read them before posting: the system log can contain phone names and
Bluetooth addresses.

</details>

## 8. Porting and developer settings

<details>
<summary><code>GAL_PROFILE_TRIAL</code>: a firmware without a built-in profile</summary>

A line we give you in an issue when your firmware's Android Auto program
isn't recognised yet. Paste it exactly, starting at the beginning of the
line with no `#`. See [Development](Development.md#adding-a-firmware).

</details>

<details>
<summary><code>GAL_FOCUS_WAIT_KOMBI</code>: a car without the cockpit map window (shipped: on, line off)</summary>

The map is held back until the cockpit's own map window (33) is up. An Audi
TT 8S has no window 33, so the log stays at
`event=focus.hold_wait reason=kombi_not_ready` and nothing shows (#99).
`0` skips the wait. Leave it off on any other car.

</details>

<details>
<summary><code>GAL_VC_LAYOUTS</code>: the map in more than one context (shipped: off)</summary>

For a car whose own map is in more than one context. Entries are separated
by `/`, each `context:windows to show:windows to put back`. The player, the
hook and the uninstaller all read it. On an Audi TT 8S (`P5098`, #99) the
map goes on the MMI's NAV screen, which is the cockpit:

```
GAL_VC_CONTEXT=10
GAL_VC_LAYOUTS=10:16,3:16,19/89:20,16,3:20,16,19
GAL_FOCUS_WAIT_KOMBI=0
```

10 is NAV, 89 is NAV with an Audi route (window 20, the Audi turn arrow,
stays).

</details>

<details>
<summary>Section 9 of the file: leave as shipped</summary>

`CLUSTERMAP_PICTURE`, `CLUSTERMAP_PICTURE_FITS` and `CLUSTERMAP_HAS` are only
in the file on the unit: the installer writes them for the
[settings page](SettingsPage.md) at each install.

The last section of `gal_dualscreen.conf` wires the hook and player
together: display ids and contexts, the stream size the installer writes
itself, the Android Auto protocol version, and test switches. Changing them
can leave the cockpit blank. `GAL_VC_CONTEXT` is the one owners have needed:
70 on VW, SEAT and Skoda; the installer sets the right one on Audi by itself.
See [Development](Development.md).

</details>
