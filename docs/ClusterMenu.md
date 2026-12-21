# K3663 cockpit navigation menu draft

On the Audi A6/A7 C7.5 with a MOST cluster and K3663/MU1425, open the
Navigation tab on the cluster and press the left thumbwheel. The draft
appends an **Android Auto / CarPlay** row to both standard menus (with and
without an active Audi route). The row is disabled regardless of phone state.
There is no setting to enable it yet. The factory choices, including Map,
keep their existing actions.

## Build a private SD update

The normal release build leaves out the draft. To include it in a private
SD package, convert the stock K3663/MU1425 `lsd.jxe` using `jxe2jar.py`,
then provide the resulting JAR and use JDK 17+ on the host:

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

On success, `update_result.txt` reports the disabled row was installed.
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
JAR even if its startup entry was never added.

## Generate or test the overlay on its own

Run this on the host from the repository root with JDK 17+ (the host tool
uses the JDK's bundled ASM, like `tools/StripFrames.java`):

```sh
java --add-exports java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED tools/ClusterMenuOverlay.java /path/to/stock-lsd.jar /path/to/new/ClusterMapMenuDraft.jar
```

Use a locally converted stock `lsd.jxe` from K3663/MU1425. The generator
checks the exact stock `CombiScreenFactory.class` SHA-256, preserves its
class version and changes only `kombiNavMenu` and `kombiNavMenuActiveRG`
(screens 190141 and 190198). It refuses to overwrite an existing output.
Do not publish the stock input or generated overlay. J9 loading, rendering
and cursor behavior on the physical cluster have not been tested.

Run the host check with the overlay first on the classpath (`;` instead of
`:` on Windows). It invokes both factory methods and checks their row order,
the disabled state and the action's response to OK:

```sh
java -Xverify:all --class-path "/path/to/new/ClusterMapMenuDraft.jar:/path/to/stock-lsd.jar" tests/ClusterMenuTest.java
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

The draft appends widget ID `5` **without binding it to choice model
`40112`**. The stock row action has neither a choice nor an event to fire.
For a future interactive row, give it an owned `CombiAction` handler and
derive its enabled state from current projection availability. The handler
should request a switch from the active cluster-map owner; the menu should
not change stream routes itself or persist a new OEM choice. A queued
request is not an acknowledgement that the picture switched. The draft
implements no source selection, status bridge or phone commands.
