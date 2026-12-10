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

Meteor's GUI is opened with **Right Shift** by default. The module is the switch: while it is on, the action
key runs one cart per press, and while it is off the action key does nothing.

1. Open the GUI and go to **Modules**, then the **Cart** category.
2. Click **Insta Cart** (or **Crossbow Cart**) to switch it on. It does not place anything yet.
3. Find **action-bind** in its settings and press the key you want, or keep the default: **G** for Insta Cart,
   **H** for Crossbow Cart.
4. Close the GUI and press the action key. Each press runs one cart, and the module stays on afterwards.
5. Switch the module off to stop using it: the action key then does nothing, and a cart that is still running
   is cancelled.

To switch a module from the keyboard, put a key in its **Bind** widget (the one at the top of its settings).
That key only turns the module on and off; it does not place a cart, so keep it on a different key from
`action-bind`. If both use the same key, the module says so in chat (with `chat-log` on), because Meteor gives
the key to the module Bind first and the cart would never fire.

Both modules ship with an action bind: **G** for Insta Cart and **H** for Crossbow Cart. A config from an older
version is migrated when it loads - an old toggle bind on that key is dropped, so the key only fires the cart.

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
with a warning. A shield that goes down is reported with the cell it filled and the share of the blast's sight
rays it covers, and a shield that cannot go down says which step stopped it instead of failing silently. The
blast usually destroys the block it takes, so it is often gone by the time you look - that is the shield
working, not a placement that never happened.

## How it works

1. **Spot.** With `target` on **Enemy** (the default) it looks for the closest player, scans the blocks around their feet and picks the closest cell that has a sturdy block below it, room for a rail and a cart, no entity standing in it, line of sight from your eyes, that is both within reach and outside your `self-distance`, and prefers a spot whose arrow line is not blocked by a player or mob. Nobody in range is not a problem: it falls back to the block under your crosshair instead of failing. With **Look** it always uses the block you aim at: the rail goes into that cell, or on top of it when the block is solid. Insta Cart picks the spot again at the moment the bow reaches full charge, so a player who moved while you were drawing still gets carted where they are.
2. **Clear.** Grass, flowers and bushes in the cart's cell or along the arrow's path are broken with a click before anything is placed, so a spot is never refused just because it is overgrown (at most eight plants per run; crops are left alone).
3. **Aim.** The ballistic solver simulates real arrow physics (`velocity *= 0.99`, `velocity.y -= 0.05` per tick) and adds the movement the arrow inherits from you (`Projectile#shootFromRotation`, the position change of the tick it is released in, not the client velocity), then only accepts a pitch whose tick segment actually crosses the cart's hitbox and centres it - so running, strafing and falling no longer throw the shot off. It is solved after the tick's movement, so landing and jumping on the shot tick cannot throw it off either. The bow is released one tick past full charge so a server clock a tick behind cannot turn the shot into a weaker 19 tick draw.
4. **Place.** The rail and the cart are placed in the same tick, with the cart packet pointing at the rail cell. A human needs two hotbar switches, two clicks and the reaction time after the shot; this does both in the tick the bow is released, which is what makes an insta cart possible at close range.
5. **Crossbow.** The rail and the cart go down in the tick the bind is pressed, and the flame and the bolt go out together in the tick the server confirms the cart: the flint packet is applied before the crossbow packet, so the arrow leaves into fire and nothing waits for its own round trip. The cell comes from the arrow's real arc, not from the straight line to the cart, so the flame is on the path even when you shoot down at an angle, and it is solved from the release tick's movement, so it is the cell that exact shot crosses.
6. **Shield.** With `shield` on, a full block goes down between you and the cart. Vanilla scales explosion damage by how much of you the blast can see, measured with a grid of sight rays from the blast to your hitbox, so the cell picked is the one that cuts the most of those rays. Every cell is checked against the arrow's own path first (a block within a tenth of a block of the shot is refused, or the arrow would stop and the cart would never explode). The arrow crosses the cells next to you on its first tick, though, which leaves them free only from the second tick on: when a cell is clear in the shot tick the block goes down there, in the same tick the arrow leaves, and otherwise it goes down on the tick after the arrow has passed - still before the blast in the normal packet order, because a cart that far away takes at least two ticks for the arrow to reach. A cart the arrow reaches on its first tick (up to about three and a half blocks) gets no block: there is no tick between the shot and the blast to place one. Every outcome is reported in chat (with `chat-log` on), with the cell and the share of the rays a placed block covers, so a shield that is not there never fails silently. A block that had to wait for the arrow's first tick is followed by a few ticks of watching the cart: if it is still standing, the module says so, because that is what a bolt stopped on the block looks like. The block itself comes from the list `shield-mode` selects: the first `shield-whitelist` entry it can place (with an empty whitelist, any full block), or in blacklist mode any full block not on `shield-blacklist`.

