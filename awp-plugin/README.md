# CrySMP AWP

Standalone AWP weapon plugin for **Purpur 1.21.11 / Java 21**. No WeaponMechanics or MythicMobs dependency.

## Features
- Supplied **AWP | Olive Drab** Blockbench model and embedded 256×64 texture.
- Custom held-item model using the 1.21.11 `minecraft:item_model` component.
- Native spyglass optics: right-click zooms; no potion-effect imitation.
- Left-click hitscan shot, maximum range 500 blocks, blocked by solid blocks.
- Damage: 8.5 hearts total. 7 hearts are armor-piercing (MAGIC damage); the remaining 1.5 hearts use regular armor-mitigated damage.
- Five-round magazine, 3.2-second reload, firing delay and shot tracer / muzzle / impact effects.
- `/awp give <player>`, `/awp reload`, `/awp info`.

## Important key limitation
A normal Bukkit/Paper/Purpur server plugin cannot read a player's arbitrary keyboard key such as **R**. Vanilla clients do not send an R-key packet to the server. Therefore the plugin uses **Shift + right-click** and `/awp reload`. An exact R binding requires a client-side mod installed by each player. A resource pack alone cannot add key bindings.

## Install
1. Download `CrySMP-AWP-1.0.0.jar` from the GitHub Actions build artifact (or build with Java 21 and `mvn package`).
2. Put the JAR into `plugins/` and restart the server.
3. Run `/awp give <player>`.
4. Copy the generated `plugins/CrySMP-AWP/resourcepack/` folder into your existing resource pack, or use `plugins/CrySMP-AWP/AWP-ResourcePack-1.21.11.zip`. Host the merged pack and set its URL in `server.properties` (`resource-pack=`), or merge it using your resource-pack manager.
5. When ModelEngine is installed, the plugin copies `awp_olive_drab.bbmodel` into `plugins/ModelEngine/blueprints/`. Run `/meg reload models` to import it.

The held AWP is rendered by the included vanilla item model/resource pack. The ModelEngine blueprint is also installed, but ModelEngine is an entity-model runtime and does not by itself convert a player-held item into an item model.

## Commands / permissions
- `/awp give <player>` — `crysmp.awp.give` (operator by default)
- `/awp reload` — reloads the weapon in the main hand
- `/awp info` — show controls
- `crysmp.awp.use` — use the weapon (default: everyone)
