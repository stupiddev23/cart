# Changelog

## 1.8.0

- **New `chat-log` setting on both modules.** With it on (the default) a run says what it did in chat: a placed
  shield block and the rays it covers, the reason a run stopped, and the warning about a key that is both the
  module Bind and `action-bind`. With it off the module sends nothing to chat, including the warning and Meteor's
  own "Toggled" line for the module; carts are placed and stopped the same way, so the only difference is the
  chat line. Each module has its own setting, and a config from an older version opens with it on.

## 1.7.2

- **The action bind only works while the module is on.** The module is the switch now: switch it on to arm the
  action key, and switch it off to disable it. Before, the action key ran a cart even with the module off, so a
  stray press could place a cart you did not want. Switching the module on no longer places a cart by itself:
  press the action key once per cart, and the module stays on after a run so the key is ready again. A run that
  is in progress when the module is switched off is cancelled. The module's own **Bind** widget now only
  switches the module on and off; keep it on a different key from `action-bind`.

## 1.7.1

- **The shield now goes down after the arrow has passed when it cannot go down before it.** The arrow crosses the
  cells next to you on its first tick, so a block there would stop it and the cart would never explode; the old
  code gave up in that case, which was a third of the open-field cases (76 of 216). The block now goes down on the
  next tick instead: in the normal packet order the arrow is past those cells by then, and a cart more than a tick
  away still explodes after the block is in the world. A server running well under 20 TPS can handle the shot and
  the block in one tick, and then the arrow meets the block and the cart does not explode - safe, but a wasted cart. On the same 216 geometries 140 carts place in the shot tick, 48 place a tick later, and
  28 are too close for either.
- **The shield says what it did.** A placed block is reported with its cell and the share of the blast's sight rays
  it covers, and every way it can fail - no block it may use, no cell clear of the arrow, a block that could not be
  placed, a click the game did not accept, a run that ends with one still waiting - says which step stopped it. The
  old code only spoke when it had no block or no cell at all: a click that did not go through was never checked, and
  a block that did go down was never reported, so a shield you could not see left no trace in chat either way.
- **The placement is checked after the click, and the cart after a late block.** The block state at the chosen cell
  is read back, so a click the game refused is reported instead of counting as a shield that is there. A block that
  went down after the arrow's first tick is followed by four ticks of watching the cart: if it is still standing, the
  module says so, because that is what a bolt stopped on the shield block looks like.
- The tick-after attempt only checks the part of the flight the arrow has left to fly, not the part it has already
  flown, and it needs a hit at least two ticks out so there is a tick left to place the block in.

## 1.7.0

- **Crossbow Cart is about a round trip faster.** The rail and the cart are placed in the tick the action fires
  instead of one stage and one confirmation later, and the crossbow fires in the tick the cart is confirmed
  instead of waiting another tick and then waiting again for the flame. A run now needs the placement tick and
  the confirmation tick, where it needed at least six ticks and two round trips.
- **The flame no longer gets its own round trip, or its own tick.** It is lit in the shot tick, immediately
  before the crossbow packet, so the server applies it first and the arrow leaves into fire. Solving it from
  the release tick's movement means it is always the cell that exact shot crosses.
- **The placements no longer turn your camera.** Their look directions go straight to the server, which keeps
  the player's own yaw out of the tick's movement and leaves Meteor's one rotation callback for the shot.
- The cart is still confirmed before the bolt is spent, so a rejected rail or cart does not cost a crossbow bolt.
  The flame is sent unconfirmed in the shot tick, so a rejected flame is not reported and the bolt is spent.

## 1.6.0

- **New `shield-mode` setting with a Whitelist / Blacklist drop-down.** The shield now uses one list at a time:
  with **Whitelist** it places only a block on `shield-whitelist`, in list order, and with **Blacklist** it
  places any full block that is not on `shield-blacklist`. The list you are not using is hidden in the settings,
  so there is no longer any question of which one wins; it keeps its contents while hidden.