Rotations are sent to the server only (`rotate` on by default) and your player's own yaw is put back straight after each interaction.

## Settings

| Setting | Default | What it does |
|---|---|---|
| `action-bind` | G / H | Runs one cart per press while the module is on, and does nothing while it is off |
| `chat-log` | on | Show this module's messages in chat: the cell a shield block filled, the reason a run stopped, the toggled line and the bind-clash warning. Turn it off to keep chat quiet; carts are placed and stopped the same way, and nothing is said about them |
| `rotate` | on | Server-side rotate towards the spot and the shot |
| `swap-back` | on | Restore your selected hotbar slot after each item use (stacks moved in from your inventory are always put back when the run ends) |
| `place-range` | 4.5 | Max distance from your eyes to the rail cell, measured to the block rather than its centre; never less than your placement reach (your block reach plus one block), so Meteor's **Reach** extends it past this value |
| `target` | Enemy | `Enemy` = next to the closest player, or your crosshair when nobody is near; `Look` = always the block you aim at |
| `enemy-range` | 6.0 | How far to search for a player |
| `cart-distance` | 2.0 | Max distance between the cart and the target |
| `self-distance` | 2.0 | Never place a cart closer than this to yourself (0 disables) |
| `shield` | off | Place a full block between you and the cart, in the shot tick or the tick after the arrow passed (whichever leaves a cell clear of the arrow), in the cell that cuts the most of the blast's sight rays; uses a full block from your inventory and reports the cell it filled or why nothing was placed |
| `shield-mode` | Whitelist | Which shield list decides the block: `Whitelist` places only a block on `shield-whitelist`, `Blacklist` any full block that `shield-blacklist` does not name; the other list is hidden but kept |
| `shield-whitelist` | empty | Whitelist mode: only these blocks, tried in list order (the first one it can place wins); empty means any full block |
| `shield-blacklist` | empty | Blacklist mode: blocks the shield never uses |
| `confirm-timeout` | 20 | Ticks to wait for the server to confirm the cart before giving up (Insta Cart caps this at 10, the arrow is already in the air) |

## Limits and warnings

Every chat line this section mentions needs **`chat-log`** on (the default). With it off, the module does the same work and says nothing about it.

- **Carting hurts.** A TNT minecart explosion does not check who lit it. `self-distance` keeps the cart away from your feet, and `shield` puts one block in the blast's way, but the block needs a tick the arrow does not use: a cart the arrow reaches on its first tick (up to about three and a half blocks) cannot be shielded, and the module says so. Raise `self-distance` if you keep popping your own totem, so the cart is far enough for the shield to fit.
- **The shield is one block.** It cuts the sight rays it covers, not the whole blast, and it uses the first block the selected list allows: in whitelist mode the first whitelisted one it can place (with an empty whitelist, the first full block it finds), in blacklist mode the first full block it finds that is not listed. It always goes in a cell touching you, so `place-range` and `self-distance` do not apply to it. A cart right next to you on the same level gets no shield: the shot crosses every cell that would help and hits before a block could go down behind it, and the module says so instead of wasting a block. The tick-after placement is a packet the server handles in the tick after the shot's, so the arrow has already left the cells next to you; that is the normal order, but a server running well under 20 TPS (or a client that catches up several ticks at once) can handle both packets in one tick, and then the arrow meets the block and the cart never explodes - safe, but a wasted cart, and the module reports the cart still standing so you are not left guessing. The block is normally destroyed by the blast it takes, so the cell it was reported in is usually empty afterwards. The pick counts the rays a block would cover, including any a wall already covers, so behind cover the block can be redundant. The server has the last word on the placement like any other, so a rejected block is not retried and the cart still fires.
- **Line of sight is required.** If a block is between your eyes and the spot, the module refuses instead of wasting a cart. When it picks a spot next to a player it also checks the arrow's arc, not just the straight line, and prefers a spot the arc actually reaches.
- **Reach is only as good as the server.** Meteor's Reach raises your block reach and the module places that far, but a server that does not take the client's reach (Meteor notes Paper does not) still rejects the placement.
- **The server has the last word.** If an anticheat, a plugin or lag rejects a placement, the module reports it in chat when it can see the result: the rail and cart are confirmed before the bolt, so a rejected cart costs no bolt, but the flame goes out unconfirmed in the shot tick, so a rejected flame is not reported and the bolt is spent. Insta Cart cannot retry, the arrow is already gone; Crossbow Cart retries the cart once and then gives up before wasting the crossbow bolt. That one confirmation is the only wait left in the crossbow sequence.
- **It breaks plants in the way.** Up to eight plants (grass, flowers, bushes) in the cart's cell and along the shot are clicked away each run; crops, torches, rails and anything that needs real mining time are left alone, and the spot is refused instead.
- **It does not reorganise your inventory.** Stacks it swaps into the hotbar are returned when the run ends, and a crossbow must already be loaded.
- **Enemy mode is not a prediction.** The spot is picked again the moment the bow is fully charged, but the cart still explodes where the player was at release - a step during the arrow's one or two tick flight is enough to dodge the blast.

