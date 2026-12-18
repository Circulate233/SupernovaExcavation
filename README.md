# SupernovaExcavation

[简体中文](README_CN.md) · **English**

SupernovaExcavation is a chain-mining mod. Follow an ore vein, collect matching ores through solid rock, or dig a tunnel with a fixed cross section. You can also chain right-click actions to till soil, make paths, harvest and replant crops, or fill buckets.

## Getting started

1. Equip a pickaxe, aim at an ore block, and hold the **Backtick** key (the `~` key on a US keyboard, without Shift). A white outline marks the selection. The current shape and estimated count appear beside the crosshair.
2. Keep holding the key and mine the first block normally with the left mouse button. **Shapeless**, the default shape, follows the vein for up to 256 blocks, including the first one.
3. Wait for the chain to finish or release the key to stop early. You have 30 seconds after the chain ends to request an undo.

### Default controls

| Action | Control |
| --- | --- |
| Chain mining | Hold **Backtick** (`~` key) and mine with the left mouse button |
| Chain interaction | Hold **Backslash** (`\`) and right-click with your main hand |
| Change shape | Sneak (default **Left Shift**) and scroll |
| Change block matching | Hold **Left Ctrl** and scroll |
| Toggle block entity matching | Click the middle mouse button |
| Undo the last excavation | Press **U** twice within 3 seconds |

To change the shape or matching settings, hold a chain key and aim at a valid target. Your selections are saved locally. You can rebind the keys under **Options → Controls → SupernovaExcavation**. Sneaking uses your usual Minecraft binding.

## Excavation shapes

Imagine two diamond veins separated by a few blocks of stone. With the default settings, **Shapeless** follows the connected vein. Switch to **Blast** to reach both veins if they lie within the search area. The stone stays in place, and no explosion occurs.

| Shape | Selection and order |
| --- | --- |
| Shapeless | Searches around each match and favors blocks closest to the player. The default 3×3×3 neighborhood includes diagonals. |
| Blast | Searches an entire cube from the first block outward, nearest first. The default radius of 10 covers 21×21×21 blocks, including disconnected matches. |
| Small tunnel | Digs a 1×1 passage into the targeted face, 9 blocks long by default. |
| Large tunnel (3×3) | Digs a 3×3 passage into the targeted face, 9 blocks long by default. |
| Small square (3×3) | Removes a single 3×3 layer centered on the first block, parallel to the targeted face. |
| Mining tunnel | Steps down one block for each block forward. Stops at air. |
| Escape tunnel | Steps up one block for each block forward. Stops at air. |

Both straight tunnels count the starting layer toward their length. Mining and escape tunnels follow the horizontal direction you're facing when the chain starts, regardless of which block face you click.

For grass, tall grass, and ferns, Shapeless and Blast use the same plant search. Each step checks a 5×5 area at the same height and the two blocks directly above and below the center. Double-height plants count once.

### Which blocks match?

Shapeless and Blast compare candidates with the first block. For example, Partial selects wool of the same color, while Loose can select wool of any color.

| Mode | What must match |
| --- | --- |
| Loose | Registry name |
| Partial (default) | Registry name and metadata |
| Strict | Block, actual state, and extended properties |

**Block entity matching** is on by default. It also compares the block entity type and NBT data, ignoring coordinates. Blocks that share a merge group with the first block skip both checks. The five fixed shapes also skip both checks and mine by position.

Blacklists and claim protection apply to all shapes. In Survival, your tool must meet the required type and harvest level. Holding a non-damageable item of the wrong tool type counts as an empty hand.

## Right-click actions

Hold **Backslash** (`\`) and right-click the first target with your main hand. The selected shape determines where to search. Each action has its own target requirements.

| Held item or target | Action |
| --- | --- |
| Hoe | Till grass blocks, dirt, and other suitable soil with air above. |
| Shovel | Turn grass blocks into grass paths. |
| Mature crops | Harvest and replant wheat, carrots, potatoes, cocoa, nether wart, and other supported crops. |
| Vanilla empty buckets | Fill buckets from sources of the same fluid as the first target. In Survival, each source uses one empty bucket from the held stack. |

By default, you can also right-click a single mature crop to harvest and replant it without holding a chain key. Single-crop harvesting ignores chain blacklists.

With the optional **Farmer's Future Delight** mod installed, you can also strip logs across different tree species with an axe, make paths on more dirt variants, and till rooted dirt.

## Drops and undo

Drops go straight into your inventory by default. **If your inventory fills up, keep holding the chain key and make room to resume. Release the key to drop the remainder at your feet.** Experience goes to Mending first, then to the player. By default, Survival chains preserve the last point of tool durability and stop when your hunger bar is empty.

To undo your last left-click excavation, press **U** within **30 seconds of the chain ending** and press it again within 3 seconds. Undo is unavailable while a task is running or paused.

- In Survival, each restored block costs the corresponding item from your inventory and the original XP from mining it. For example, restoring stone requires stone. Cobblestone will not work. Creative mode waives both costs.
- The original position must still be air and allow placement. Undo skips blocks with block entities and any blocks you lack the materials or XP to restore. It does not refund durability or hunger.
- Only the latest left-click chain is saved. Right-click actions cannot be undone and leave that record intact. Dying, changing dimensions or game modes, or leaving the game clears the record.

## Configuration

Open `config/nove_excavation.cfg`. The `server` section controls world rules. In multiplayer, the server supplies these rules. The `client` section applies only to the local player.

### Server

| Setting | Default | Effect |
| --- | --- | --- |
| `MaxBlocksPerChain` | `256` | Limit per chain, 0–65536. Set to 0 to disable both mining and interaction chains. |
| `SearchRadius` | `1` | Radius of each Shapeless search step, 1–4. The neighborhood ranges from 3×3×3 to 9×9×9. |
| `BlastRadius` | `10` | Blast radius, 0–64. Set to 0 to disable Blast. |
| `SmallTunnelLength` / `LargeTunnelLength` | `9` each | Length of each straight tunnel, 0–256. Set either to 0 to disable that shape. |
| `TickBudgetMillis` | `10` | Milliseconds per tick budgeted for chains and undo, shared across all players and dimensions. |
| `ExhaustionPerBlockThousandths` | `5` | Hunger cost of mining, 0–40000. Use 5 for vanilla cost, 10 for double, or 0 to remove the cost and allow chaining on an empty hunger bar. |
| `PreserveLastDurability` | `true` | Keep the last point of tool durability. |
| `SpawnDropsAtPlayer` | `false` | Enable to group identical drops at the player's feet. |
| `SingleCropHarvest` | `true` | Allow right-click harvesting and replanting of single crops. |

### Client

| Setting | Default | Effect |
| --- | --- | --- |
| `PreviewLimit` | `256` | Preview limit, 0–65536. Set to 0 to hide outlines and counts. |
| `HintOffsetX` / `HintOffsetY` / `HintOffsetZ` | `0` each | Move the top-left hints. Positive values move them right, down, and closer to the viewer, respectively. |
| `ExcavationShape` | `SHAPELESS` | Last selected shape. |

`256+` means the preview reached its limit. Raising the preview limit reveals more targets. The server limit, tool durability, and protection rules still determine how many blocks you can mine. Use the in-game controls to change block and block entity matching. These preferences are saved in `local/nove_excavation.dat`.

### Blacklists and merge groups

Both sections have a `BlockBlacklist` and an `OreDictionaryBlacklist`. Both lists start empty. Server exclusions apply to everyone, and client exclusions add personal restrictions. Blacklists also apply in Creative mode.

| Block rule | Matches |
| --- | --- |
| `minecraft` | All vanilla blocks |
| `minecraft:wool` or `minecraft:wool:*` | Every color of wool |
| `minecraft:wool:14` | Red wool |

Block registry names must be exact. Only the metadata field accepts `*`. Ore dictionary names are case-sensitive and accept `*` as a wildcard.

On the server, each line of `MergedBlockGroups` defines one comma-separated group. The default group joins lit and unlit redstone ore. `MergedOreGroups` starts empty. Each line groups all ore dictionary names matching that pattern. Only groups belonging to the first block apply. Later matches cannot introduce new groups.

For example, to keep the default redstone group, exclude red wool, and link different ore types, replace the corresponding lists in `server` with the following entries.

```text
S:BlockBlacklist <
    minecraft:wool:14
>
S:MergedBlockGroups <
    minecraft:redstone_ore,minecraft:lit_redstone_ore
>
S:MergedOreGroups <
    ore*
>
```

With `ore*` enabled, iron and gold ores can join the same chain. Leave `MergedOreGroups` empty to keep ore types separate.