- **A config from 1.5.0 keeps its meaning.** A saved config that had a blacklist but no whitelist opens in
  Blacklist mode, and every other saved config opens in Whitelist mode, where an empty list still means any full
  block. Configs written from now on remember the choice, so the migration never runs twice. A config that
  filled both lists used to apply them together; it now uses the whitelist alone, so remove from the whitelist
  any block you no longer want used.

## 1.5.0

- **New `shield-whitelist` and `shield-blacklist` settings.** The whitelist restricts the shield to the blocks
  on it, tried in list order, so the first one it can place wins; the blacklist keeps blocks out and wins when
  a block is on both lists. Both start empty, which means any full block, so the shield behaves as before until
  you fill them in. Only blocks can go on a list, TNT is never offered or used, and a listed block that is not a
  full block is ignored when the shield is placed.

## 1.4.0

- **New `shield` setting on both modules.** With it on, a full block is placed between you and the cart in the
  tick the arrow is fired, so it is normally in the world before the cart explodes. The cell is the best of
  those the arrow leaves clear, picked by how many of the blast's sight rays it cuts - the percentage vanilla
  scales explosion damage by.
- **The shield never takes the shot.** Every cell is checked against the arrow's own path first: one within a
  tenth of a block of the shot is refused, because a block in its way stops the arrow and the cart never goes
  off. When the shot crosses every cell that would help (most carts right next to you on the same level), no
  block is placed instead of wasting one, and it says so in chat. It uses a full block from your inventory
  (never TNT); without one the cart still fires, with a warning.

## 1.3.8

- **A dropped item no longer blocks a cart spot.** The cached obstruction test now mirrors vanilla: only
  building entities (minecarts, boats, falling blocks) count, as in 1.3.4, instead of every entity in the cell.
- **The sight-ray budget matches the old spot choice.** A pick raycasts ranked cells until three are in sight
  and checks exactly those against the arc, instead of a fixed eight.

## 1.3.7

- **The sight-ray budget cannot hide the only visible spot.** If none of the best eight ranked cells is in
  sight, the rest are checked the old way, so a pick behaves as before in the rare blocked case.

## 1.3.6

- **The spot pick only raycasts the spots it is likely to use.** Cells are ranked first and the sight ray runs
  for the best eight instead of every cell, so a pick does at most eight level clips instead of dozens.
- The solver speedup is quoted as measured (6.5-8x) instead of "about eight".

## 1.3.5

- **The aim solver is about seven times faster (6.7-8x in repeated runs).** It starts its search around the straight-line pitch and only
  widens when that finds nothing, and refines pitch and yaw separately instead of scanning the whole pitch
  range and a full yaw-by-pitch grid: 14 µs a solve instead of 109 µs on a 120-shot mix, with the same hits.
- **The spot search asks the level for entities once per pick instead of once per cell**, skips cells that are
  too far from the target before any block lookup, checks reach before blocks, and checks line of sight last.
- **Idle ticks do nothing.** A module that is not running returns before reading the player position.

## 1.3.4

- **Crossbow Cart works with `rotate` off.** The flame check read the movement of the release tick, which
  does not exist yet when the shot runs before the movement; it now picks the right movement for each path.
- **The bow shot holds on to its spot.** The queued shot no longer reads the module's spot field, which a
  second press or a world leave could clear before the callback ran.
- **`place-range` is never less than your placement reach.** When your block reach plus one block (what the
  server accepts) is larger than the setting, the module uses that, so a spot the server takes is not refused;
  raise it to place only closer.

## 1.3.3

- **Crossbow Cart fires again.** With `rotate` on, the shot was queued for later in the tick but the run was
  cleaned up first, so the crossbow was never used; the cleanup now waits for the shot.
- **The placement limit is the server's own.** A spot is accepted when vanilla would accept the click (your
  block reach plus one block of slack), with `place-range` as the cap instead of a stricter centre-of-the-cell
  rule, so a spot your crosshair shows and the server takes is no longer refused.
- **The flame is checked against the shot before firing.** If the movement changed the arc enough to leave the
  lit cell, the module lights the cell the shot crosses now and fires after that.

## 1.3.2

