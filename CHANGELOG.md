# Changelog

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
