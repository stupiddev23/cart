# Cart

A [Meteor Client](https://meteorclient.com) addon that automates cart PvP. Two modules, one keybind each:

- **Insta Cart** (`insta-cart`) - draws a Flame bow, releases it at full charge and puts a rail and a TNT minecart where the arrow is going to land.
- **Crossbow Cart** (`crossbow-cart`) - places a rail and a TNT minecart, lights a fire block in the arrow's path and shoots the cart with a loaded crossbow.

Both live in their own **Cart** category in the Meteor GUI.

## Requirements

| | |
|---|---|
| Minecraft | 26.3 |
| Meteor Client | 26.3 |
| Fabric Loader | 0.19.5 or newer |
| Java | 25 |

Versions live in [`gradle/libs.versions.toml`](gradle/libs.versions.toml). Change `minecraft` and `meteor` there to build for another version.

## Build

```bash
./gradlew build
```

The jar lands in `build/libs/cart-1.0.0.jar`. Put it in `.minecraft/mods` next to `meteor-client`, with Fabric Loader and Java 25 installed.

## Bind a key

Meteor's GUI is opened with **Right Shift** by default.

1. Open the GUI and go to **Modules**, then the **Cart** category.
2. Click **Insta Cart** (or **Crossbow Cart**) and use its **Bind** widget, then press the key you want.
3. Close the GUI. The module is one-shot: press the bind, it runs the whole sequence, then switches itself off.

The modules are unbound by default so they never steal a key you already use.

## What you need in your hotbar

**Insta Cart**
- a bow with **Flame** (without Flame the cart will not ignite - the module warns you)
- arrows
- rails
- TNT minecarts

**Crossbow Cart**
- a **loaded** crossbow
- rails
- TNT minecarts
- flint and steel

Rails, carts and flint and steel are taken from the hotbar (offhand works too). Nothing is moved out of your inventory, so keep them on your bar.

## How it works

1. **Spot.** With `target` on **Enemy** it looks for the closest player, scans the blocks around their feet and picks the closest cell that has a sturdy block below it, room for a rail and a cart, no entity standing in it, line of sight from your eyes, and that is both within reach and outside your `self-distance`. With `target` on **Look** it uses the block you are aiming at and puts the rail on top of it. Insta Cart picks the spot again at the moment the bow reaches full charge, so a player who moved while you were drawing still gets carted where they are.
2. **Aim.** The ballistic solver simulates real arrow physics (`velocity *= 0.99`, `velocity.y -= 0.05` per tick) and picks the flat solution that reaches the cart in one or two ticks, so the arrow arrives exactly where the cart goes.
3. **Place.** The rail and the cart are placed in the same tick, with the cart packet pointing at the rail cell. A human needs two hotbar switches, two clicks and the reaction time after the shot; this does both in the tick the bow is released, which is what makes an insta cart possible at close range.
4. **Crossbow.** Once the setup is confirmed by the server it puts fire in the cell the arrow crosses right before the cart (lit by clicking the block below it, or a neighbouring block when there is no floor), waits for the fire, then shoots the crossbow through the flame.

Rotations are sent to the server only (`rotate` on by default) and your player's own yaw is put back straight after each interaction.

## Settings

| Setting | Default | What it does |
|---|---|---|
| `rotate` | on | Server-side rotate towards the spot and the shot |
| `swap-back` | on | Restore your selected hotbar slot after each item use |
| `place-range` | 4.5 | Max distance from your eyes to place the rail, cart and fire |
| `target` | Enemy | `Enemy` = next to the closest player, `Look` = the block you aim at |
| `enemy-range` | 6.0 | How far to search for a player |
| `cart-distance` | 2.0 | Max distance between the cart and the target |
| `self-distance` | 2.0 | Never place a cart closer than this to yourself (0 disables) |
| `confirm-timeout` | 20 | Ticks to wait for the server to confirm a placement (Insta Cart caps this at 10, the arrow is already in the air) |

## Limits and warnings

- **Carting hurts.** A TNT minecart explosion does not check who lit it. `self-distance` keeps the cart away from your feet, but at close range you will take damage - raise it if you keep popping your own totem.
- **Line of sight is required.** If a block is between your eyes and the spot, the module refuses instead of wasting a cart.
- **The server has the last word.** If an anticheat, a plugin or lag rejects a placement, the module reports it in chat. Insta Cart cannot retry, the arrow is already gone; Crossbow Cart retries the cart once and then gives up before wasting the crossbow bolt.
- **No inventory management.** Items must be in the hotbar, and a crossbow must already be loaded.
- **Enemy mode is not a prediction.** The spot is picked again the moment the bow is fully charged, but the cart still explodes where the player was at release - a step during the arrow's one or two tick flight is enough to dodge the blast.

## Verified

- Builds cleanly against `meteor-client` 26.3 / Minecraft 26.3 with Fabric Loom 1.18.4 (`./gradlew build`).
- The ballistic solver was checked numerically against the vanilla arrow tick: 70 out of 70 shots, bow and crossbow speeds, from 1.5 to 4.5 blocks away and with the cart from 0.2 to 3.2 blocks below your eyes, land inside the minecart hitbox.
- Not tested in a running game - there is no Minecraft client in the build environment. Cart PvP timing in real fights (ping, anticheats, knockback) is the part you will have to try on a server.