## Verified

- Builds cleanly against `meteor-client` 26.3 / Minecraft 26.3 with Fabric Loom 1.18.4 (`./gradlew build`).
- The shield's reporting was walked through every branch of `CartModule.placeShield` and `attemptShield`: no block, no clear cell in the shot tick (with and without a tick to retry), a block that could not be placed, a block the game did not accept at the cell, and a run that ends with a shield still waiting - each one reaches a chat message, and only a placed block is reported as placed. A placement is confirmed against the block state at the chosen cell after the click, so a click the game refused is not reported as a shield, and the four-tick cart check after a late block reports a cart that survived the shot.
- The ballistic solver was checked numerically against the vanilla arrow tick, including the movement the arrow inherits: standing, sprinting, strafing, falling, landing and jumping, bow and crossbow speeds, carts 1.5 to 4.5 blocks away and up to 3 blocks above or below your eyes - 744 of 744 shots land inside the minecart hitbox, where the 1.1.0 solver landed 272 of its 408.
- The fire cell was checked with the same trajectory model over 2160 level and angled shots: every chosen cell is on the arrow's path, 2052 of them are within two cells of the cart (the rest are farther along the same path, which still ignites the arrow), and 494 of them are a different cell from the straight-line one the old code picked - those were the angled shots it missed.
- The shield cell picker was checked on 432 open-field geometries (three player offsets, carts from one block below to one block above, 1.5 to 4.5 blocks out, four directions, standing, strafing and falling): every chosen cell stays at least 0.1 blocks clear of the simulated arrow (checked independently by sampling the flight line), no cell touches the player's hitbox, and it is the cell cutting the most of the 45 sight rays vanilla samples. The block cut 3 to 39 of those rays (18.6 on average). A cell with the arrow flown through it is refused and the next best cell is used instead. A wider search (three cells out on the same floor) never found a cell that cut more rays, and never found one at all in the cases the touching ring skipped. A pick takes a few tens of microseconds warm (7 to 25 µs across runs here), once per cart, and nothing when the setting is off.
- The two-attempt shield was checked on 216 open-field geometries (carts 1.5 to 5 blocks out and one block above or below, around the whole ring, with the arrow simulated from the module's own origin, eyes minus 0.1): 140 place in the shot tick, 48 place on the tick after the arrow passed, and 28 are too close for either and report that - every geometry ends in a placed block or a message, none silently. All 48 late placements use the cell that cuts the most rays of what is left of the arrow's path (33 to 42 of 45 rays), and none of them is in the path the arrow still has to fly. The late placement is a packet sent at the head of the tick after the shot's, which the server handles before the arrow's entity tick in that tick - the normal order. A server running well under 20 TPS, or a client catching up several ticks at once, can handle the shot and the block in the same tick, and then the block is in front of the arrow's first tick: the arrow stops on it and the cart does not explode, which is safe but wastes the cart (see Limits).
- The whitelist and blacklist modes were checked without a game, 20 cases: in whitelist mode an empty list passes every block and a filled one passes only its entries, the blacklist is not consulted, in blacklist mode its entries are rejected and the whitelist is not consulted, the first usable block in list order is chosen and unavailable entries are skipped, a config saved before the choice existed picks blacklist mode only when it had a blacklist and no whitelist, and no check changes either list - 20 of 20.
- The aim solver was timed on a 120-shot mix (bow and crossbow speeds, 1.5 to 4.5 blocks, five movement states): typically about 7.5 times faster after the performance pass (6.3 to 8.7 times across repeated runs), 14 µs per solve against 105 to 123 µs before, with the same hits on every check below. The spot search asks the level for entities once per pick instead of once per candidate cell, raycasts ranked cells only until three are in sight, and a module that is not running does no per-tick work.
- The crossbow sequence was cut to one placement tick and one confirmation tick: the rail and cart are sent in the tick the action fires, the flame's own confirmation wait is gone, and the flame and the bolt leave together in the tick the cart is confirmed. The minimum was six ticks and two round trips, it is now two ticks and one round trip, and the remaining wait is what keeps a rejected placement from spending a bolt.
- Not tested in a running game - there is no Minecraft client in the build environment. Cart PvP timing in real fights (ping, anticheats, knockback) is the part you will have to try on a server.
