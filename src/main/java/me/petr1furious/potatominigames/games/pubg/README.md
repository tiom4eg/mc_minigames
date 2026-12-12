# PUBG

Solo battle royale for 2–16 players. Pick **PUBG** in the lobby menu or join with `/play pubg`. Each player has one life. The last survivor wins, even if another player has more eliminations.

## Small matches

The starting roster determines the map and clock. Two to four players (and solo practice) use a 112 × 112 play area. Three settlements each have three houses with stocked chests. A lower flyover lets players reach them quickly. The central radio tower and four barricades provide cover when rotating between settlements. The airdrop arrives 35 seconds into the match, the zone reaches its minimum at 1:50 and sudden death starts at 2:02. The match ends earlier when one survivor remains. Five to sixteen players get a 224 × 224 play area. Eliminations do not switch an ongoing match to the smaller map.

## From the plane to the final zone

- Everyone boards the same transport. Sneak to jump over a chosen settlement. At the end of the flight the remaining passengers jump automatically. Steer during slow fall and start looting or fighting immediately.
- Look for chests inside the houses. Every chest contains at least one gun with matching rounds. Additional rolls include ammunition, bandages, medkits, protective vests and shields. Other players can take equipment dropped by a defeated player.
- After the looting period the visible border contracts towards a new target each match. Chat announces its final X and Z. The sidebar points towards the final centre and shows your distance, even with coordinates hidden. Damage outside the border increases during the contraction. A red supply crate near the future zone offers a rifle or sniper rifle, 24 matching rounds, an iron chestplate and a medkit. Its coordinates appear in chat, the sidebar points to it for 20 seconds and smoke marks its location.
- The final zone is 8 × 8 blocks. After 12 more seconds in a small match or 20 in a large match, the storm also hits players inside. Simultaneous final eliminations give a draw. Eliminated players can spectate. Leaving or disconnecting eliminates a player, and reconnecting allows spectating only.
- Each elimination earns one standings point. The winner earns three additional points. Practice games award no points.

## Controls and equipment

Right-click with a gun in the main hand to fire. Ammunition comes from inventory. Solid cover stops shots. Right-click a supply container to loot it, including with a weapon equipped. The action bar identifies the held item and the required ammunition.

| Gun | Inventory icon | Ammunition | Range in blocks |
| --- | --- | --- | ---: |
| Pistol | Carrot on a stick | Iron nugget | 24 |
| SMG | Bow | Gold nugget | 21 |
| Rifle | Crossbow | Gold ingot | 32 |
| Sniper rifle | Trident | Diamond | 58 |

Right-click with paper to use a bandage (2½ hearts) or a honey bottle to use a medkit (6 hearts). Healing consumes one item and respects a short cooldown. Natural health regeneration is disabled.

## Server settings

The plugin builds the island in a disposable world. No map download is required. Houses, equipment and the final safe area are prepared for each match. The regular queue, vote, spectate and admin commands apply. Use `/pubg test` for solo practice.

Settings live in `games/pubg.yml`. Changes apply to the next match.

| Setting | Default | Purpose |
| --- | ---: | --- |
| `dropSeconds` | 15 | Time available to choose a jump point |
| `lootSeconds` | 45 | Time from the end of the flight until the first zone damage |
| `shrinkSeconds` | 150 | Time for the border to contract to its final size |
| `compactDropSeconds` | 10 | Flyover for a small match |
| `compactLootSeconds` | 25 | Looting time after the small-match flyover |
| `compactShrinkSeconds` | 75 | Contraction time on the small map |