- **A spot the server accepts is no longer refused as out of reach.** The distance is checked against the
  rail cell's block the way vanilla checks it, instead of against the cell's centre, and `place-range` is
  raised to your actual block reach - so Meteor's Reach applies to the cart too.
- **The spot search checks the arrow's arc, not only the straight line.** A cart next to a player whose
  straight line is clear but whose arc clips a ledge or a mob is no longer preferred.
- **The flame sits in the deeper of the two cells nearest the cart**, and the click that lights it is checked
  against your reach, so a small movement change between lighting it and shooting cannot leave the arrow
  just outside the flame.

## 1.3.1

- The fire cell stops at the first tick the arrow touches the cart, so a shot that only clips the cart's
  corner no longer puts the flame behind it.

## 1.3.0

- **Meteor's Reach extends the cart range.** While Reach is on, its `extra-block-reach` is added to
  `place-range`, so a spot the server accepts is no longer refused as out of reach.
- **The fire is placed on the arrow's real path.** The crossbow flame used to be worked out from the straight
  line to the cart; the arrow drops below that line over its flight, so at an angle the flame sat in a
  different cell, the arrow flew under it and the cart did not ignite. The cell now follows the simulated
  trajectory.
- **The shot uses the movement the server actually sends.** The inherited movement is read as the position
  change of the tick the arrow is released in rather than the client velocity, which differs on a landing, a
  jump or a step up.

## 1.2.2

- **The action bind works immediately after joining a world or respawning.** A press in the first second used
  to be dropped by the guard that stops a module saved as active from firing a cart when a world is joined.

## 1.2.1

- **The action bind survives world changes.** It no longer stops working after leaving a world while the
  module was enabled, and it no longer runs twice per tick in that case.
- **The shot is solved after the tick's movement.** Landings and jump starts change the movement the arrow
  inherits, so solving before the movement packet missed those ticks; they now hit.
- **Steeper shots are solved.** The pitch search reaches 85 degrees instead of 60, so shots that need to
  drop (a fast fall, a cart above the eyes) are no longer missed.
- The arrow is aimed at the middle of the cart's hitbox, the same point the line-of-sight and fire checks
  use, instead of a point above it.

## 1.2.0

- **The bind is an action bind.** `action-bind` (G for Insta Cart, H for Crossbow Cart) runs the cart sequence
  straight away instead of turning the module on, and the module's own Bind widget is left free. A config
  saved with the old toggle bind on that key is migrated by dropping it.
- **Fewer misses.** The shot now compensates for your own movement, is only accepted when it crosses the
  cart's hitbox, prefers the spot whose arrow line is not blocked by a player or mob, and is released a tick
  past full charge so a server clock a tick behind cannot weaken the arrow.

## 1.1.0

### Added

- **Items from anywhere in the inventory.** Rails, minecarts, arrows, bows, crossbows and flint and steel are
  taken from the hotbar, the offhand or the main inventory. Whatever is not already on your bar is swapped into
  a hotbar slot for the run and swapped back afterwards, so there is nothing to arrange beforehand. Arrows are
  read straight from the inventory. If every hotbar slot is in use the module borrows the last one it is not
  using and still puts it back.
- **Default binds.** Insta Cart is bound to **G** and Crossbow Cart to **H**, so the modules work as soon as
  they are installed. Rebind either one with its **Bind** widget; an older config is given the default bind
  when it loads.
- **`target` mode `Look`.** Always uses the block under the crosshair, whether or not a player is around.
- **Plants in the way are cleared.** Grass, flowers and bushes in the cart's cell or along the arrow's path are
  clicked away before the rail goes down, so a grassy spot is no longer refused (up to eight plants per run,
  cart cell first). Crops, torches and rails are left alone.

### Changed

- **No player required.** With `target` on `Enemy` (the default) the closest player is still picked
  automatically, but nobody inside `enemy-range` is no longer an error: it falls back to the block under your
  crosshair and carts there instead.
- **`swap-back` setting.** Turn it off to keep the hotbar slot the module borrowed for its items selected after
  a run; items it moved in from the inventory are always put back when the run ends.

## 1.0.0

First release: Insta Cart and Crossbow Cart on one-shot keybinds.
