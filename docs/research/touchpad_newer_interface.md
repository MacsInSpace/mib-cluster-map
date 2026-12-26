# Touchpad cursor and soft keys on the newer Audi interface

The touchpad cursor (`ClusterMapAaTouch.jar`) and the soft-key D-pad
(`ClusterMapSoftkeys.jar`) were written on the A6/A7 C7.5 (`K3663`, `K3341`).
This note is what the first car on the newer interface taught, and how the
two jars handle it.

## Two interfaces

| | A6/A7 C7.5 (OLD) | Newer Audi interface (NEW) |
|---|---|---|
| Trains | K3663, P3634, K3341, K1006 | AUG22 (K3346, P3241), AU62x K3331, AU276 P5088, AU37x P5089, AU43x P5098 |
| Told apart by | `de.audi.tghu.hmi.view.HWGManager` | `de.esolutions.hmi.widgets.audi.base.eal.EALManager` |
| Framework | `de.audi.tghu.navi.app.Navigation.getFramework()` | `AbstractWidget.framework` (static field); `Navigation.getFramework()` does not exist |
| Android Auto screen | 240000 | 3200000 |
| Soft-key button models | 240022, 240001 | 3200037, 3200038 (same roles, same order) |
| Cursor drawing | `AaTouchView`: HWG composite, repaint | `AaTouchViewEal`: an EAL 2D image node |

`AaUnit.kind()` picks OLD or NEW. `SoftkeyHmi.oldInterface()` and
`newInterface()` do the same in the soft-key jar, which has no other jar to
lean on.

## First car test: Audi A3/RS3 8V, `MHI2_ER_AU37x_P5089`, 2026-12-25

A tester with an RS3 installed the touch-only build `v1.2.24-29-gf4bd1ae`
with the cursor, the CarPlay cursor, the input log and the D-pad on.

- **Input worked.** Finger moves arrived as `TOUCH_PAD_MOVED_ABS` positions
  (keypanel type 5, the pad on the dial), and the cursor's logic moved its
  position: three presses of 180, 256 and 208 pad steps.
- **The dot showed but never moved.** A video showed it frozen on the
  Android Auto picture (on the media card), neither in the middle nor at 0 0.
  The log had 126 frames drawn, at 118 ms each on average and 446 ms at most
  (the A6 draws a frame in about 3 ms).
- **Cause:** the EAL engine renders only what is marked changed (partial
  rendering). The node was drawn once when it was put on screen
  (`addToScreen`), and after that only its translation changed, which marks
  nothing. The repaint of the whole root window per frame cost the 118 ms
  and did not help.
- **"press N at 0 0" is not a fault on NEW.** Those pads report no position
  with the press, so the press's place is 0 0 in the log.
- **No click reached the phone.** Each press was a long slide, so none was a
  tap.
- **The soft keys failed every 2 s:** `NoSuchMethodException:
  de.audi.tghu.navi.app.Navigation.getFramework()`.
- **CarPlay was not tried in this run.** The CarPlay hook found the service
  as stock `NullDSICarplay`, and no CarPlay screen came up.

## The fix (commit "Touchpad cursor and soft keys on the newer Audi interface")

### Cursor

For each move, show or hide, `AaTouchViewEal`:

1. calls `invalidateObject()` on the node before the change (its old place,
   to clear) and after it (its new place);
2. then calls `EALManager.fireRenderEvent()` once. That is the stock way:
   it posts one `IRenderer.render(project)` on the HMI thread, which draws
   only what is marked.

The repaint of the whole screen is no longer used on NEW. The first 12
frames after the cursor is made log `cursor at X Y, marked changed`, or `not
marked changed` if the engine refuses.

Both calls exist on every NEW train in `Tooling/`: K3331, K3346, P3241,
P5088, P5089, P5098. The stock `EALVisualFeedback` uses the same node, image
and texture calls. It never moves its node, which is why the need to mark
it changed only showed with a moving cursor.

**To check in the next logs:** the `cursor at` lines should change as the
finger moves, and the `redraw N ms` line should drop from 118 ms to a few ms.

### Soft-key D-pad

