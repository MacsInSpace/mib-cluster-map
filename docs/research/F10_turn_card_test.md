# F10 parked test: hide Android Auto's turn card on the cockpit map

Branch `f10-turn-card` (on v1.2.16). Golf P4521, parked, engine running or ignition on.
Phone: Android Auto 17.3 or newer (Settings > Apps > Android Auto > version).

## What it does
- `GAL_DUALSCREEN_AAP_MAJOR=4`: the unit asks for protocol 4.5 instead of 1.5 (minor stays 5).
  The phone reads the next line only from 4.3 up.
- `GAL_SECONDARY_HIDE_TURN_CARD=1`: the cockpit's video setup adds two bytes, `28 05`
  ("the car shows its own turn card"). Android Auto should then tell the map not to draw its card.
- Both lines are commented out in the shipped config, so the build is otherwise identical to v1.2.16.

## Before you go
1. Copy the branch package to the card. Keep `GAL_SECONDARY_UI_THEME=0` (with theme 2 the setup
   is 16 bytes and won't fit 800x480's 15; the log would say `reason=too_long`).
2. Install as normal, check Android Auto and the cockpit map work as on v1.2.16. Save logs (A).

## Step 1: version only (does Android Auto still connect at 4.5?)
1. Remove the # from `GAL_DUALSCREEN_AAP_MAJOR=4` only. Install over the top, reboot.
2. Connect the phone. Centre screen working? Cockpit map? Start a route: arrows, music, voice?
3. Save logs (B). If Android Auto does not connect, put the # back, install, and stop here:
   that's the answer (this unit can't claim 4.x), and log B shows how far it got.

## Step 2: the turn card
1. Remove the # from `GAL_SECONDARY_HIDE_TURN_CARD=1` too. Install, reboot, connect.
2. Start a route in Google Maps. On the cockpit map, look for the turn card
   (the green/blue box with the next turn). Gone? Smaller? Unchanged? Photo please.
3. Same with Waze if you have it (the request in #235 is Google Maps; #224 asked for both).
4. Save logs (C).

## Afterwards
Put the # back on both lines and install, so the car is on stock 1.5 again.

## What to look for in the logs (`gal_hook.log`)
- `event=init ... aap=4.5 hide_turn_card=1` (settings read)
- `event=aap.version result=sent major=4 minor=5` (what the unit asked)
- `event=aap.version_response major=? minor=? status=0` (what the phone agreed: 1.7 or 6.1 expected)
- `event=turn_card.hide result=sent` (or `skipped reason=too_long`)
- Anything new after the version line: errors, disconnects, `-253` on NavigationStatus.
