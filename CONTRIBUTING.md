# Contributing

## Where the project stands

This started as one owner wanting the phone's map on the cockpit of one Golf.
That car works, and has for a while. Since then it has grown to VW, SEAT,
Skoda and Audi units across several firmware versions, almost entirely
through owners sending logs and photos from their own cars. Thank you, every
one of you.

It is still maintained, but more slowly: one person, with a day job, a few
times a week rather than every day. Releases come when something new has been
confirmed on a car, not daily. What would help most now is **contributors who
change the code directly**: people who port their own firmware, fix what they
find, and send pull requests. If that could be you, the rest of this page is
for you.

## Ways to help

| You have | You can |
|---|---|
| A car where it works | Test new releases, and answer questions from owners of the same make in the issues |
| A car that is not supported yet | Port it yourself: see [Port your own car](#port-your-own-car) below |
| A bug or an idea | Open an issue with your car, firmware train, what you did, what you saw, `update_result.txt` and the `run_logs` folder; or better, a pull request |
| Time and curiosity | Pick something from the open issues (CarPlay zoom from the steering wheel, turn arrows for CarPlay, the hardware decoder) |

Write in any language you like. Logs and photos need no translation.

## Use an AI assistant

Much of this project was written and debugged with an AI coding assistant:
reading disassembly, comparing logs, writing installer scripts. You don't need
to be a reverse engineer to port a firmware. You need patience, your unit's
files and a good assistant. Give it this repository, your `porting_*` folder
and `docs/Development.md`, and ask it to work through the steps below with
you. Check what it tells you against the logs: the hook's own checks are
there for exactly that.

## Forks and pull requests

Work in your own fork. When something works on your car, open a pull request
against `main`:

- **One topic per pull request** (a firmware profile, a fix, a doc change).
- **Say what car it ran on:** make, firmware train, what you tested (map up,
  route started, phone unplugged and replugged), and paste the relevant log
  lines.
- **No firmware files:** `gal`, `libautoreceiver*.so`, `libairplay.so`,
  `lsd.jxe` and the like are Volkswagen/Harman binaries. Never commit or
  attach them; share them privately if someone needs to look.
- **Follow the [rules below](#rules-for-every-pull-request)**; they are
  checked on every pull request. Comments explain *why*, with the issue
  number that showed it.

Build with `./build_local.sh` (Docker, the QNX 6.5 toolchain image; start
Docker first). The release zip lands in `dist/`.

<a id="rules-for-every-pull-request"></a>
## Rules for every pull request

Each rule below comes from something that went wrong on a real car. Every
pull request runs **Unit script checks** (`.github/workflows/lint.yml`), and
a release build runs the same checks plus the unit simulator. Run them
yourself before you push:

```sh
sh tests/regression_guards.sh            # the numbered guards quoted below
python3 tools/check_scripts.py dist/sdcard/ClusterMap
python3 tools/unit_shell_lint.py scripts greenmenu carplay
./build_local.sh all && ./build_local.sh simtest   # build + unit simulator
sh tests/<your add-on>_logic_test.sh     # if you touched a Java add-on
```

### 1. Check, then back up, then write (guard 14)

Nothing is written to the unit (`/mnt/app`, `/mnt/system`) until both
partitions have taken a test write (`can_write`), there is room on them and
on the card (`free_kb`), and the untouched config is saved on the card and
on the unit. A failure before that point must leave the unit as it was and
say so. Put any new write **after** the backup block in `enable_hook.sh`,
next to the existing ones.

The only exception is the menu screen `cluster-map.esd`, which the SD update
itself copies into `/mnt/app/eso/hmi/engdefs/` before our scripts run. The
update may copy nothing else (guard 14 checks `tools/make_metainfo.py`).

### 2. Everything you add, the uninstall removes

Leave a marker for what you add (`/mnt/app/eso/hmi/lsd/.aacluster_<name>_added`
and the like) and remove it in `disable_hook.sh` / `greenmenu/GEM/uninstall.sh`.
The uninstall never removes a file the config still loads, and it must work
from any half-installed state. Add a scenario to `tests/unit_sim/scenarios.sh`
if your change adds a new state.

### 3. The unit's shell and commands

The unit's shell is **pdksh 5.2.14** and its toolbox is small. Read
[Unit-shell.md](docs/Unit-shell.md); the short version:

- **Not on every unit:** `printf`, `tr`, `cmp`, `diff`, `seq`, `cut`, `sort`.
  Use `awk` and `sed` instead, and use one of these only inside
  `if command -v TOOL` (`check_scripts.py`). The commands every unit has
  are listed in [Unit-shell.md](docs/Unit-shell.md#commands).
- `expr` is there, but it exits 1 when the result is 0, which stops a
  `set -e` script: write ``N=`expr $N + 1` || :`` or use `awk`.
- `grep` takes `\|` as plain text: use `grep -e A -e B`.
- The installer runs under `set -eu`. Never end a block (if, case arm, loop,
  `{ }`) with `A && B`; no `! cmd` as a statement; `${1+"$@"}` instead of
  `"$@"`; `echo` expands backslashes (`unit_shell_lint.py` E1-E8; E8: no function named like a shell alias, such as `stop` or `type`).
  The linter and `check_scripts.py` are the same file in mib-settings: change both.
- `/tmp` is RAM (`/dev/shmem`): files only, no `mkdir`, no `rename`, in
  scripts and in C alike: write a file in place (guard 21, #169).
- `df` output differs between units, and a read-only image inside
  `/mnt/app/eso/lib` shows as 100 % full: pick a `df` line by its mount
  point (`free_kb` in `scripts/lib_app_mount.sh`), never by position.
- `/mnt/system` is tiny (about 2 MB, often under 600 KB free). Large files
  go on `/mnt/app`.

### 4. The card is not always `/fs/sda0` (guard 2)

The package runs from SD slot 1, SD slot 2 or USB (`/fs/sda0`, `/fs/sdb0`,
`/fs/usb0`...). Find files from where the script runs: `$CARD_ROOT` in the
installer scripts, `$PKG` in the green menu (`greenmenu/GEM/common.sh`).
Every `/fs/sda0` in the code is counted in `tests/sda0.allow`. Menu entries
in `cluster-map.esd` use `/fs/sda0` by convention (the install rewrites them
to the real card); a new one there means changing the count, after reading
the line. Anywhere else, `/fs/sda0` is only allowed as a fallback after the
real path.

### 5. Every log in `/tmp` has a size cap (guard 12)

`/tmp` is the unit's RAM, shared with everything the car runs. A log there
starts over past a cap (64 KB for add-ons, 1 MB for a player), and its name
goes in `LOGS_CAPPED` in `tests/regression_guards.sh` together with a check
for the cap. That is the one kind of change to the guard file that is fine
in a pull request; don't change a guard to make it pass otherwise.

### 6. No personal data in logs or commits

Logs get attached to public issues. No addresses, road names, routes,
caller names or full phone numbers (log "given" and the last 3 digits), no
VINs. Never commit run logs, state files, porting folders or photos with a
VIN. Anything Save logs copies from the unit that can carry the VIN or the
SIM's IMSI is blanked as it is collected: the Java start-up line in
`pidin ar` has both (`-DmyAudi.VIN=`, `-DmyAudi.IMSI=`; guard 18).

### 7. Off by default; on for a train once a second car has run it

A new feature ships **off** (its line commented out in
`config/gal_dualscreen.conf`), however well it works on your car. When a
second car on the same firmware train has run it, it can become that
train's default through a word in `config/profiles.conf`. A change for one
car must not change anything for the others (guard 4). The words that change
a default (`hwdecode`, `hd1080`, `aacover`, `makewindow`) are pinned to their
trains in `tests/regression_guards.sh`: adding a train to one needs that
train's car test.

The on-screen settings page (mib-settings, its own repository) goes on only from
its green menu switch, never from an install or update (guard 19). Change it in
that repository; here only the pinned build moves (`thirdparty/mib-settings/PINS`).

### 8. Java add-ons

- Built for the unit's JVM (class version 46, frames stripped), through the
  add-on's `build.sh`; checked against each train's `lsd.jxe` before the
  installer offers it.
- Only the jars listed in `scripts/lsd_jar.sh` may be prepended to an
  `lsd.sh`; prepending puts a jar ahead of the car's own classes.
- A class that replaces one of the car's must still work when your other
  jars are not loaded: call into them by reflection or inside
  `try { } catch (Throwable t) { }`. A missing class is an `Error`, which
  `catch (Exception)` does not catch.
- Change the car's objects (widgets, models, pop-ups) only on the HMI
  thread (`Hmi` / `HmiJob`, #260).
- A feature that is off polls at most every 2 s.
- The unit's Java (J9) has no `StringBuilder`, and a modern `javac` turns
  `"text" + value` into one, so the build refuses the class. Join strings
  with a small helper or an explicit `StringBuffer`, so the add-on builds with
  any JDK, not only JDK 8.
- No paths from your own machine in build scripts: frames are stripped
  with the JDK's own ASM (`java --add-exports
  java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED tools/StripFrames.java`),
  as `build_local.sh` does, so the build runs anywhere with Docker and a JDK.

### 9. What not to commit

- **No firmware files**, and nothing copied out of them: `gal`,
  `libautoreceiver*.so`, `libairplay.so`, `lsd.jxe`, and no classes taken
  from them, patched or not. Write your own class from source instead.
- **No build output:** `.class`, `.jar`, `dist/`, `build/`.

### 10. Menu, settings and docs

- Every script a menu entry names must exist (guard 5); a new green-menu
  setting goes in `scripts/menu_switch.sh`'s list.
- A new feature gets a row on [Features](docs/Features.md) with an
  `<a id>` anchor. Don't rename an existing anchor: replies link to them
  (guard 15, `docs/anchors.txt`).
- A new switch, setting or menu screen is also on [Settings](docs/Settings.md)
  in the same pull request (rule 20).

### 11. Stacked pull requests

If one pull request builds on another, base it on that one (one line:
A, then B on A, then C on B), not side by side on the same base. Two that
change the same lists from one base can't both be merged without
hand-merging your code.

### 12. Video sizes are even

Every frame size offered to a phone (the Android Auto frame, CarPlay's
display) is even in both directions; the safe area inside it may be odd. An odd one, such as the Audi
1440x455 window offered as it is, made the iPhone end every CarPlay session
before the first picture (#157, #277, #301). The installer rounds CarPlay's
frame down to even sizes; a guard keeps it that way.

### 13. Train lines without the re-release suffix (guard 16)

A `train` line in `config/profiles.conf` matches any unit train that
contains it. Write `MHI2_CN_AU57x_K1006`, not `MHI2_CN_AU57x_K1006_2`: the
same firmware reports itself with and without `_2`, and a line with the
suffix missed the units without it (#279).

### 14. The third-party jars stay in git

`thirdparty/` holds licensed jars from other projects (VCAndroidAuto and
its music and turns builds, NavActiveIgnore): every release ships them, and
without them Android Auto has no cockpit interface. Rule 9 is about files
taken from the car's firmware and about build output, not these. Don't
delete them or add `*.jar` to `.gitignore`. `build_local.sh` and
`tools/verify_release.py` stop when one is missing.

### 15. Work that must run in every mode (guard 17)

With focus control on (the default) the hook's ACK thread is never started.
Anything every setup needs, such as the view poll behind the view button
and the green menu, must also run where every mode passes: in
`routeMessage`, rate-limited. v1.2.21 moved the view poll to the ACK thread
only, and views stopped switching (#253).

### 17. A refused picture never flips the cockpit to the stock map and back (guard 20)

When the unit's decoder refuses a picture (`GAL_PLAYER_NVSS_SURVIVE`,
#169), the player keeps the last picture and waits for the next keyframe.
If it gives up, it switches to the stock map once and that map stays: it
never shows the stock map for a moment and comes back, which would be
jarring while driving. The setting stays off by default until car logs show
it working. The decision logic lives in `player/nvss_refused.h`, and
`tests/nvss_refused_test.c` tests it against the phones' keyframe patterns
from testers' logs. Change the two together. The same goes for
`GAL_PLAYER_NVSS_SPLIT` (`player/nvss_split.h`, `tests/nvss_split_test.c`):
every piece must fit the decoder's 512,000-byte input buffer.

### 18. Every log event has a meaning (tests/log_dictionary_test.sh)

A new `event=...` line in `src/` needs a row in `docs/log_meanings.tsv`
(meaning, what to check), and `docs/Logs.md` is regenerated with
`python3 tools/log_dictionary.py`. The build refuses otherwise. Agents and
helpers read owners' logs with that page, so keep the check column practical.

### 19. Say when a setting counts, as the logs show it

A green-menu switch (`menu_switch.sh` WHEN) or a settings-page row (`apply`)
names the moment the program that reads it reads it again. The hook and the
player read `gal_dualscreen.conf` at every phone connection (a new gal per
connection), so their settings are `phone` / `connect`, not "reboot". Only a
value read by a program that runs the whole time (CarPlay, the HMI) or by the
unit's launcher (`smartphone_integrator.json`) needs a reboot. Check it in a
car log before choosing. FAQ: [no-reboot](docs/FAQ.md#no-reboot).

### 20. The green menu, the settings page and the docs list the same things (guard 22)

What an owner can switch in one place must be findable in the others.
`python3 -I tools/menu_docs_check.py` checks the first line below; a card build
with the settings page checks the rest.

- Every green-menu switch and every `ClusterMap...` screen is on
  [Settings](docs/Settings.md).
- Every switch and button is also on the [settings page](docs/SettingsPage.md)
  (`apps/mib-cluster-map.msd` in
  [mib2h-settings](https://github.com/MacsInSpace/mib2h-settings)), or in
  `GREEN_ONLY` in the check with the reason. If you don't have that repo, say
  so in the pull request and we add the row.
- Android Auto and CarPlay are equals, in the menu and on the page: a setting of
  one goes in its own group, and neither has a place the other lacks.
- Every row on the page works from the page: no grey rows, no card. If a line in
  the settings file isn't enough, add the key to `scripts/apply_setting.sh` (the
  row's `writer`) and to step 4c of `tests/unit_sim/scenarios.sh`.
- A row that only works on some units says so (`only`, `needs`), and a new
  `needs` word is written by the installer (`CLUSTERMAP_HAS`).

### 21. Say what differed between firmwares

If a class, id, file, command or screen turned out to be different (or the
same) on another firmware than you expected, write it in the pull request:
which trains, what differed, how you noticed. We keep these in our firmware
notes, so the next port starts with the answer. Names and numbers only, no
firmware files or code from them (rule 9).

## Port your own car

A port is a set of numbers, a "profile", that tells the hook where things
are in your unit's Android Auto program (`gal`). Most units of the same
generation share the rest. The whole port is usually one line in
`gal_dualscreen.conf`, tried without rebuilding anything.

### 1. Collect your unit's files

Put a release on the SD card, move `COLLECT.txt` from the folder
`to only check compatibility, move this file up one folder` up into
`ClusterMap`, and run the update. Nothing is installed. The card then holds
`ClusterMap/porting_<your train>/` with `gal`, the Android Auto receiver
library, `info.txt` and the display manager's tables. These files stay with
you; don't post them.

### 2. Check the receiver library

The receiver is `libautoreceiver.so` (MIB2.5) or `libautoreceiver_qnx.so.1`
(older MIB2 High, VWG11 and Audi AUG22). Compare its SHA-256 with the two the
hook knows:

| Receiver | SHA-256 starts | Units |
|---|---|---|
| `libautoreceiver.so`, 1,067,402 bytes | `b04cb5cf` | VW P4521 and every working VWG13/SEG11/SKG13 unit so far |
| `libautoreceiver_qnx.so.1` | `c4b06d69` | VW K3342, Audi K3346 |

Identical means every offset the hook uses is already verified. Different
means step 4 has more to check (the table in `docs/Development.md`, "Adding
a firmware").

### 3. Let the tool propose a profile

```sh
pip install capstone
python3 tools/find_profile.py porting_X/gal porting_X/libautoreceiver.so MHI2_ER_XXXXX_Pxxxx
```

It prints the fingerprint addresses, the handler constructor it found, and a
ready `GAL_PROFILE_TRIAL=` line. It stops when something is missing or when
it finds more or fewer than one candidate.

**If it finds no constructor** (an older `gal`, as on S2125): find the GOT
slot that holds the address of `_ZTVN3gal25CVideoSinkCallbackHandlerE`. The
functions that load from that slot are the two destructors and the
constructor; the constructor is the one that is not a destructor. Its call
site gives the size passed to `operator new` and the arguments.
`tools/armre.py <file> dis <symbol-or-0xaddress>` disassembles any function.
This is where an AI assistant earns its keep.

### 4. Check what the tool cannot

`docs/Development.md`, section "Adding a firmware", lists every field and how
to confirm it in the disassembly. Also read `info.txt`:
- `dmdt gd` should list the cockpit map window `33` and its size;
- the context it sits in should be listed (70 on VW/SEAT/Skoda, 72 on Audi A4).

Different values go in `gal_dualscreen.conf` (`GAL_PLAYER_WINDOW`,
`GAL_VC_CONTEXT`).

### 5. Try it on the car

Add the line to `ClusterMap/gal_dualscreen.conf`, install, reboot, put the
cockpit in map view, connect the phone and start Google Maps. The hook
checks the profile against the running `gal` before using it, and leaves
Android Auto stock if it does not match.

In the logs (green menu > ClusterMap > **Save logs to SD**, before
rebooting), look for:

```text
firmware.trial result=selected
firmware.verify result=success
secondary.register result=success
render: first frame drawn                (stream-player.log)
cluster switched to the player           (stream-player.log)
```

Then start a route. If the cockpit replaces the map with "navigation active
on the mobile device", the unit needs NavActiveIgnore
(`CLUSTERMAP_ADD_NAVIGNORE=1`). It edits the script that starts the centre
screen, so check SSH works first. On the older VWG11 generation it has
broken Android Auto, so it is never added there (see #28, #39).

If anything goes wrong: green menu > ClusterMap > **Uninstall and restore
original state**, or move `UNINSTALL.txt` up one folder and run the update
again.

### 6. Send it back

Once it has survived a drive, open a pull request that adds your profile to
`k_profiles[]` in `src/firmware_profiles.h` and your train to
`SUPPORTED_TRAINS` in `greenmenu/GEM/common.sh`. Include the tool output
and the log lines above. Your car then works out of the box for the next
owner with the same firmware, and the list of working cars in the README
grows by one.

## The CarPlay side

The CarPlay map uses [harman-f's open hook](https://github.com/harman-f/mhi2_altscreen_carplay)
(`thirdparty/mhi2_altscreen_carplay/`, GPL-3.0); see `docs/CarPlay.md`. A
different `libairplay.so` can be tried with `CLUSTERMAP_CARPLAY_TRIAL`; the
hook checks every function it patches. [luka-dev's MHI2Q project](https://github.com/luka-dev/mib2q-carplay-rgi)
has solved several things this project has not yet (steering-wheel zoom,
turn arrows in the dials) and is the best reference for them.
