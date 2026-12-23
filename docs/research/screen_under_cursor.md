# The touchpad cursor's colour from the screen under it

Android Auto's touchpad cursor (ClusterMapAaTouch.jar) is a 9 px dot with a
soft halo: a dark dot with a light glow for a light background, or a white
dot with a dark shadow for a dark one. This page says how the automatic look
(`CLUSTERMAP_AA_TOUCH_LOOK=0`, the default; green menu ClusterMapTouchpad 15)
chooses between them, and why it works this way. `4` (menu 19) leaves out
the read of the centre screen: the cockpit map's picture, else the car's
design.

In the car (A6 C7.5, K3663) it first went out as an opt-in test, as the
cursor once felt sluggish with it; a later drive found it working well, so it
became the default.

## The problem

- The phone picks its own light or dark look. Android Auto's setting can
  force either, whatever the car says, and the phone never tells the car.
- The car's day/night design (DSIGeneralVehicleStates attribute 16) is
  therefore often wrong: at night with Android Auto forced to light, the
  white dot sat on a white list.
- The cockpit player measures its own picture (player/picture.h), but that is
  the cockpit's map. It is not there when the map is off, and Google Maps has
  a day/night setting of its own, so the cockpit can be dark while the centre
  screen is light.
- What decides whether the dot can be seen is what is under it, not the
  theme. Spotify, for example, is dark in both looks. Android Auto's dock or
  rail is not a good sample either: it is black in both looks, and it sits on
  the left or at the bottom depending on the phone's settings.

So the cursor looks at the centre screen right where it is.

## Where the centre screen's picture is

gal, the stock Android Auto receiver, is started with our hook preloaded
(`LD_PRELOAD`, scripts/enable_hook.sh). gal decodes the centre screen through
`libnvss_video.so`. That library calls `libnvmedia.so`'s exported functions
through its PLT, among them the one that hands each decoded picture to the
display:

```
NvMediaVideoMixerRender(mixer, outputMask 1, background NULL, &primary,
                        NULL, NULL, NULL, &releaseList, timeStamp)

primary = { pictureStructure 3 (a frame), next 0, CURRENT (+8), previous 0,
            previous2 0, srcRect*, dstRect* }
```

`CURRENT` is the surface about to be shown. A preloaded definition of
`NvMediaVideoMixerRender` is called first, reads the surface and then calls
the real function with the same arguments. A surface is read the way
`libnvss_video` itself does (at +0x91f4) and the player's hardware path does
(player/opengl_gpu.cc `nvm_cb_display`): `NvMediaVideoSurfaceLock` fills
`{width, height, Y, Y pitch, U, U pitch, V, V pitch}`, then
`NvMediaVideoSurfaceUnlock`. The pitch of an 800 wide picture is 832.

The other call to the mixer (+0x75d4) passes no primary picture, so there is
nothing to read.

### Checked firmware

The stock program and both libraries were taken out of each train's app.img
(tools/qnx6.py) and disassembled:

| | |
|---|---|
| Trains | A6/A7 C7.5 K3663, P3634; K3341, K3346, P3241, K3331, K3342; VW P4521, P4526; SEAT P4709; P5088, P5089, P5098; K1006 |
| `libnvss_video.so` | 5 builds; both mixer calls instruction-identical, at the same offsets |
| `libnvmedia.so` | 5 builds; `NvMediaVideoMixerRender` and `NvMediaVideoSurfaceLock` instruction-identical |
| gal | links `libnvss_video.so` on every train, and does not call NvMedia itself |

The cockpit player is started with a clean environment, without the preload
(src/vc_player_mgr.c `spawn_clean`), so the hook runs only inside gal.

## How it works

1. **The cursor asks for the map.** While the cursor is on in this look (0), AaTouch creates `/tmp/clustermap-screen.want`, and removes it
   otherwise. The hook looks for it once a second, and does nothing more
   without it.
2. **The hook keeps a brightness map** (src/screen_luma.c). When a new picture
   reaches the display, at most every 100 ms, it locks the picture and takes
   200 x 120 points of its Y plane. That is every 4th pixel of an 800 x 480
   picture; any other size is spread evenly. It writes them in place, in one
   `pwrite`, to `/tmp/clustermap-screen.luma`:

   ```
   "CMS1", u16 map width, u16 map height, u16 picture width,
   u16 picture height, u32 count (all little-endian), then a byte (0-255)
   per point, row by row
   ```

   `/tmp` is `/dev/shmem` on the units: no rename, but writes are cheap.
3. **The cursor reads only its square** (AaDayNight.readScreen). About every
   100 ms while it shows, AaTouch's thread reads the points of the
   40 x 40 px square around the cursor (10 x 10 points on an 800 wide screen).
   That is ten seeks and short reads, with no locking and no message to gal.
   The mean turns the look light from 130 and dark again from 100. That is the
   cockpit picture's margin: a dark road or a white label on the map does not
   flip it. A changed look redraws the cursor.

The map always holds the last picture shown. Android Auto sends no new
pictures over a still screen, but the cursor still finds the right colour as
it moves there.

### Order of the automatic look (0)

1. The centre screen under the cursor, while the hook's map is there.
2. The cockpit map's picture, while the player measures it (fresh for 6 s).
3. The car's day/night design.

The other settings (4: steps 2 and 3; 1 the car's design; 2 always light;
3 always dark) take the want file away, so the hook stops reading.

## Cost and safety

- **Reads only.** The picture is only read, never changed, and the real call
  follows at once with the same arguments.
- **At most ten locks a second,** only while the cursor is on in the automatic
  look and Android Auto's video plays. Each copies 24,000 bytes and writes
  24,016.
- **Any failure turns it off** until gal starts again, logged once in
  gal_dualscreen.log, and removes the file. Failures are: no real function, a
  lock error, a picture that is not a frame, an unexpected layout, or a file
  that cannot be written. The cursor then falls back to the cockpit picture,
  then the car.
- **A torn read** (the cursor catching the hook mid-write) mixes two pictures
  for one reading. A read that fails keeps the look it had.
- **The export check.** `NvMediaVideoMixerRender` is the hook's only C
  export besides its own prefixes, and build_local.sh allows it by name.

## Logs

- **gal_dualscreen.log:**
  - `event=screen_luma.on` / `.idle`: the cursor asked for the map, or stopped
  - `event=screen_luma.picture width=.. height=.. pitch=..`: at each new
    picture size
  - `event=screen_luma.first`: the first map written
  - `event=screen_luma.off reason=..`: the map stopped, and why
- **clustermap-aatouch.log:**
  - `cursor look: the centre screen's map is there ...`: once
  - `cursor look: the screen under the cursor: light|dark (mean N)`: at each
    change

## Limits and open points

- **Newer Audi units.** There Android Auto sits in a window of a bigger
  screen (AaUnit; for example 720 x 360 at 360,105 on 1440 x 542). The cursor
  maps its window to the whole picture. Whether the picture has margins the
  window crops is not known there yet, so a tester should confirm the colour
  follows the right place.
- **CarPlay.** CarPlay's centre screen probably goes the same way through
  `libnvss_video`. The map would then also be kept during CarPlay while the
  cursor is on, but nothing reads it: the cursor is Android Auto only.
- **Possible later options:** a calmer change (only when the cursor stops),
  or a whole-screen mean for other uses.
