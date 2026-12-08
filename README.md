# Cart

A [Meteor Client](https://meteorclient.com) addon that automates cart PvP. Two modules, one action bind each:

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

The jar lands in `build/libs/cart-<version>.jar`, named after `mod-version` in the same file. Put it in `.minecraft/mods` next to `meteor-client`, with Fabric Loader and Java 25 installed. Delete any older `cart-*.jar` first: two jars with the same mod id stop the game from loading. On 1.3.5 to 1.3.7, take 1.3.8 or newer: those builds could reject a cart spot next to a dropped item.

## Bind a key

Meteor's GUI is opened with **Right Shift** by default.

1. Open the GUI and go to **Modules**, then the **Cart** category.
2. Click **Insta Cart** (or **Crossbow Cart**), find **action-bind** in its settings and press the key you want.
3. Close the GUI. That bind is the action: it runs the whole sequence straight away and does not turn the
   module on. The module's own **Bind** widget is left free; if you bind it, it still works as a one-shot
   toggle.

Both modules ship with an action bind: **G** for Insta Cart and **H** for Crossbow Cart. A config from an older
version is migrated when it loads - the old toggle bind on that key is dropped, so the key only fires the cart.

## What you need in your inventory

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

Everything is taken from anywhere in your inventory - hotbar, offhand or main inventory. Whatever is not already on your bar is swapped into a hotbar slot for the run and swapped back afterwards, so there is nothing to arrange beforehand; if the bar is full it borrows the last slot that is not in use and still puts it back. Arrows are read straight from your inventory.

With **`shield`** on, the module also takes a full block from your inventory. Any full cube will do, from
anywhere - TNT is never picked, and the block that is placed stays where it lands. **`shield-mode`** chooses
which list decides the block: **Whitelist** (the default) places only a block on `shield-whitelist`, tried in
list order (the first one it can place wins), and an empty whitelist means any full block; **Blacklist** places
any full block that `shield-blacklist` does not name. The list you are not using is hidden in the settings but
keeps its contents, so switching back does not lose it. A missing block is not fatal: the cart still fires,
with a warning, and the module also says so when the shot leaves no cell clear of the arrow.

## How it works

1. **Spot.** With `target` on **Enemy** (the default) it looks for the closest player, scans the blocks around their feet and picks the closest cell that has a sturdy block below it, room for a rail and a cart, no entity standing in it, line of sight from your eyes, that is both within reach and outside your `self-distance`, and prefers a spot whose arrow line is not blocked by a player or mob. Nobody in range is not a problem: it falls back to the block under your crosshair instead of failing. With **Look** it always uses the block you aim at: the rail goes into that cell, or on top of it when the block is solid. Insta Cart picks the spot again at the moment the bow reaches full charge, so a player who moved while you were drawing still gets carted where they are.
2. **Clear.** Grass, flowers and bushes in the cart's cell or along the arrow's path are broken with a click before anything is placed, so a spot is never refused just because it is overgrown (at most eight plants per run; crops are left alone).
3. **Aim.** The ballistic solver simulates real arrow physics (`velocity *= 0.99`, `velocity.y -= 0.05` per tick) and adds the movement the arrow inherits from you (`Projectile#shootFromRotation`, the position change of the tick it is released in, not the client velocity), then only accepts a pitch whose tick segment actually crosses the cart's hitbox and centres it - so running, strafing and falling no longer throw the shot off. It is solved after the tick's movement, so landing and jumping on the shot tick cannot throw it off either. The bow is released one tick past full charge so a server clock a tick behind cannot turn the shot into a weaker 19 tick draw.
4. **Place.** The rail and the cart are placed in the same tick, with the cart packet pointing at the rail cell. A human needs two hotbar switches, two clicks and the reaction time after the shot; this does both in the tick the bow is released, which is what makes an insta cart possible at close range.
5. **Crossbow.** The rail and the cart go down in the tick the bind is pressed, and the flame and the bolt go out together in the tick the server confirms the cart: the flint packet is applied before the crossbow packet, so the arrow leaves into fire and nothing waits for its own round trip. The cell comes from the arrow's real arc, not from the straight line to the cart, so the flame is on the path even when you shoot down at an angle, and it is solved from the release tick's movement, so it is the cell that exact shot crosses.
6. **Shield.** With `shield` on, a full block goes down between you and the cart in the same tick the arrow leaves, so it is normally in place before the blast, and it says so in chat when it cannot place one. Vanilla scales explosion damage by how much of you the blast can see, measured with a grid of sight rays from the blast to your hitbox, so the cell picked is the one that cuts the most of those rays. Every cell is checked against the arrow's own path first (a block within a tenth of a block of the shot is refused, or the arrow would stop and the cart would never explode); when the shot crosses every cell that would help, nothing is placed rather than wasting a block. The block itself comes from the list `shield-mode` selects: the first `shield-whitelist` entry it can place (with an empty whitelist, any full block), or in blacklist mode any full block not on `shield-blacklist`.

Rotations are sent to the server only (`rotate` on by default) and your player's own yaw is put back straight after each interaction.

## Settings

| Setting | Default | What it does |
|---|---|---|
| `action-bind` | G / H | Runs the cart sequence immediately, without turning the module on |
| `rotate` | on | Server-side rotate towards the spot and the shot |
| `swap-back` | on | Restore your selected hotbar slot after each item use (stacks moved in from your inventory are always put back when the run ends) |
| `place-range` | 4.5 | Max distance from your eyes to the rail cell, measured to the block rather than its centre; never less than your placement reach (your block reach plus one block), so Meteor's **Reach** extends it past this value |
| `target` | Enemy | `Enemy` = next to the closest player, or your crosshair when nobody is near; `Look` = always the block you aim at |
| `enemy-range` | 6.0 | How far to search for a player |
| `cart-distance` | 2.0 | Max distance between the cart and the target |
| `self-distance` | 2.0 | Never place a cart closer than this to yourself (0 disables) |
| `shield` | off | Place a full block between you and the cart in the shot tick, in the cell that cuts the most of the blast's sight rays; uses a full block from your inventory and says so when no cell is clear of the arrow |
| `shield-mode` | Whitelist | Which shield list decides the block: `Whitelist` places only a block on `shield-whitelist`, `Blacklist` any full block that `shield-blacklist` does not name; the other list is hidden but kept |
| `shield-whitelist` | empty | Whitelist mode: only these blocks, tried in list order (the first one it can place wins); empty means any full block |
| `shield-blacklist` | empty | Blacklist mode: blocks the shield never uses |
| `confirm-timeout` | 20 | Ticks to wait for the server to confirm the cart before giving up (Insta Cart caps this at 10, the arrow is already in the air) |

## Limits and warnings

- **Carting hurts.** A TNT minecart explosion does not check who lit it. `self-distance` keeps the cart away from your feet, and `shield` puts one block in the blast's way, but a close cart at your own level often leaves the arrow's line across every cell that would help, so there is often no block to place. Raise `self-distance` if you keep popping your own totem.
- **The shield is one block.** It cuts the sight rays it covers, not the whole blast, and it uses the first block the selected list allows: in whitelist mode the first whitelisted one it can place (with an empty whitelist, the first full block it finds), in blacklist mode the first full block it finds that is not listed. It always goes in a cell touching you, so `place-range` and `self-distance` do not apply to it. A cart right next to you on the same level usually gets no shield: the shot crosses every cell that would help, and the module says so instead of wasting a block. The pick counts the rays a block would cover, including any a wall already covers, so behind cover the block can be redundant. The server has the last word on the placement like any other, so a rejected block is not retried and the cart still fires.
- **Line of sight is required.** If a block is between your eyes and the spot, the module refuses instead of wasting a cart. When it picks a spot next to a player it also checks the arrow's arc, not just the straight line, and prefers a spot the arc actually reaches.
- **Reach is only as good as the server.** Meteor's Reach raises your block reach and the module places that far, but a server that does not take the client's reach (Meteor notes Paper does not) still rejects the placement.
- **The server has the last word.** If an anticheat, a plugin or lag rejects a placement, the module reports it in chat when it can see the result: the rail and cart are confirmed before the bolt, so a rejected cart costs no bolt, but the flame goes out unconfirmed in the shot tick, so a rejected flame is not reported and the bolt is spent. Insta Cart cannot retry, the arrow is already gone; Crossbow Cart retries the cart once and then gives up before wasting the crossbow bolt. That one confirmation is the only wait left in the crossbow sequence.
- **It breaks plants in the way.** Up to eight plants (grass, flowers, bushes) in the cart's cell and along the shot are clicked away each run; crops, torches, rails and anything that needs real mining time are left alone, and the spot is refused instead.
- **It does not reorganise your inventory.** Stacks it swaps into the hotbar are returned when the run ends, and a crossbow must already be loaded.
- **Enemy mode is not a prediction.** The spot is picked again the moment the bow is fully charged, but the cart still explodes where the player was at release - a step during the arrow's one or two tick flight is enough to dodge the blast.

## Verified

- Builds cleanly against `meteor-client` 26.3 / Minecraft 26.3 with Fabric Loom 1.18.4 (`./gradlew build`).
- The ballistic solver was checked numerically against the vanilla arrow tick, including the movement the arrow inherits: standing, sprinting, strafing, falling, landing and jumping, bow and crossbow speeds, carts 1.5 to 4.5 blocks away and up to 3 blocks above or below your eyes - 744 of 744 shots land inside the minecart hitbox, where the 1.1.0 solver landed 272 of its 408.
- The fire cell was checked with the same trajectory model over 2160 level and angled shots: every chosen cell is on the arrow's path, 2052 of them are within two cells of the cart (the rest are farther along the same path, which still ignites the arrow), and 494 of them are a different cell from the straight-line one the old code picked - those were the angled shots it missed.
- The shield cell picker was checked on 432 open-field geometries (three player offsets, carts from one block below to one block above, 1.5 to 4.5 blocks out, four directions, standing, strafing and falling): every chosen cell stays at least 0.1 blocks clear of the simulated arrow (checked independently by sampling the flight line), no cell touches the player's hitbox, and it is the cell cutting the most of the 45 sight rays vanilla samples. The block cut 3 to 39 of those rays (18.6 on average); in 193 of the 432 cases no cell was both clear of the arrow and useful, so nothing was placed. A cell with the arrow flown through it is refused and the next best cell is used instead. A wider search (three cells out on the same floor) never found a cell that cut more rays, and never found one at all in the cases the touching ring skipped. A pick takes a few tens of microseconds warm (7 to 25 µs across runs here), once per cart, and nothing when the setting is off.
- The whitelist and blacklist modes were checked without a game, 20 cases: in whitelist mode an empty list passes every block and a filled one passes only its entries, the blacklist is not consulted, in blacklist mode its entries are rejected and the whitelist is not consulted, the first usable block in list order is chosen and unavailable entries are skipped, a config saved before the choice existed picks blacklist mode only when it had a blacklist and no whitelist, and no check changes either list - 20 of 20.
- The aim solver was timed on a 120-shot mix (bow and crossbow speeds, 1.5 to 4.5 blocks, five movement states): typically about 7.5 times faster after the performance pass (6.3 to 8.7 times across repeated runs), 14 µs per solve against 105 to 123 µs before, with the same hits on every check below. The spot search asks the level for entities once per pick instead of once per candidate cell, raycasts ranked cells only until three are in sight, and a module that is not running does no per-tick work.
- The crossbow sequence was cut to one placement tick and one confirmation tick: the rail and cart are sent in the tick the action fires, the flame's own confirmation wait is gone, and the flame and the bolt leave together in the tick the cart is confirmed. The minimum was six ticks and two round trips, it is now two ticks and one round trip, and the remaining wait is what keeps a rejected placement from spending a bolt.
- Not tested in a running game - there is no Minecraft client in the build environment. Cart PvP timing in real fights (ping, anticheats, knockback) is the part you will have to try on a server.
