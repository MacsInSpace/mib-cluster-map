# CarPlay map

**State: in the releases. Working on a Golf R and a Passat B8 (`P4512`, the Passat on software 1161, #67), a SEAT (`P4709`, #19), a Golf (`K4525`, #43) and a Tiguan (`P4521`). Open: on the SEAT and the Golf it can switch back to the car's own map while driving (#19, #43).**

The goal is one package that puts the phone's map on the cluster for both
phone types. Only one phone projects at a time, so the two only have to share
the cluster, never use it at once.

## Design

Android Auto already reaches the cluster like this:

```text
phone video → hook in the Android Auto program → stream-player
            → display-manager window → the unit's own encoder → MOST → cluster
```

CarPlay will use the same second half. Only the capture differs:

```text
iPhone video → hook in the CarPlay program (dio_manager) → stream-player → … same path
```

- **Capture:** [harman-f/mhi2_altscreen_carplay](https://github.com/harman-f/mhi2_altscreen_carplay)'s
  open-source hook (GPL-3.0). It asks the iPhone for CarPlay's cluster
  display (stream type 111), receives its video, and hands plain H.264 to a
  local socket (`127.0.0.1:19820`). It loads into `dio_manager` through
  `LD_PRELOAD` in `smartphone_integrator.json`, the file the Android Auto hook
  already uses, so no program file is patched.
- **It fits these units exactly.** The CarPlay library it was written and
  car-tested against (`libairplay.so`, SHA-256 `193a4fd9…46b5`, Skoda MU1440)
  is byte-identical on VW MU1367 (`P4521`, `K4525`), on the Golf R's `P4512`
  (where the installer accepted it and the map reached the dash) and, by
  harman-f's survey, SEAT MU1447. The installer installs CarPlay only when the unit's
  `libairplay.so` is that build (703688 bytes) or the 694088-byte build of the
  Audi A6/A7 C7.5 (`K3663`) and US `P3662`, which owners car-tested (#68,
  #10). It also takes a build that is car-tested on one train (a
  `carplay<size>` word on that train's line in `config/profiles.conf`) or
  checked against that train's own firmware package (a `carplay` line:
  `tools/carplay_check.py` found every symbol the hook resolves, the
  prologues it patches and the `SetSecurityInfo` layout it relies on; 24
  trains, no car run yet). On any other it installs the Android Auto map alone. The hook also checks the functions it attaches to
  and switches itself off if they differ.
- **Getting your build looked at.** **Collect files for porting** copies
  `libairplay.so` onto the card beside the Android Auto files, under whatever
  name the unit carries, so a CarPlay port can be checked without a second
  round trip. Email the `porting_*` folder; it holds Volkswagen/Harman
  binaries and should not be posted publicly.
- **Trying it on another build.** `CLUSTERMAP_CARPLAY_TRIAL=<size>` in
  `gal_dualscreen.conf` lets the installer accept a stated `libairplay.so`
  size. It is for developers. The hook attaches by exported symbol name
  (`AirPlayReceiverSessionStart` and nine others) and compares the first
  eight bytes of every function it trampolines, and that does not prove a
  build fits: `857735` (Audi `K3346`, VWG11 `K3342`) passes both checks with
  26 AirPlay functions changed, so do not use it there. `missing symbol
  <name>` or `prologue mismatch` in `carplay/altscreen111.log` means the hook
  stood down. Asked for in #10 (US `P3662`, where it worked).
- **Turning it off.** `CLUSTERMAP_CARPLAY=0` installs the Android Auto map
  only and leaves CarPlay stock, without the preload or the firewall rule.
  Some wireless adapters drop or lose the cockpit map with the CarPlay map
  installed (#55, #56); wired CarPlay is the tested path.
- <a id="wireless-adapters"></a>**Wireless adapters.** The cockpit map needs
  the iPhone's second screen. Many adapters present themselves to the car as
  a phone with one screen and never open it, so CarPlay works on the centre
  screen and the cockpit keeps the car's map. Try a cable first: on a Tiguan
  (`P4521`) a dongle showed nothing and the cable worked. We have not
  tested adapters ourselves. On Audi MHI2Q units,
  [mib2q-carplay](https://github.com/kamgurgul/mib2q-carplay#tested-wireless-adapters)
  reports the cockpit map through a Baseus Safe Journey and a Carlinkit
  5.0 / 2Air on stock firmware, and through an HW301 only with their custom
  image. That is a different head unit, so treat it as a lead, not a promise.
- **Android boxes and T-Box adapters.** A real iPhone sets up stream type 111,
  the cluster stream. The boxes in #25 and #34 only ever set up the main
  screen (110) and audio (101), so there is nothing to show on the cockpit
  and it stays on the car's map or says navigation is on the mobile device.
  `carplay/altscreen111.log` shows which it is: look for `types=111`.
- **Source, not binary:** the hook is built here from harman-f's published
  development source (`thirdparty/mhi2_altscreen_carplay/`, provenance in its
  `PROVENANCE.md`), not from their car-tested binary, for which no exact
  source is published.
- **Rendering:** `stream-player` reads that socket instead of Android Auto's
  and uses the same decoder and cluster switching. CarPlay, unlike Android
  Auto, can be asked for any size, so it is asked for the cluster map
  window's size (see [Install](Install.md#cluster-map-window)).
- **Reference renderer:** [aberbic's Audi MHI2 project](https://github.com/aberbic/Audi-MHI2-Virtual-Cockpit-Altscreen-CarPlay-AndroidAuto)
  does both phones this way on an Audi Tegra unit, with a CarPlay core derived
  from harman-f's.

### Why through the display manager, not straight onto MOST

The cluster only ever receives video from the head unit's own hardware
encoder. Drawing the phone's map into a display-manager window keeps it that
way: the cluster gets the stream it was built for, and handing back to the
stock map is the unit's own job.

The alternative, used by omonob's CarPlay Maps VC and harman-f's default
path, repackages the phone's H.264 and writes it straight to the MOST channel
(`/dev/mlb/isoTX2`). That saves decoding on the unit, but owners report lag
and coloured blocks on a Golf 7.5 MU1367 with the 12.3-inch cockpit (omonob
issue #10), and harman-f only proved it on the 10-inch Skoda cockpit.

It should also make the cockpit size irrelevant: the unit's encoder scales
the window for whichever cluster is fitted, as it already does for the
Android Auto map at 800×480. That still has to be shown on a car.

## How it runs

The installer builds one library, `libcarplay_cluster.so`: harman-f's hook
plus a small launcher. It adds three entries to the `carplay` program's
environment in `smartphone_integrator.json`, in the same edit as the Android
Auto entry:

```text
LD_PRELOAD=/mnt/app/eso/lib/gal_dualscreen/libcarplay_cluster.so
ALTSCREEN111_WIDTH=<cluster map width>
ALTSCREEN111_HEIGHT=<cluster map height>
```

The iPhone sends the cluster video to TCP port 6031, which the unit's
firewall blocks: it allows only the stock CarPlay ports on `carplay0`, the
iPhone's USB link. The installer adds one rule after the stock CarPlay line
in each `/mnt/system/etc/pf*.conf`, read at the next boot:

```text
pass in quick on carplay0 proto tcp from any to any port 6031 allow-opts # clustermap carplay map
```

It opens nothing on Wi-Fi, mobile data or the debug port. The first install
keeps each file as `pf*.conf.clustermap.original`; the uninstall removes
only the marked line, so rules other tools added (such as the MIB2
Toolbox's SSH rule) stay.

### How much the map shows

The iPhone chooses its text and icon size from the display's pixel density:
the pixels the car asks for over the millimetres it declares
(`ALTSCREEN111_WIDTH_MM`, 200 mm wide by default). Other projects found the
same on the main screen: declaring more millimetres for the same pixels gives
a smaller, denser UI ([ipaifix/mst2-carplay-scale](https://github.com/ipaifix/mst2-carplay-scale),
[DiPlay #404](https://github.com/shihabal3amri/DiPlay/pull/404)).
`GAL_SECONDARY_DPI` is an Android Auto setting and does nothing here (#19).

`CLUSTERMAP_CARPLAY_SCALE=<percent>` (70 to 200) declares the display that
many percent larger: above 100 the text, icons and card get smaller and more
map fits; below 100 they get larger. The frame stays the window's size, so it
costs no decoding time. On a SEAT, 130 declares 260x96 mm for the 1010x376
window. Whether iOS treats the cluster display like the main screen here is
open: on a SEAT `P4709` with Google Maps, 300x111 mm instead of 200x74 changed
neither the card nor the text by a pixel (cockpit screenshots, 2026-12-19).

`CLUSTERMAP_CARPLAY_FRAME_SCALE=<percent>` (100 to 200) is the beta13 way,
kept as an option: the iPhone is asked for a larger frame and the player
shrinks it into the window. Everything gets smaller by the same amount and it
costs frame rate, because the player decodes in software. It replaces
`CLUSTERMAP_CARPLAY_SCALE` when set.

What the iPhone draws there can be chosen too, through settings harman-f's
hook already reads (`gal_dualscreen.conf` documents them):
`CLUSTERMAP_CARPLAY_VIEW` (`full`, `map` alone or `card` alone), and
`CLUSTERMAP_CARPLAY_SPEEDLIMIT`, `_COMPASS`, `_ETA` (`yes`/`no`) and
`_CARD_POSITION` (`left`, `right`, `top`). Unset, the iPhone decides.

### Day and night

The cluster's display entry was a copy of the main screen's, including its
`nightMode`. A display that declares its own `nightMode` is skipped by the
car's day/night command, so the cluster kept one appearance (#10). From beta14
the cluster's entry leaves it out and follows the car, as
[luka-dev/mib2q-carplay-rgi](https://github.com/luka-dev/mib2q-carplay-rgi)
found on the Audi MHI2Q.

### Steering-wheel zoom (Audi A6/A7 C7.5)

On `MHI2_ER_AU57x_K3663` the roller on the steering wheel zooms the CarPlay
map while it is on the cockpit, as it zooms the car's own map. iOS has a
command for exactly this, `changeMapZoomLevel` (0 zooms in, 1 out, for the
cluster display's uuid); aberbic's
[Audi-MHI2-Virtual-Cockpit-Altscreen-CarPlay-AndroidAuto](https://github.com/aberbic/Audi-MHI2-Virtual-Cockpit-Altscreen-CarPlay-AndroidAuto)
showed it working with Apple Maps on an A4 B9 (MU1438), and this follows its
design.

- The cockpit sends each roller step to the head unit, where the stock
  navigation's cockpit map (`CtxMapInKombi.increment`, control
  `-240844800`) adds it to its zoom timer
  (`CtxShown$ZoomUpdateDelayTimer.restart`). The A4's
  `CombiBAPListener.setMapScale` does not exist on this MOST cockpit.
- `ClusterMapWheelZoom.jar` (`java/wheelzoom`) is a replacement of that one
  timer class, written for this project: the same methods and behaviour.
  Its timer is created with a 150 ms delay: the stock Timer refuses 0, and
  jxe2jar's conversion of MU1425 shows a broken `int 0` there, which three
  betas copied and with which the navigation stopped loading at 11%
  (`tests/wheelzoom_logic_test.sh` now catches that). Every method the stock
  classes call is public, and every stock method it calls goes through
  reflection, as luka-dev's CarplayTouchpadMIB does on this unit, so it does
  not depend on J9 counting the jar's classes as part of lsd.jxe's package.
  Built with IBM's javac -target 1.2 like the M.I.B. jars (`IBM_JDK_DIR`). And
  while the CarPlay stream is up (`/tmp/mibr-carplay111.state` says
  `streaming` and `carplay_cluster.sh` runs) the steps go to the hook as
  `MZ01` and a signed count on loopback UDP 19822, and the stock map does not
  zoom underneath. Anything else, and the stock map zooms as before.
- The hook keeps a count and sends one `changeMapZoomLevel` per step,
  100 ms apart. Positive steps (the stock list's larger scales) zoom out.
- **Room for the roller (#171, #128).** The stock `GUIInterface` passes a
  roller step on only as far as the cockpit map's magnification (the
  `RangeModel` of control `-240844800`) can still move: at its maximum it
  drops "out" steps, at its minimum "in" steps, before the timer is called.
  The stock map doesn't zoom while CarPlay has the cockpit, so that value
  stayed where the Audi map was, and when that was an end of its zoom list
  one direction never reached CarPlay (zoom out dead on one A6, zoom in on
  another). Since v1.2.14 the timer checks once a second, only on the
  cockpit map and only while the steps go to CarPlay: a value at an end is
  set to the middle of its range (`GUIInterface.setKombiMagnification`,
  which sets the value only: no zoom, no scale shown), and the saved value
  goes back once CarPlay has left. Each move is a `zoom room:` line in
  `/tmp/clustermap-wheelzoom.log`.
- lsd.sh on this unit starts J9 with `-Xbootclasspath:$BOOTCLASSPATH`, so
  `lsd_jar.sh` adds the jar as a line of its own before lsd.jxe's, as M.I.B.
  adds its jars there.

The US A6/A7 C7.5 (`K3341`, `lsd.jxe` 44051746 bytes, GavinPlusPlus #156)
passes `tests/wheelzoom_check.sh` with the same jar: all 8 stock methods of
the replaced class, every reference, and the 6 methods it calls by name
(`Context.getZoomList`, `getRequestedZoomListIndex`, `getMVRequestControl`,
`CtxShown.setZoomIndexOnMap`, `setMagnificationDisplay`,
`MVRequestControlMapInKombi.setZoomLevel`). Not car-tested there yet, so the
installer adds it only with `CLUSTERMAP_CARPLAY_WHEEL_ZOOM=1` (or `reverse`),
never with `auto` (`WHEELZOOM_TRY_SIZES` in enable_hook.sh).

The US A6/A7 C7.5 `P3237` (`lsd.jxe` 44046185 bytes, BizzyDave #230) passes
the same check from v1.2.21. Every class and member that the wheel keys, TEL
key and media title look up by name is there as on `K3663`, and the replaced
class differs from `K3663`'s only in its log-message numbers. The same jar
carries those features, so `CLUSTERMAP_CARPLAY_WHEEL_ZOOM=1` adds it there
too, and then `CLUSTERMAP_WHEEL_KEYS`, `CLUSTERMAP_MEDIA_TEXT_*` and
`CLUSTERMAP_TEL_KEY` can be tried
([Settings](Settings.md)). Their button numbers can't be checked without a
car: start with `CLUSTERMAP_WHEEL_KEYS=log`. Not car-tested yet.

The Chinese A6/A7 C7.5 (`MHI2_CN_AU57x_K1006_2`, `lsd.jxe` 43229093 bytes)
runs another navigation (`de/audi/tghu/navasia`) with no `CtxShown`, so
that jar has nothing to replace there. `ClusterMapNavAsiaZoom.jar`
(`java/navasiazoom`, train word `navasiazoom`) replaces its
`NavAsiaModelListener` instead, the class every rotary step of that
navigation goes through (`increment`/`decrement(id, steps)`): a copy whose
other 76 methods compile to the stock bytecode (`tests/navasiazoom_check.sh
<lsd.jar>`). Each step's id is written to `/tmp/clustermap-wheelzoom.log`
and goes on to the stock navigation as before, except the cockpit roller's:
a car's log showed it as model 82137 (`CLUSTERMAP_CARPLAY_WHEEL_ZOOM_ID`
overrides that), and its steps take the `MZ01` path above while the CarPlay
stream is up. Zooming the CarPlay map with it is not car-tested yet.

A replaced class that does not fit the interface stops its navigation, so the
installer adds the jar only on a train marked `wheelzoom` in `profiles.conf`
whose `/ifs/lsd.jxe` is the 44688282-byte MU1425 build, and
`tests/wheelzoom_check.sh <lsd.jar>` checks the jar against that build's
converted `lsd.jar` (members, every call public, bytecode verification) and
`tests/wheelzoom_logic_test.sh` runs it against stand-ins in another runtime
package, before a release. `CLUSTERMAP_CARPLAY_WHEEL_ZOOM=reverse` turns the direction round,
`=0` leaves the roller to the car's map; uninstall removes it. Logs:
`/tmp/clustermap-wheelzoom.log` (the HMI side) and the `wheel zoom:` lines
of `/tmp/altscreen111.log` (the hook); **Save logs to SD** copies both, and
`touch /tmp/clustermap-wheelzoom-off` gives the roller back to the car's map
until the next boot. Car-tested on an A7 C7.5 (`MHI2_ER_AU57x_K3663_1`,
`libairplay.so` 694088 bytes with `CLUSTERMAP_CARPLAY_TRIAL`): the roller
zooms the CarPlay map on the cockpit, and the car's own map as before
without CarPlay. Whether every navigation app follows the command as Apple
Maps does is up to the app.

### Steering-wheel zoom (VW navigation)

On `MHI2_ER_SKG13_P4526` (Skoda, MIB2 High with a Virtual Cockpit) the
roller zooms the CarPlay map too. The VW navigation hands every cockpit
roller event (one step up or down, held up or down, a press) to the state
of its cockpit-map state machine that is active while the map shows in the
cockpit, `MapViewerKombiStateVisible`. `ClusterMapVWWheelZoom.jar`
(`java/vwwheelzoom`, train word `vwwheelzoom`) replaces that state with this
project's own: while the CarPlay stream is up, a single step goes the `MZ01`
way above (the jar carries `java/wheelzoom`'s `WheelZoom`); everything else,
and every step without CarPlay, does what the stock state does (zoom step,
continuous zoom while held, auto zoom on a press). It reaches the stock
navigation by name through reflection and compiles against `stubs/`, so no
stock code is in the repository or the jar.

The installer adds it only where `/ifs/lsd.jxe` is the 55840933-byte MU1440
build; `tests/vwwheelzoom_check.sh <lsd.jar>` checks the jar against that
build's converted `lsd.jar` (the replaced class's members, every reference,
every member reached by name, bytecode verification) and
`tests/vwwheelzoom_logic_test.sh` runs it against stand-ins, including the
datagrams to the hook. `CLUSTERMAP_CARPLAY_WHEEL_ZOOM=reverse` and `=0`,
`/tmp/clustermap-wheelzoom.log` and `touch /tmp/clustermap-wheelzoom-off`
work as above. Car-tested on a Superb III 2020 (790 MOST cockpit): Apple Maps
and Google Maps follow the roller; Waze ignores CarPlay's zoom command.

Three more builds have the same `MapViewerKombiStateVisible`, code for code,
and pass `tests/vwwheelzoom_check.sh`: VW Golf `P4521` (MU1367, lsd.jxe
55840541 bytes), SEAT `K4522` (55631081) and the Chinese VW48x `P1102`
(55915411). No car has run it there yet, so it goes on only with
`CLUSTERMAP_CARPLAY_WHEEL_ZOOM=1` (or `reverse`), never with `auto`.

### Cockpit map view (Audi A6/A7 C7.5)

The player replaces the picture of the cockpit's **map view** (context 73).
The navigation tab of the A6/A7 C7.5 cockpit has three views, chosen in the
cockpit's own menu (OK on the left thumbwheel in the nav tab) and kept across
reboots: map, route map (KDK, context 75, 800x252, only during an Audi route)
and compass (no video at all). Stock `ClusterViewMode` falls back from
compass to the route map whenever an Audi route runs. On an RS7 C7.5
(`MHI2_ER_AU57x_K3663`, cluster coded MOST) the tab had never been set to
map: the cockpit showed the compass with CarPlay running, and went blank when
the player pulled it onto context 73 while it was laid out for the route
map. The stock map choice is also refused outright on a unit not coded for a
MOST cluster (`ClusterViewMode.setCurrentViewMode`, SysConst 67).

`ClusterMapGfxKeep.jar` (`java/gfxkeep`) replaces one tiny event class,
`UpdateGfxState` (same members), created for every cockpit graphics report;
the first one, about 20 s after start-up, starts a watcher thread. While
`/tmp/mibr-carplay111.state` says `streaming` and `carplay_cluster.sh` runs,
the watcher remembers the tab's view, sets it to map (choice model 51, the
model the cockpit's screen state machine `CombiD4STNaviSMM` follows) and runs
the stock `GfxStreamController.switchViewMode(MAP)`, which is what the stock
map choice does after its coding check. If something moves the tab away it
does that again (at most every 3 s, 30 times a session). 4 s after the
CarPlay map has gone (the player has put the stock map back by then) the
remembered view goes back through the stock validation
(`getNewValidViewMode`: the route map if an Audi route runs). Stock classes
are reached by reflection only, as in the wheel zoom. It also passes a
cockpit "graphics lost" report (GfxState 0) on as available while the
CarPlay map is being swapped; the RS7 never sent one, so that part is not
car-tested.

Off by default (car-tested on one RS7 so far): `CLUSTERMAP_CARPLAY_GFX_KEEP=1`
adds it, and only on a train marked `gfxkeep` in `profiles.conf` whose
`/ifs/lsd.jxe` is the 44688282-byte MU1425 build. Uninstall removes it, and
`touch /tmp/clustermap-gfxkeep-off` stops it until the next boot.
`tests/gfxkeep_logic_test.sh` runs it against stand-ins of the stock classes
(`tests/gfxkeep_fakes`) in another class loader. Every step, the unit's
cluster coding and the stock stream status go to
`/tmp/clustermap-gfxstate.log`, which **Save logs to SD** copies. Car-tested
on the RS7 (2026-11-22, wired iPhone, an Audi route running):

```text
26117 cockpit map guard running (mib-cluster-map): cluster variant=1 (1 = MOST), cluster map=1, view=COMPASS
51965 CarPlay map up: view was KDK, cluster to MAP
179381 CarPlay map gone: cluster back to KDK (was KDK)
```

### Turn arrows on the A6/A7 head-up display

The same jar shows the phone's next turn on the factory HUD and cockpit
(by coffee-coco, #180; reader taken on its own for Android Auto, #215). The
gal hook writes `/tmp/clustermap-rgd.state` (`GAL_NAV_RGD_STATE=1`,
`src/nav_rgd.c`); the watcher reads it every 500 ms during a route.
`ManeuverMapper` turns the iAP2 maneuver type, exit angle and driving side
into the Audi arrow (`[element, direction]`, as the car's own navigation
sends it), and `SideStreets` adds the side streets at crossings and
roundabouts. It goes through the navigation's own `ClusterService`
(`updateRgActive`, `updateRGIString`, `refreshDistanceToNextManeuver`). If
the HUD has not asked for its route frame (DDP2 frame 5) within 3 s, the
log says so; only `CLUSTERMAP_RGD_PATH=direct` makes the jar write that
frame itself. On the A6 the HUD took it on every drive.

- **The distance bar** is the metres still to go, from 200 m (full) down to
  0, and hidden further out: the HUD draws the value / 200, and the car's
  own navigation shows it the same way (A6 C7.5, #215). On motorway
  turn-offs the car's navigation starts it at 300 m, so off-ramps and keep
  left / right send the metres scaled by 200 / 300. No bar for "follow
  road" or "start route" (sent at 0 m after each reroute).
- **Icons:** an off-ramp gets the exit arrow, and keep left / right gets
  the fork icon (`[19,64]` / `[19,192]`), as the car's own navigation draws
  it. A fork or merge that the app sends without a side gets a straight
  arrow: Google Maps and Waze both did that at one motorway split.
- **A read is used only when** the file ends in a newline and its last line
  is `end=<seq>`: the hook rewrites the file in place, so a read can catch
  half of it, or a shorter new file over an older one.
- **It clears** when the route ends (`active=0`, after 800 ms, held across a
  reroute), when the file goes, and 3 minutes after the file stopped
  changing: an unplugged phone (cleared that way in the A6), but also a
  standstill that long, since the phone sends nothing while the car stands
  still (78 s seen). The next message brings it back. The hook writes no
  `pid=` on purpose: gal outlives an Android Auto session, so a live gal
  would keep the last arrow after the phone has gone.

Off unless `GAL_NAV_RGD_STATE=1` is in `gal_dualscreen.conf`; the installer
then adds the jar on the same trains and `lsd.jxe` build as above, without
the CarPlay map. The [private cockpit menu](ClusterMenu.md) links this bridge
to the confirmed map source; CarPlay turn guidance still requires an iAP2
guidance producer. The CarPlay map view still needs its own setting. Car-tested
on one A6 C7.5 (K3663, wireless Android Auto, Google Maps and Waze):

```text
RGD update [stock]: src= state=1 mt=1 angle=1000 -> rgi=[13,64] dist=190m bar=190
RGD inactive [stock] (route ended (route_state=0, prev=0, support=-1)): clearing HUD/cluster route guidance
```

`tests/rgd_bridge_test.sh` runs the mapping and the reader against
stand-ins of the stock classes; `tests/gfxkeep_check.sh` checks the jar
against a converted stock `lsd.jar`, which is not in the repository.

<a id="cover-art"></a>
### Cover art on the media page (VW, SEAT, Skoda)

The iPhone sends each track's cover over iAP2 and the unit's iPod driver keeps
it, but CarPlay never asks for it. With `CLUSTERMAP_CARPLAY_COVER=1`,
`carplay_cluster.sh` starts `carplay_cover` (`carplay/cover/`). It reads the
cover through the unit's own `libiap2client.so.1`, writes a 256x256 PNG to
`/var/app/icab/tmp` and names it in `/tmp/clustermap-cover`. The track-info jar
(class `CarPlayCover`) hands it to the cockpit with a new track number; without
one the cockpit shows no cover. Failures are in `/tmp/clustermap-cover.log`.

A cover the car's own media player still holds (SD card, USB) comes first.
Test without a car: `bash tests/carplay_cover_test.sh`.

### Delay

The iPhone sends a keyframe only when asked (2 in 5540 pictures in one
capture), so when the player fell behind it caught up by decoding faster,
which took 2 to 8 s (#19). From beta14 the player asks the hook for a keyframe
once it is more than 512 KB behind, and skips everything queued before it when
it arrives: the picture jumps to the present. If none comes, nothing is
skipped. `stream-player.log` says `asked the phone for a keyframe` and
`the picture jumps to the present`.

The iPhone keeps the car and its instruction card inside a safe area. The
installer writes it to `/mnt/app/root/mibr-carplay111-safearea.conf` from
`GAL_SECONDARY_INSETS`, the same setting that keeps the Android Auto map
clear of the dials, less Android Auto's margins and scaled to the window
(800x480 with the default insets: 546x400 at 127,40; SEAT 1010x376: 690x314
at 160,17). Until beta14 the margins were not taken off, which on SEAT and
Skoda left too little and the whole window was used.
`CLUSTERMAP_CARPLAY_INSETS` (same four numbers) replaces
`GAL_SECONDARY_INSETS` for CarPlay only, for when the arrival line sits under
the dials but the Android Auto map is right (#19).

<a id="carplay-settings"></a>**CarPlay settings owners use** (starting points; the dials differ):

| Car | Settings | From |
|---|---|---|
| Audi A6/A7 C7.5 800×298 (`K3663`), Waze, card on the left clear of the dial | `CLUSTERMAP_CARPLAY_FRAME_SCALE=160`, `CLUSTERMAP_CARPLAY_INSETS=40,110,140,127`, `CLUSTERMAP_CARPLAY_CARD_POSITION=left`, `CLUSTERMAP_CARPLAY_SPEEDLIMIT=yes` | mitkoter #200, kapocius #258 (a second car) |
| Audi A6 C7.5 800×298 (`K3663`), Google Maps, arrival time showing | `CLUSTERMAP_CARPLAY_FRAME_SCALE=130`, `CLUSTERMAP_CARPLAY_CARD_POSITION=left`, `CLUSTERMAP_CARPLAY_ETA=yes`, `GAL_SECONDARY_INSETS=40,127,127,127` | MarcoDS1211 #258 |

On the A6/A7, `CLUSTERMAP_CARPLAY_SCALE` alone changed nothing with Waze
(#200, #225, #258); `CLUSTERMAP_CARPLAY_FRAME_SCALE` does, at some decoding cost.

An iPhone that knew the car before the install keeps its old idea of the car
and never asks for the cluster stream (Golf R). Once after installing: on the
iPhone, `Settings` > `General` > `CarPlay` > the car > **Forget This Car**,
then plug it in again.

When an iPhone connects, the unit starts `dio_manager`, the library loads,
and the launcher starts `carplay_cluster.sh`. That script watches the hook's
state file (`/tmp/mibr-carplay111.state`): while it says `streaming` it runs
`stream-player` on `tcp://127.0.0.1:19820`; when it stops, or `dio_manager`
ends, it stops the player, which hands the cluster back to the stock map.

Install over SSH with `enable_hook.sh --no-carplay` to leave CarPlay alone.
The status check says whether the CarPlay map is installed and what the
stream is doing. **Save logs to SD** copies its logs to
the `carplay/` folder of each `ClusterMap/run_logs/` save.

The installer skips CarPlay, and still installs the Android Auto map, when:

- the unit's `libairplay.so` is a different build;
- CarPlay Maps VC is installed (see below);
- the `carplay` entry already preloads a library, or would pass 10
  environment entries.

## Steps

| Step | State |
|---|---|
| Hardware decoder in `stream-player` (`GAL_PLAYER_DECODER=hw`, off by default) | Works with Android Auto on a Golf (`P4521`); not yet tried with CarPlay |
| harman-f's hook built from source, with its notice | Done, no warnings |
| `stream-player` input from the CarPlay socket | Done (`--no-ack`) |
| Installer: `dio_manager` entry, library check, uninstall | Done; simulated against this unit's configuration |
| Car test with an iPhone | Golf R (P4512): hook loads, the phone sets up the cluster stream after "Forget This Car", its video was blocked by the unit firewall until the rule above; with it, the map shows on the dash. Safe area added after the card and car sat under the dials. Then SEAT `P4709` (1010×376 window, #19) and Golf `K4525` (#43): map shown; it can switch back to the car's map while driving, logs with the time of the switch wanted |

## Testing

Run the update, reboot, then with the iPhone check
stock CarPlay on the centre screen, the cluster in map view, a route for two
minutes, and unplugging. Then the same with the Android phone, and swap
phones twice without rebooting. **Save logs to SD** before switching off.
An iPad cannot be used: CarPlay is iPhone only.

## If you already use CarPlay Maps VC

omonob's [CarPlay Maps VC](https://github.com/omonob/MHI2-Carplay-Maps)
installs separately with its own installer. This package does not install it,
but stays out of its way:

- Its navigation patch, `CarPlayNavigationPatch.jar`, is the same nine classes
  as NavActiveIgnore. The installer counts it as NavActiveIgnore, and the
  uninstall leaves NavActiveIgnore in place while CarPlay Maps VC uses it.
- It joins its jars onto an existing Java patch line. Jars are added and
  removed here as single entries of a line, so removing ours never takes its
  jar with it.

Its native programs have no published source, which is why this package
builds its CarPlay side from harman-f's instead.
