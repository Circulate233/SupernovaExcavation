# SupernovaExcavation

[简体中文](README_CN.md) · **English**

SupernovaExcavation is a chain-mining mod. Follow an ore vein, collect matching ores through solid rock, or dig a tunnel with a fixed cross section. You can also chain right-click actions to till soil, make paths, harvest and replant crops, or fill buckets.

This branch targets Minecraft 26.1.2, NeoForge 26.1.2.130 or later in the 26.1.2 series, and Java 25. Install the mod on both the client and the server.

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

For grass, tall grass, and ferns, Shapeless and Blast use the same plant search. Each step checks a 5×5 area at the same height and the two blocks directly above and below the center. Double-height plants count once. Plants match by family, so a mixed patch of grass and ferns can be cleared together.

### Which blocks match?

Shapeless and Blast compare candidates with the first block. For example, Partial includes logs of the same species facing different directions. Strict also checks the log axis.

| Mode | What must match |
| --- | --- |
| Loose | Registry name |
| Partial (default) | Block ID and variant, ignoring orientation, connections, waterlogging and temporary states |
| Strict | Block ID and all block state properties |

**Block entity matching** is on by default. It also compares the block entity type and NBT data, including components but ignoring coordinates. Blocks that share a merge group with the first block skip both checks. The five fixed shapes also skip both checks and mine by position.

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

Axes strip logs across tree species, shovels flatten several dirt variants, and hoes till rooted dirt. These actions use NeoForge item abilities and need no additional mod.

## Drops and undo

Drops go straight into your inventory by default. **If your inventory fills up, keep holding the chain key and make room to resume. Release the key to drop the remainder at your feet.** Experience goes to Mending first, then to the player. By default, Survival chains preserve the last point of tool durability and stop when your hunger bar is empty.

To undo your last left-click excavation, press **U** within **30 seconds of the chain ending** and press it again within 3 seconds. Undo is unavailable while a task is running or paused.

- In Survival, each restored block costs the corresponding item from your inventory and the original XP from mining it. For example, restoring stone requires stone. Cobblestone will not work. Creative mode waives both costs.
- The original position must still be air and allow placement. Undo skips blocks with block entities and any blocks you lack the materials or XP to restore. It does not refund durability or hunger.
- Only the latest left-click chain is saved. Right-click actions cannot be undone and leave that record intact. Dying, changing dimensions or game modes, or leaving the game clears the record.

## Configuration

Client settings live in `config/nove_excavation-client.toml`. Server rules default to `config/nove_excavation-server.toml`. A save can override them with `serverconfig/nove_excavation-server.toml`. You can also open the configuration screen from the Mods menu. World settings are editable in singleplayer. In multiplayer the server supplies them.

### Server

| Setting | Default | Effect |
| --- | --- | --- |
| `maxBlocksPerChain` | `256` | Limit per chain, 0–65536. Set to 0 to disable both mining and interaction chains. |
| `searchRadius` | `1` | Radius of each Shapeless search step, 1–4. The neighborhood ranges from 3×3×3 to 9×9×9. |
| `blastRadius` | `10` | Blast radius, 0–64. Set to 0 to disable Blast. |
| `smallTunnelLength` / `largeTunnelLength` | `9` each | Length of each straight tunnel, 0–256. Set either to 0 to disable that shape. |
| `tickBudgetMillis` | `10` | Milliseconds per tick budgeted for chains and undo, shared across all players and dimensions. |
| `exhaustionPerBlockThousandths` | `5` | Hunger cost of mining, 0–40000. Use 5 for vanilla cost, 10 for double, or 0 to remove the cost and allow chaining on an empty hunger bar. |
| `preserveLastDurability` | `true` | Keep the last point of tool durability. |
| `spawnDropsAtPlayer` | `false` | Group identical drops in each batch at the player's feet. Partial stacks can merge under vanilla rules. |
| `singleCropHarvest` | `true` | Allow right-click harvesting and replanting of single crops. |

### Client

| Setting | Default | Effect |
| --- | --- | --- |
| `previewLimit` | `256` | Preview limit, 0–65536. Set to 0 to hide outlines and counts. |
| `hintOffsetX` / `hintOffsetY` / `hintOffsetZ` | `0` each | Positive X and Y move hints right and down. Negative Z puts hints behind the HUD, positive Z puts them above the preview, and zero uses the default layer. |
| `excavationShape` | `SHAPELESS` | Last selected shape. |

`256+` means the preview reached its limit. Raising the preview limit reveals more targets. The server limit, tool durability, and protection rules still determine how many blocks you can mine. Use the in-game controls to change block and block entity matching. These preferences are saved in `local/nove_excavation.dat`.

### Blacklists and merge groups

Both files have a `blockBlacklist` and a `tagBlacklist`. Both lists start empty. Server exclusions apply to everyone, and client exclusions add personal restrictions. Blacklists also apply in Creative mode.

Block rules take a mod ID such as `minecraft` or an exact block ID such as `minecraft:red_wool`. Block tags are case-sensitive and accept `*`. For example, the block tag `minecraft:wool` matches every wool color.

Each entry in `mergedBlockGroups` defines one comma-separated group on the server. Each pattern in `mergedTagGroups` defines a group of all blocks with matching tags. By default, lit and unlit redstone ore match even in Strict mode. Regular and deepslate redstone ore have separate groups. The tag groups start empty. Only the first block's groups apply. Later matches cannot introduce new groups. Separate list entries with a semicolon in the configuration screen.

This TOML example excludes red wool, groups stone with deepslate, and lets different ores join the same chain.

```toml
blockBlacklist = ["minecraft:red_wool"]
mergedBlockGroups = ["minecraft:redstone_ore", "minecraft:deepslate_redstone_ore", "minecraft:stone,minecraft:deepslate"]
mergedTagGroups = ["c:ores/*"]
```
