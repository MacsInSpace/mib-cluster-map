# K3663 cockpit map selection

On the Audi A6/A7 C7.5 with a MOST cluster and K3663/MU1425, open the
Navigation tab on the cluster and press the left thumbwheel. The private overlay
adds **AA/CP** just below the factory **Map** row in both menus (with and without
active Audi guidance). **Map** runs the Audi action and asks the player to give
the map back. **AA/CP** selects the active Android Auto or CarPlay picture when
its player is ready and the cluster is in the Map view. `AA/CP *` marks a
selection confirmed by the display manager. The row is visible but disabled
when no eligible phone player is ready. If the cockpit is in Route Map or
Compass, select **Map** first and reopen the menu.

The private switch is limited to the K3663 layout: phone window 3, Audi map
window 33 and context 73. Both inputs keep their existing H.264 and receiver
modes, including CarPlay's buffered `--no-ack` mode. The switch suspends
`GAL_PLAYER_REASSERT` for the lifetime of the private player instance.
An explicit **Map** selection survives a player restart during the same
CarPlay session. A new CarPlay session uses the normal phone-map default.

With `GAL_NAV_RGD_STATE=1`, the HUD and cockpit turn guidance follow the
confirmed map owner. **Map** hands guidance back to Audi and refreshes the
native maneuver, distance and travel data when an Audi route is active.
**AA/CP** accepts guidance from the selected phone once it has a valid route.
Android Auto publishes that data via the existing GAL hook. CarPlay needs a
compatible iAP2 guidance producer; a CarPlay video connection alone does not
provide HUD arrows. With the private menu absent, guidance retains its
independent behavior.

## Build a private SD update

The normal release build excludes the overlay. The private overlay contains
a locally patched OEM class from the stock `lsd.jxe`. Keep the stock input,
the patched class, the generated JAR, and any SD package containing it private.
For a private build, convert the stock K3663/MU1425 `lsd.jxe` using
`jxe2jar.py`, then provide the resulting JAR and use JDK 17+ on the host:

```sh
CLUSTER_MENU_LSD_JAR=/path/to/stock-lsd.jar ./build_local.sh all
```

Use `package` instead of `all` if `build/` already contains the matching
build products. The packager generates and host-tests the overlay, bundles
it with its checksum, and leaves SD autorun off. Copy the contents of
`dist/sdcard` to the card and use the manual software update described
in [Install.md](Install.md).

Before running the map installer, it checks the K3663 train, the AU57x
startup layout, and the MU1425 `lsd.jxe` POSIX checksum and size using the
bundled `profile_check`.
It refuses a startup that already loads `AU57xHmiExtensions-v1.jar`:
that overlay also supplies the navigation screen factory. The update
does not merge or replace existing HMI overlays.

On success, `update_result.txt` reports that the AA/CP row was installed.
After the normal reboot, open the Navigation tab and press the left
thumbwheel to find it. A reinstall with a package from this branch
without the draft, or its Uninstall mode, takes the owned overlay out of
`lsd.sh` and removes its files. The installer records ownership before
copying the JAR so uninstall also handles an interrupted install. It
leaves files and startup entries without its marker alone. Stock `lsd.jxe`
is not replaced.

If the map hook installs but the menu step fails, the update reports a
partial install. Keep the card: correcting the reported error and running
the update again can complete the overlay; Uninstall can remove an owned
JAR and its staged startup edit even if the startup entry was never added.

## Generate or test the overlay on its own

Run this on the host from the repository root with JDK 17+ (the host tool
uses the JDK's bundled ASM, like `tools/StripFrames.java`):

```sh
java --add-exports java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED \
  tools/ClusterMenuOverlay.java /path/to/stock-lsd.jar /path/to/new/ClusterMapMenuDraft.jar \
  java/clustermenu/ClusterMenuActions.java
```

Use a locally converted stock `lsd.jxe` from K3663/MU1425. The generator
checks the exact stock `CombiScreenFactory.class` SHA-256, preserves its
class version and changes only `kombiNavMenu` and `kombiNavMenuActiveRG`
(screens 190141 and 190198). The bundled action classes target Java 1.2 bytecode.
The generator refuses to overwrite an existing output. J9 loading, rendering
and cursor behavior on the physical cluster have not been tested.

Run the host check with the overlay first on the classpath (`;` instead of
`:` on Windows). `--ipc` also tests both selections and status handling with a
local mock player:

```sh
java -Xverify:all --class-path "/path/to/new/ClusterMapMenuDraft.jar:/path/to/stock-lsd.jar" \
  tests/ClusterMenuTest.java --ipc
c++ -std=c++11 -o /path/to/build/cluster_source_test tests/cluster_source_test.cc
/path/to/build/cluster_source_test
```

## HMI interfaces

These are internal firmware interfaces verified against the MU1425 classes.
Menu widget IDs, choice models and DDP2 elements are not CAN message IDs.

| Direction | Interface | What it carries |
|---|---|---|
| MMI → cluster menu | `CombiMenu.add(AbstractWidget)`, `CombiAction.setText` and `setEnabled` | The radio builds a row. The stock renderer writes its text, highlighted state and enabled state to a `CombiTextElement` in `CombiElementBankDDP2`. It owns cursor and frame updates. |
| Cluster controls → MMI | `CombiMenu.keyTurned(WheelButtonEvent)`, `keyPressed(KeyEvent)` and `keyReleased(KeyEvent)` | The stock menu processes wheel movement and confirms with HMI key code `20`. The press is dispatched to the focused `MenuItem` only when enabled and the menu's cursor conditions allow it. |
| MMI → route guidance | `ClusterService` and KOMO (`DSIKOMOView.setRouteInfoElement`) | Maneuver, distance and other route guidance data. See [CarPlay](CarPlay.md#turn-arrows-on-the-a6a7-head-up-display) for the existing bridge. |
| MMI → map picture | `GfxStreamController`, then H.264 over MOST | The stock MAP picture uses context 73. The video path is separate from the menu and guidance. |

Widget ID `5` is not bound to choice model `40112`. Only the factory Map row
dispatches OEM choice `2`. A local player worker serializes source commands;
the HMI waits for the observed source off its event thread. If the player
cannot confirm a display mutation, it stops accepting source commands for that
player instance. Recovery checks the current bindings and the MAIN and camera
views. If it cannot verify a return to the Audi binding, the player reports an
unconfirmed exit so the supervisor cannot treat the stop as clean.

The physical check is **AA → Audi → AA** and **CarPlay → Audi → CarPlay**, each
in one phone session, including a wait on the Audi map with the main MMI view
active. Check continued Android Auto acknowledgements, CarPlay video, and
disconnect recovery. With phone guidance enabled, check the HUD during both
switches, with and without an active Audi route. For CarPlay with
`CLUSTERMAP_CARPLAY_GFX_KEEP=1`, the watcher can also move the OEM view from
Route Map to Map while CarPlay streams and restores the previous view after it
stops.