NEW has the same stock `TMVirtualButtonListener`, with the same
`keyEventListener` field, the same `getKey` table (9 SOFTKEY_WEST, 10
SOFTKEY_SOUTHWEST, 11 SOFTKEY_EAST, 12 SOFTKEY_SOUTHEAST, 15 BACK, 17
DDS_SELECT), and the same `Key`, `KeyState` and `updateKey`. It differs in
three places, and the jar now handles all three:

- **the model ids** (3200037 is ignored when there are two models, as stock
  does with 240022);
- **the framework**, taken from `AbstractWidget.framework`;
- **ten more listener methods.** NEW's `VirtualButtonListener` adds
  `touchScreenMoved`, `touchScreenPressed`, `touchScreenLongPressed`,
  `touchScreenReleased`, `touchScreenDoubleClick`, `touchScreenPinch(int,
  float, int, int, int)`, `touchScreenRotate(int, short, int)`,
  `touchPadPressed` and `touchPadReleased`. Its `ButtonListener` adds
  `keyLongTyped`. The compile stub is the A6's, so the wrapper implements
  these as plain methods and passes each to the stock listener by
  reflection. Without them, the first such call from the car would fail on
  the wrapper.

### Test package

`mib-cluster-map_v1.2.24-30-gd16ffd1` (carplay-cursor on touchpad-dpad), and
a `-touch-on` copy with the four settings on in `gal_dualscreen.conf`.

## Second car test: the same car, 2026-12-26 (`v1.2.24-30-gd16ffd1`)

Android Auto only; CarPlay was not tried.

- **The dot follows the finger**, at 1 to 6 ms a frame on average, and
  **taps land** (8 in two runs). The tester likes a speed of 115 %, now the
  default.
- **Drag did not work, because the code left it out on NEW.** These pads say
  "pressed" at every touch, so the A6's rule (still for 0.3 s) could have
  grabbed under a resting finger. The log still named the drag mode, and the
  docs promised it.
- **The touches** (29): slides left the start within 11 to 230 ms; taps
  lasted 32 to 97 ms. Two touches held still for 1.5 and 1.9 s.

Drag on NEW now:

- **mode 1**: still (up to `ABS_SLOP`) for `HOLD_NEW_MS`, 0.5 s, which is
  longer than a tap may last (`TAP_MS`, 0.4 s). Only while the cursor shows,
  with one finger, and not around a turn of the knob, as the pad sits on it.
- **mode 2** (a tap, then a touch that moves) works there too.

## Third car test: the same car, 2026-12-26 (`v1.2.24-31-g7ff45b9-drag`)

Android Auto only; CarPlay was not tried.

- **Drag works**, says the tester, and the log agrees: 11 drags in a minute,
  every `drag: down` with its `drag: up`, 2 to 43 moves sent each.
- **Plain slides stayed slides:** 17 presses that moved ended as `no tap`,
  without a drag.
- **Taps still land** (7). A frame took 1 to 7 ms on average.

## Why these features are off by default

- **They load Java into the car's menu software.** The jars go on the class
  path in `lsd.sh`, and `ClusterMapStart.jar` replaces one tiny stock class.
  A jar that does not fit can stop the centre screen from starting.
- **The project's rule: a setting that is off changes nothing.** This came
  from Craig's review of #334 and #352. The installer adds a jar only while
  one of its settings is 1, and only on the `lsd.jxe` builds the jars were
  checked against (`OWN_JAVA_LSD_SIZES` in `scripts/enable_hook.sh`). It
  takes the jars out again when every setting is off.
- **The car tests are still few.** The A6/A7 C7.5 is car-tested. NEW has one
  car so far, the A3 8V above.
- **Some owners use the stock soft keys or have no touchpad.** A feature
  becomes a default on a train only after it is car-tested there, as the
  wheel keys, media tab and TEL key became on K3663.

## Still open

- The D-pad on P5089: the corner keys moving Android Auto's focus.
- Mode 2 (a tap, then a drag) on P5089.
- Any other car with the newer interface (A4/A5/Q5/Q7, Q2).
- The CarPlay cursor on any NEW car.
