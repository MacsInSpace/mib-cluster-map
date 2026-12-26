# The settings page on the car's screen

Since v1.2.23 the card can add a page to the car's own menu where you change
the cluster map's settings by touch: no green menu, no editing on a computer.
It is **off until you switch it on**, and it is still a test: seen working,
saving included, on a VW Golf (`P4521`) and on an Audi A3 (`P5089`) and A4 B9
(`K3346`). On every other car below it has only been checked on a computer
against that car's firmware.

The page comes from a separate project,
[mib2h-settings](https://github.com/MacsInSpace/mib2h-settings), which other mods
can use too. For what each setting does, see [Settings](Settings.md).

- [Switch it on](#switch-it-on)
- [Where it is](#where-it-is)
- [What is on it](#what-is-on-it)
- [When a change counts](#when-a-change-counts)
- [Which cars](#which-cars)
- [Switch it off](#switch-it-off)
- [If something is wrong](#if-something-is-wrong)

## Switch it on

1. Install the cluster map first, and leave the card in the unit.
2. Green menu (hold MENU > `Testmode` > `Green Developer Menu`) >
   `ClusterMap` > `ClusterMapSupport` > **7. Settings page on the screen ON**.
3. Read the last lines. `ON after a reboot` means it is installed. `not made
   for this firmware yet` means your car isn't on the list below, and nothing
   was changed.
4. Hold the power button for 10 seconds to reboot.

## Where it is

| Car | Open it |
|---|---|
| VW, Skoda, SEAT | MENU, then the **Add-on settings** tile (a rocket) |
| Audi | MENU > Settings > MMI settings > **Add-on settings**, the last row |

Choose **Cluster map**, a group, then a setting. Picking a value saves it.

## What is on it

| Group | Settings and buttons |
|---|---|
| Android Auto | Map on/off, day/night, start-up splash, restart the map now, picture size, decoder and its check, keep the phone's map, less lag, keep the map during a route, keep the turn arrows |
| CarPlay | Map on/off, what it shows (map, turn card), where the turn card goes, keep the map during a route, speed limit, compass, arrival time |
| Android Auto: size and position | Map size (DPI), and moving the car and the cards down, up, right or left |
| CarPlay: size and position | Map size, and the same four moves |
| Help | Status check, save logs, collect files for porting, performance figures, settings page off |

Two more groups, **A6/A7 keys** and **A6/A7 media and calls**, are ready for
the Audi A6/A7 C7.5, but the page doesn't run on those cars yet: use the
[green menu](Settings.md#the-green-menu) there.

Less common ones are behind **Advanced**, the last row of a group.

**You only see what can work on your car.** The installer notes what it found
on the unit, and the page hides the rest: the decoder where it isn't known to
work, the turn arrows where that add-on doesn't fit, the CarPlay map where
the unit's CarPlay isn't a known build, the map insets per view unless you
have set them, and picture sizes that don't fit the cockpit. After an update
from a release before v1.2.24, install once for this to take effect.

If the **hardware decoder check** passes on a car whose decoder isn't listed,
switch the decoder on in the green menu (`ClusterMapAndroidAuto` > 10). The row
appears on the page after the next install.

**Every row works from the page, without the card.** A few change files on
the unit (CarPlay map on/off, CarPlay size, keep the map during a route with
Android Auto, keep the turn arrows). For those the page runs the copy of the
installer kept on the unit: it says "Applying", takes up to a minute, then
asks for a restart. Leave the car on meanwhile. If it doesn't finish, the old
settings are put back and the page says so.

**Numbers** go up or down by 1 or by 10 at a time. The four **Move** rows
set how much space the phone leaves free on that side: 0 is none, and a
larger number moves the car, the turn card and the arrival time further away
from it. The map itself always fills the picture, so on an empty road you may
see little change. The CarPlay numbers are in cockpit pixels. **Back to this car's tested values**,
the last row of each size group, undoes all of that group's changes at once.

**Buttons** (status, logs, checks) need the card in the unit. The page shows
the script's last line; the full text is in the green menu.

Only in the green menu: install, uninstall, switching to turn arrows without
the map, and the large porting collect.

## When a change counts

The page says so after saving. Most count the next time the phone connects;
**Restart the cluster map now** does that without unplugging. The
[FAQ](FAQ.md#change-setting) has the full list. Your choices are kept at the
next install, as with the green menu.

## Which cars

A car that isn't listed is refused, with nothing written.

| | Trains |
|---|---|
| Car-tested | VW Golf `MHI2_ER_VWG13_P4521`; Audi A3 `MHI2_ER_AU37x_P5089`; Audi A4 B9 `MHI2_ER_AUG22_K3346` |
| VW, not car-tested | `MHI2_ER_VWG11_K3342`, `K3332`, `P3301`; US `MHI2_US_VWG13_P3659`; China `MHI2_CN_VW48x_P0627`, `P0841`, `P1102` |
| Skoda, not car-tested | `MHI2_ER_SKG13_P4526`, `P4518`; `MHI2_ER_SKG11_K3333`, `K3343` |
| SEAT, not car-tested | `MHI2_ER_SEG11_K4522`, `P4193`, `P4517`, `P4709`, `P3302` |
| Audi A3, Q2, not car-tested | `MHI2_ER_AU37x_P4203`; US `MHI2_US_AU37x_K5512`, `P5107`, `P4219`; `MHI2_ER_AU276_P5088`; US `MHI2_US_AU276_P5083` |
| Audi A4 B9 family, Q7, not car-tested | `MHI2_ER_AUG22_P3241`, `K2156`, `K2161`; US `MHI2_US_AUG22_K3345`, `K3347`, `K2153`, `K2162`; China `MHI2_CN_AUG22_K0730` |
| Other Audi (`AU43x`, `AU62x`), not car-tested | `MHI2_ER_AU43x_P5098`, `K1074`; `MHI2_ER_AU62x_P5099`, `K3331`; US `MHI2_US_AU43x_P5124`, `P5180`, `K1075`, `K1083`; US `MHI2_US_AU62x_P5125`, `P5181`, `K2569`, `K2588` |

**Not yet:** the Audi A6/A7 C7.5 (`AU57x`, such as `K3663`), whose menus are
built differently, so its wheel, TEL, CAR and RADIO key settings stay in the
[green menu](Settings.md#the-green-menu); older VW and Skoda units (`K2158`,
`K0261`, `K2129`, `P2104`); Porsche.

If yours is listed as not car-tested and you try it, please tell us in an
issue how it went, with a photo of the page.

## Switch it off

Any of these, then reboot. The cluster map itself stays.

- On the page: **Help** > **Settings page OFF**
- Green menu: `ClusterMapSupport` > **8. Settings page on the screen OFF**

Each needs the card in the unit. If you installed the page from
mib-settings' own card, use that card to remove it.

## If something is wrong

Open an issue with your firmware train, a photo, and the logs (green menu >
`ClusterMap` > **Save logs to SD**, before rebooting).
