# Features

What has been asked for, and where each request stands. Before asking for a
feature, find it here; link to its line (each one has its own link) instead
of opening a new request.

- [Available](#available): in a release. Most are off until you switch them on.
- [On the to-do list](#on-the-to-do-list): wanted and planned, no date.
- [Being looked at](#being-looked-at): asked recently, not decided yet.
- [Not possible](#not-possible): the phone or the car doesn't provide it, so
  no change here can add it.
- [Not planned](#not-planned): ~~struck through~~. Outside what this
  project does (the phone's map on the cockpit). If one is picked up later,
  it moves to the to-do list.

Car support is a separate question: see
[Is my car supported?](FAQ.md#supported). Settings are explained on the
[Settings](Settings.md) page.

## Available

| Feature | Cars | How | Issues |
|---|---|---|---|
| <a id="aa-map"></a>Android Auto map on the cockpit | Supported trains | On by itself | |
| <a id="carplay-map"></a>CarPlay map on the cockpit | [CarPlay cars](FAQ.md#carplay-cars) | On by itself where the iPhone library is known | |
| <a id="map-off"></a>Cockpit map off/on without uninstalling | All | Green menu `ClusterMapAndroidAuto` > Android Auto map OFF / ON, or `GAL_DUALSCREEN_ENABLE=0` | #101 |
| <a id="carplay-recenter"></a>CarPlay map recentred after it appears (test, not car-tested here) | CarPlay cars | `CLUSTERMAP_CARPLAY_RECENTER=1` | #290 |
| <a id="carplay-off"></a>CarPlay stays stock (for a wireless adapter) | All | `CLUSTERMAP_CARPLAY=0` | #196, #207 |
| <a id="keep-map-on-route"></a>The map stays when a route starts | Most trains by itself | `CLUSTERMAP_ADD_NAVIGNORE=1` elsewhere | [FAQ](FAQ.md#map-goes-on-route) |
| <a id="day-night"></a>Day/night following the headlights, or forced | All (Waze stays dark) | `GAL_SECONDARY_UI_THEME`, green menu `ClusterMapAndroidAuto` | #16 |
| <a id="music-vw"></a>Track info on the cockpit's media page | VW, SEAT, Skoda, VW `K3342` | `CLUSTERMAP_MUSIC_INFO=1` | #18, #62 |
| <a id="carplay-cover"></a><a id="todo-carplay-cover"></a>CarPlay album cover on the cockpit's media page | VW, SEAT, Skoda, VW `K3342` with the CarPlay map; car-tested on one SEAT `P4709` | `CLUSTERMAP_CARPLAY_COVER=1` with `CLUSTERMAP_MUSIC_INFO=1` | #19, #162 |
| <a id="music-a3"></a>Android Auto cover art and track info | Audi A3 8V `P5089` | `CLUSTERMAP_AU37X_COVER=1` | #195 |
| <a id="turn-info"></a>Android Auto turn arrow, distance and road name in the dials (and on a factory HUD) | VW, SEAT, Skoda | `CLUSTERMAP_TURN_INFO=1` | #119, discussion #197 |
| <a id="waze-roundabout"></a>Waze roundabouts drawn from the exit number (no U-turn) | VW, SEAT, Skoda with turn info | Since v1.2.14, by itself | #216 |
| <a id="arrows-only"></a>Turn arrows only, without the map | Trains where the arrows jar fits | Green menu: switch to turn-by-turn arrows | #3 |
| <a id="sharper-map"></a>Sharper map (whole frame, 720p, 1080p) | Larger cockpits | `CLUSTERMAP_FULL_FRAME`, `CLUSTERMAP_720P`, `CLUSTERMAP_1080P` | [FAQ](FAQ.md#hd-decoder) |
| <a id="hw-decoder"></a>Hardware video decoder | On by itself on `P4521`, `K4525`, A3 8V; others after the check | Green menu `ClusterMapAndroidAuto` | #125 |
| <a id="carplay-scale"></a>Smaller CarPlay text, more map | CarPlay cars | `CLUSTERMAP_CARPLAY_SCALE=130` | #146, discussion #193 |
| <a id="carplay-switch"></a><a id="todo-carplay-switch"></a>Switch the CarPlay map off and on in the green menu (CarPlay itself stays) | All with the CarPlay map | `ClusterMapCarPlay` > 1 ON / 2 OFF, or the [settings page](SettingsPage.md): installs again, then reboot. Same as `CLUSTERMAP_CARPLAY=0` | #225 |
| <a id="carplay-zoom"></a>Steering-wheel zoom of the CarPlay map | Audi A6/A7 C7.5 `K3663`, China `K1006` / `K1006_2`, Skoda `P4526` (Virtual Cockpit); trial on US `K3341`, `P3237` | On by itself; `CLUSTERMAP_CARPLAY_WHEEL_ZOOM=1` on `K3341`. Both directions again since v1.2.14 | #156, #171, #128 |
| <a id="wheel-keys"></a>Steering-wheel buttons as next / previous song (CarPlay) | Audi A6/A7 C7.5 `K3663`; US `K3341`, `P3237` with `CLUSTERMAP_CARPLAY_WHEEL_ZOOM=1` (not car-tested) | On by default on `K3663` since v1.2.17 (shipped as `auto`; `0` or the green menu turns it off). Switch: green menu `ClusterMapWheelKeys` > 2, or `CLUSTERMAP_WHEEL_KEYS=remap`. Voice button = next (hold: fast-forward), nav-info button = previous (hold: rewind), double tap = the button's own job | #171 |
| <a id="media-tab"></a>Song title in the cockpit's Media tab, rows without "Track:/Artist:/Album:" (CarPlay) | Audi A6/A7 C7.5 `K3663`; US `K3341`, `P3237` with `CLUSTERMAP_CARPLAY_WHEEL_ZOOM=1` (not car-tested) | On by default on `K3663` since v1.2.17 (shipped as `auto`; `0` or the green menu turns it off). Switch: green menu `ClusterMapMediaText` > 2 (all), or each on its own; `CLUSTERMAP_MEDIA_TEXT_TAB=1`, `_ROWS=1`. Also hides the "Apple CarPlay" line (> 8, `CLUSTERMAP_MEDIA_TEXT_HEADER=1`). "Artist - Title" in the tab instead of the title alone: > 10 (switches the tab on too), `CLUSTERMAP_MEDIA_TEXT_FORMAT=artist_title` with `_TAB=1` (car-tested on `K3663` MU1425; the default stays `title`, the title alone) | #171 |
| <a id="radio-tab"></a>Radio's artist and title in the cockpit's radio tab ("Station: Artist - Title", FM RadioText+ and DAB DL+), scrolled when long if you want | Audi A6/A7 C7.5 `K3663` | Off until you switch it on (car-tested on `K3663` MU1425, FM): green menu `ClusterMapMediaText` > 12, or `CLUSTERMAP_MEDIA_TEXT_RADIO=1`. Long texts (this and the media tab's "Artist - Title") don't scroll by default: the cockpit cuts them with "...", as stock. Scrolling: > 14 to 16 (`CLUSTERMAP_MEDIA_TEXT_SCROLL=0\|once\|loop`, default `0`); the cockpit adds "..." while more follows; when it stops: > 17 / 18 (`CLUSTERMAP_MEDIA_TEXT_WIDTH`, default 24); a word at a time: > 19 (`CLUSTERMAP_MEDIA_TEXT_STEP=word`). Media tab icon with "Artist - Title": > 21 (`CLUSTERMAP_MEDIA_TEXT_ICON`, default 118, the cockpit's media sign; car-tested on `K3663`). All-capitals station names, artists and titles in title case ("THE WAR ON DRUGS" -> "The War on Drugs"): on with these two texts, > 22 / 23 (`CLUSTERMAP_MEDIA_TEXT_CASE`) | |
| <a id="tel-key"></a>Console TEL button opens CarPlay / Android Auto, with the TEL light | Audi A6/A7 C7.5 `K3663`; US `K3341`, `P3237` with `CLUSTERMAP_CARPLAY_WHEEL_ZOOM=1` (not car-tested) | On by default on `K3663` since v1.2.17 (shipped as `auto`; `0` or the green menu turns it off). Switch: green menu `ClusterMapTelKey` > 6 (all), or `CLUSTERMAP_TEL_KEY=smartphone` | #171, discussion #234 |
| <a id="carplay-calls"></a>CarPlay calls: voice button answers / hangs up, nav-info refuses a ringing call; caller, number and call time on the cockpit | Audi A6/A7 C7.5 `K3663` | Off until you switch it on: green menu `ClusterMapCalls` > 2, or `CLUSTERMAP_CALL_LOG=1` (with the wheel keys on). Caller on the cockpit: `ClusterMapCalls` > 4, or `CLUSTERMAP_MEDIA_TEXT_CALL=1` | #171 |
| <a id="carplay-audio"></a>CarPlay music back on the speakers when a call leaves it silent; TEL starts CarPlay's music | Audi A6/A7 C7.5 `K3663` | Off until you switch it on (both need CarPlay calls on): green menu `ClusterMapCalls` > 6, or `CLUSTERMAP_AUDIO_FIX=1`; `ClusterMapTelKey` > 8, or `CLUSTERMAP_TEL_KEY_PLAY=1` | #171 |
| <a id="car-key"></a>Hold the console CAR button to raise / lower the car (air suspension lift mode), with a banner on the MMI and the CAR light flashing while the car moves | Audi A6/A7 C7.5 `K3663` with air suspension | Off until you switch it on: green menu `ClusterMapCarKey` > 2, or `CLUSTERMAP_CAR_KEY=lift`. A short press opens the Car menu as before | #171 |
| <a id="heater-key"></a>Hold the console RADIO button to switch the auxiliary heater on / off, with a banner on the MMI | Audi A6/A7 C7.5 `K3663` with the auxiliary heater | Off until you switch it on: green menu `ClusterMapHeaterKey` > 2, or `CLUSTERMAP_HEATER_KEY=toggle`. A short press is RADIO as before | #171 |
| <a id="softkey-dpad"></a>Four soft keys around the rotary knob move focus in Android Auto / CarPlay (each corner sends both directions) | Audi A6/A7 C7.5 `K3341`; A3 8V `P5089` in test | Off until you switch it on: `CLUSTERMAP_SOFTKEY_DPAD=1`. Top-left = left then up, top-right = right then up, bottom-left = left then down, bottom-right = right then down | |
| <a id="view-insets"></a>Different insets per cockpit view | Cars with several views (A3 8V, SEAT large dials) | `GAL_SECONDARY_LARGE_INSETS`, `_SPORT_INSETS`, green menu `ClusterMapAndroidAuto` 15-17 | #183, #211 |
| <a id="settings-page"></a>Change the settings on the car's own screen (test) | VW, Skoda, SEAT, Audi: [the list](SettingsPage.md#which-cars), three car-tested | Off: green menu `ClusterMapSupport` > 7, then reboot. [How](SettingsPage.md) | |
| <a id="primary-dpi"></a>Centre-screen size for Android Auto | All | `GAL_PRIMARY_DPI` | #71 |
| <a id="vc-layouts"></a>Android Auto map on the Audi TT Virtual Cockpit (NAV screen) | Audi TT 8S `P5098`, one car so far | Off: `GAL_VC_LAYOUTS` and [its settings](Settings.md) | #99 |
| <a id="touchpad-cursor"></a><a id="look-touchpad"></a>MMI touchpad as a cursor in Android Auto: swipe to move it, tap to click, hold and move to drag, an edge tap moves the focus | Cars with an MMI touchpad; car-tested on Audi A6/A7 C7.5 `K3663` (the newer Audi interface, A4/A5/Q5/Q7, A3, Q2: car-tested on an A3/RS3 8V `P5089` only, [notes](research/touchpad_newer_interface.md)) | Off until you switch it on: green menu `ClusterMapTouchpad` > 1, then reboot, or `CLUSTERMAP_AA_TOUCH_CURSOR=1`; speed, edge taps, drag and the cursor's look on the same screen ([settings](Settings.md#touchpad-cursor-settings)) | #107, after PR #334 |
| <a id="yield"></a>Another app can borrow the cockpit map window while Android Auto runs | All with the focus controller | Off unless another app creates `/tmp/clustermap.yield`: [how](Development.md#yield-file) | |

## On the to-do list

| Feature | Cars | Notes | Issues |
|---|---|---|---|
| <a id="todo-audi-music"></a>Android Auto track info on the Audi cockpit | Audi | Next for the music add-on | #182 |
| <a id="todo-map-switch"></a>Switch between the phone's map and the car's map without the green menu (steering wheel or car menu) | All | The buttons differ per car; the green-menu switch came first | #183, #23, discussion #153, discussion #166 |
| <a id="todo-key-shortcuts"></a>Button shortcuts, each an opt-in green-menu switch: Audi INAV opens Android Auto / CarPlay; long press on Audi * (favourite); VW long press on View (the owner picks: swap the cockpit map, or bring the phone screen to the front) | Audi A6/A7 C7.5 `K3663` (INAV, *), VW `P4521` (View) | INAV and * from Lukasz (sledziu1); VW needs a logging build first | #183 |
| <a id="todo-follow-view"></a>Follow the cockpit's own view button for the per-view insets | A3 8V `P5089`: opt-in since v1.2.21 (`CLUSTERMAP_VC_VIEW_SYNC=1`, kashavsehra); other cars | Other cars being worked out | #183, #205, #253 |
| <a id="todo-k3342-carplay-track"></a>CarPlay track info that refreshes by itself | VW `K3342` | The title changes only when you go back into the media page | #62 |
| <a id="todo-k3342-music"></a>Android Auto track title with the turn-info build | VW `K3342` | Cover shows, title missing on one car | #65 |
| <a id="todo-carplay-hud"></a>CarPlay turn arrows on the factory HUD and in the dials | VW, Audi | Leads in PR #180 | #179 |
| <a id="todo-vw-wheel-zoom"></a>Steering-wheel roller zooms the CarPlay map | VW, SEAT, Skoda trains other than `P4526` | Done for Skoda `P4526` ([CarPlay](CarPlay.md#steering-wheel-zoom-vw-navigation)); other trains need their `lsd.jxe` checked (`tests/vwwheelzoom_check.sh`) and an iPhone owner to test | #19, discussion #186, discussion #193 |
| <a id="todo-audi-carplay-cover"></a>CarPlay cover art on the Audi cockpit | Audi | The iPhone sends the cover to the car ([how](CarPlay.md#cover-art)); the Audi cockpit's media page needs its own way in | #162 |
| <a id="todo-carplay-views"></a>CarPlay insets per cockpit view, like the Android Auto ones | All with the CarPlay map | Idea from SEAT `P4709` comparisons | discussion #241 |

## Being looked at

Asked recently; the answer is in the issue when there is one.

| Request | Issues |
|---|---|
| <a id="look-aa-audi-hud"></a>Android Auto turn arrows on the Audi A6/A7 factory HUD and cluster | #215 |
| <a id="look-roundabout-no-map"></a>Wrong roundabout arrows on a cockpit without map view (Google Maps) | discussion #221 |
| <a id="look-roller-presets"></a>Steering-wheel roller to step through map presets | #205 |
| <a id="look-hud-next"></a>Next manoeuvre on the VW HUD before the last 200 m | discussion #229 |
| <a id="look-hud-graphics"></a>Branching and side-street pictures on the VW HUD, as the car's own navigation draws them | #251 |
| <a id="look-carplay-view-areas"></a>CarPlay map fitted to each cockpit view (Classic, Large, Sport) without restarting CarPlay: the iPhone switches between view areas when told which are next to each other (`adjacentViewAreas`, car-verified in 1mikew/mst2-altscreen-carplay and kamgurgul/mib2q-carplay) | #183, #211 |
| <a id="look-turn-card"></a><a id="np-turn-card"></a>Hiding the app's own turn card on the cockpit map (a newer Android Auto has a setting for it; testing whether this unit can ask for it) | #219, #224, #235 |
| <a id="look-guidance-extras"></a><a id="no-guidance-extras"></a>Lanes, arrival time and remaining distance in the car's own guidance (newer Android Auto sends them; other projects show them on MST2) | #119, #227 |

## Not possible

The cockpit shows the picture the phone draws for a second screen. These
depend on the phone, the app or the car, not on this project.

| Request | Why | Issues |
|---|---|---|
| <a id="np-speed-limit"></a>Speed limit from Google Maps or Waze | Android Auto doesn't send it to the car. The cockpit's own sign comes from the car's camera (VCDS coding) | #32, #132, #159 |
| <a id="np-alerts"></a>Speed cameras, police, hazards, traffic bubbles | The apps leave them out of the 800×480 cockpit picture; with a bigger picture Waze and Yanosik showed speed cameras on one car (#154), at the cost of decoding time and smaller text | #57, #98, #133, discussion #199, discussion #202 |
| <a id="np-waze-day"></a>Waze in day colours on the cockpit | Waze before 5.28 always draws it dark. Waze 5.28 (beta) switches with the headlights on one VW so far: update Waze | #129, #20, discussion #199, #239 |
| <a id="np-aa-zoom"></a>Zooming the Android Auto map | Android Auto has no zoom for the cockpit map | #63, #96, #116, #136 |
| <a id="np-layers"></a>Satellite view, Google Maps' arrival time, Waze's second manoeuvre on the cockpit | The app chooses what the cockpit picture contains | #63, #154, #175, discussion #202 |
| <a id="np-other-apps"></a>A map from Yanosik, Mapy.com, 2GIS, Yandex Navi | These apps send only their icon | #120, #167, #185 |
| <a id="np-two-apps"></a>One app on the cockpit and another on the centre screen | Android Auto gives the cockpit to the navigation app in front | #107, #116 |
| <a id="np-carplay-home"></a>CarPlay or Android Auto home screen or video on the cockpit | Only the map picture is sent there | discussion #135, #76 |
| <a id="np-street-label"></a>Hiding the Audi cockpit's own street-name label | Drawn by the cockpit over the map window; no way found so far | #126, #178 |
| <a id="np-left-dial"></a>Choosing what the left dial shows (song, arrival time) | Chosen by the cockpit's own menu | #45, #44 |
| <a id="np-lvds-box"></a>The map with an LVDS CarPlay box (AUTOABC) or a Carlinkit T-box | The head unit has no phone session | #55, discussion #172 |

## Not planned

| Request | Notes | Issues |
|---|---|---|
| <a id="no-data-bar"></a>~~Speed, oil temperature or other car data drawn over the map~~ | | #187 |
| <a id="no-rear-camera"></a>~~Rear camera or drive modes on the cockpit~~ | The camera is a hardware video layer on the centre screen | #147 |
| <a id="no-waze-splits"></a>~~Keep left/right at motorway splits on the VW HUD with Waze~~ | Waze can send "straight" with no side at a split; exits already show their side ([why](FAQ.md#waze)) | #216 |
| <a id="no-car-model"></a>~~3D car model, cockpit colours, other Audi coding~~ | See [Toprr's database](https://github.com/Toprr/audi-a6-a7-c7-mib2-high-diy-info-database-carplay-cockpit-overlay-vehicle-data-3d-car-model-kzb-mods) | #210 |
| <a id="no-analogue-arrows"></a>~~CarPlay arrows on the small display between analogue dials~~ | No map window there; see chrzanowy/mhi2-aid-carplay | #46 |
| <a id="no-overview"></a>~~Centre screen leaving route overview when the cockpit leaves map view~~ | Reopens with a Save logs from a current release | #48 |
| <a id="no-other-platforms"></a>~~MIB2 Standard, Delphi, TechniSat, MIB3, MH2P~~ | Different platforms; see [the FAQ](FAQ.md#other-units) | #87, #88, #117, #138 |
| <a id="no-tt"></a>~~Audi TT 8S `P5098`~~ | No map window to replace; Tristar10's audi-tt-8s-altscreen covers the US TT | #99 |
| <a id="no-video"></a>~~Video on the driver's display~~ | | #76, #103 |
| <a id="no-svm"></a>~~"Fix SVM" in the green menu~~ | This package changes no firmware or module versions, so it doesn't cause the fault; use [M.I.B.](https://github.com/Mr-MIBonk/M.I.B._More-Incredible-Bash)'s own fix | #214 |
