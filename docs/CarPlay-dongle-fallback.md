# CarPlay through a wireless dongle: cockpit fallback (exploration)

**Status: idea only. Nothing here is built or car-tested. Not planned for a
release.** This branch exists to keep the idea and its limits in one place.
Asked for by Dean (Tiguan `P4521`, Carlinkit wireless dongle), by email.

## The problem

With a wired iPhone, the head unit lists two screens to the phone, and iOS
sets up two video streams: the main screen (stream type 110) and the cluster
(type 111). ClusterMap shows stream 111 on the cockpit (docs/CarPlay.md).

With a wireless CarPlay dongle, the dongle sits in the middle. To the car it
looks like a wired iPhone; to the iPhone it is a head unit with **one
screen** (its own setting, 1920x720 by default). iOS therefore never draws a
cluster picture, and the dongle has no second stream to pass on. Dean's logs
show exactly this: streams 110, 100 and 101 are set up, 111 never is. The
same happened with the Android and T-Box adapters in #25 and #34.

Nothing on the head unit can make the iPhone draw a picture it was never
asked for.

## Options considered

### 1. Patch the dongle's firmware (not chosen)

[ludwig-v/wireless-carplay-dongle-reverse-engineering](https://github.com/ludwig-v/wireless-carplay-dongle-reverse-engineering)
gives root on Carlinkit dongles (U2W, U2AW, U2AC; i.MX6UL). It has a USB-stick
script hook, SSH and a settings file, `/etc/riddle.conf`. The settings cover
resolution, DPI, frame rate, bitrate and an "instrument panel sync" mode for
some old cars. **None of them adds a second screen**, and the repo doesn't
mention a cluster or second display stream anywhere.

The repo's `Firmware/` folder has Carlinkit's stock update images (`.img`) for
each model and date. `Firmware_Tools/` has scripts that decrypt, unpack and
repack them. So the firmware can be opened and rebuilt, but what's inside is
Carlinkit's compiled programs: there's no source for the part that relays
CarPlay. One exception is worth watching:
[catplay](https://github.com/catplay-labs/catplay), an open-source Rust
rewrite for the Carlinkit Mini Ultra (a different dongle). If it gets
second-display support, or can be given it, that's the realistic way in. We
haven't checked whether it handles a second screen.

Without that, someone would have to reverse-engineer Carlinkit's closed
CarPlay programs on the dongle. The patched dongle would then have to list a
second display to the iPhone and relay a second video stream to the car.

Why not:
- **It's per dongle:** each brand, model and firmware version needs its own
  patch, and a vendor update wipes it.
- **Bricking risk:** the repo warns that a dongle flashed back can get stuck
  in activation mode (new activations need a login nobody has). Some model
  conversions don't boot, and the bootloader is signed.
- **No test hardware:** we have none of these dongles.
- **Not for testers:** it's far beyond what most owners will do.

It's still the cleanest result if someone does it: the cockpit would get
Apple's real cluster layout through the existing ClusterMap path, with no
change here. Anyone with a spare dongle and reverse-engineering skills is
welcome to try. We'd gladly test what comes out of it.

### 2. Crop the main screen into the cockpit (this branch)

The CarPlay hook already sits in `dio_manager`, where it copies stream 111 out.
It could copy stream 110 instead. stream-player would then decode the main
screen, cut out the map area and scale that into the cockpit window.

It works with any dongle and needs no change to the dongle or the phone. It's
the only route we control, so it's the one we're exploring. **Expect it to be
noticeably worse than a real cluster stream:**

- **It's a copy of the centre screen.** The cockpit shows whatever the centre
  screen shows: the dock, Apple Maps' cards and buttons, and the size of map
  that suits a 10-inch screen. If the driver switches to music, messages or
  the home screen, the cockpit shows that too, unless it's gated (next point).
- **Gating on "navigation active" is uncertain.** The cockpit should only
  switch over during a route. Whether the head unit learns that a route is
  running depends on the dongle passing on iOS's route guidance messages, and
  many don't. If they don't, the only choices are always on, or a manual menu
  switch.
- **CPU and heat.** The cluster stream is small (around 800x300). The main
  screen is about 1264x640, three to four times the pixels, decoded a second
  time in software on the head unit. The car's own CarPlay screen decodes it
  as well. Expect a lower frame rate and some stutter; it could slow the unit
  under load. The optional hardware decoder (`GAL_PLAYER_DECODER=hw`) might
  help, but it's unproven, and it may not be available for a second stream
  while the centre screen uses it.
- **Picture quality.** The crop is scaled up from a part of the frame, so it
  will be softer than a stream drawn for the cockpit.
- **No layout for the cockpit.** iOS lays the map out for the centre screen,
  so the car marker and route won't sit where the cockpit dials leave room.
  `CLUSTERMAP_CARPLAY_INSETS` and the zoom setting don't apply.
- **Latency.** The dongle already adds Wi-Fi delay; a second decode adds a
  little more.

Realistic expectation: a usable "glance at the map" on some cars, not a
match for a wired iPhone's cockpit map. It may also turn out not to be worth
the CPU cost. If so, we'll say so and drop it.

### 3. Use a cable

A wired iPhone (or a dongle that's unplugged) gets the full cluster map
today. That's the recommendation for anyone who wants the cockpit map with
CarPlay.

## What would be needed (if pursued)

1. Hook: an option to copy stream 110 when no 111 appears within N seconds
   of a session starting (`carplay/altscreen111.log` would log it).
2. stream-player: a crop rectangle (source x, y, w, h), set in
   `gal_dualscreen.conf`, before scaling into window 33.
3. Gating: find out from a dongle log whether route guidance reaches the head
   unit (`TELEPHONY`/`NOWPLAYING`-style DSI attributes or iAP2 route
   guidance). If not, offer a green-menu on/off switch only.
4. Measure CPU with `pidin`/`top` on a P4521 while both decoders run, before
   any release.

Nothing above is scheduled. Main betas come first.
