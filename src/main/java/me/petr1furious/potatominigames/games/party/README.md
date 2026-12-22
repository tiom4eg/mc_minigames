# Arcade, PvP and Magic Battle

The lobby compass opens **Arcade**, **PvP**, **Magic Battle** and **Bridges** separately. PvP contains Classic, Group PvP, Group PvP+ and Choose Kits. Arcade contains Group Sumo, Gartic Phone, [four team games](../duo/README.md) and **Party Games**. At the top of Arcade, **Party Games Tournament** joins the tournament queue and opens the length vote. The bookshelf beside it opens **Party Games · Single rounds** for single rounds and presets. The bottom row has Back, your current queue and Leave Queue. During a match the top row offers spectating.

The original command and queue IDs still work, including `/play party <mode>`. PvP, Magic Battle and Arcade can each host a match at the same time. All four PvP variants share one match slot. The tournament, presets, individual rounds, Group Sumo and Gartic Phone share the Arcade slot. Bridges has its own match slot. The other four team games share a separate slot. Starting a match sends only players waiting in that slot to spectate.

Use `/party` for active matches and `/party list` for their rosters. Admins can use `/party start <mode> [players]`, `/party test <mode>` for unscored solo practice, `/party join mode <mode> [players]` for games allowing late joins, and `/party stop <mode>` to end a specific match. When multiple matches are running, specify the mode to stop or restart one. For example, `/party stop pvp_ffa` leaves the tournament and Magic Battle running. Timing settings live in `games/party.yml` and apply to the next session.

## Party Games

`/play party party_games` draws six distinct rounds for 2–12 players from the 21-mode default pool. It includes the individual rounds below plus Sumo, Arms Race, One Shot, TNT Run, Mob Count, Rhino and Miners. Sumo is a simultaneous one-life round in the tournament and best of three in standalone play. PvP is excluded from tournament draws and the preset editor. Old pools and saved sequences skip PvP. Presets containing only PvP remain in the owner’s library for deletion and have no queue. Eliminated players spectate until the next round. After each round, chat shows your place, points earned and total. The sidebar shows the standings between rounds.

Each round awards **3/2/1 points** for first/second/third, without extra kill points. Shared places skip occupied positions (`1, 2, 2, 4` → `3, 2, 2, 0`). The final ranking compares points, first places, then second places; exact ties share the title. Intermission and start countdown are four seconds each by default. Mixed Arms Race uses five weapons (diamond sword → iron axe → wooden sword → golden shovel → bow) and a three-minute timer. Mixed Miners uses 25 s preparation, 120 s combat and 60 s finale.

Set `partyGames.modes` to comma-separated eligible mode IDs and `partyGames.rounds` to the preferred count, capped by pool size. **Arcade → Individual Party Games → Create a mode** builds a fixed sequence of 1–21 rounds, with repeats allowed; click a numbered round to move/remove it. Start without saving or save a preset under **My modes** / **Other players' modes** and queue with `/play party <name>`. See the shared [preset rules](../pillars/README.md#presets); Party presets are stored in `data/party-presets.yml`.

`/party points party_games` shows the mixed leaderboard; admins can `reset` it. Standalone rounds use `/party points`. Interrupted or test tournaments do not save points. Disconnecting forfeits the current round's awards, even if the player returns in time to play the next round; leaving withdraws them permanently. Late arrivals spectate. With fewer than two participants between rounds, the tournament waits 15 seconds for reconnects before ending without points.

## Individual rounds

| Mode ID | How to play |
| --- | --- |
| [`dubki_vpn`](#dubki-vpn) | Stand in a green ring under an oak. Download your term paper to 100% first. Switch oaks when the ring turns red. |
| `hot_potato` | Left- or right-click a nearby player to pass the potato before its fuse runs out. Chase across the Clockworks bridge, the striped stall roofs of Lantern Market or the diagonal Coral Reef catwalks. Four staircases link the two levels. |
| `jump_rope` | Try the practice sweep, then survive 50 scored sweeps. Watch for quick returns, long pauses and mid-sweep speed changes. |
| `drop_tower` | Race through 20 jumps in identical lanes. The skyline descends from airships through hanging gardens to crystal spires. Only your checkpoint and two upcoming pads are solid in each lane. White sparks and a glowing center mark the next landing. The second pad is dark. Sprint-jump from orange pads and brake for the smaller landings, including single-block targets in the last five jumps. A miss returns you to the checkpoint without changing your view. |
| `chicken_shooter` | One range per match, with identical private lanes and ten waves over one minute. Waves grow from five to seven seconds per three birds. The birds stay at least 1.49 times normal size. After the stationary opener the birds hop, weave, change depth and dive. Wave seven has a unique flight on each map. They flutter over a fence on Apple Farm, bounce across Red Valley, spiral in Northern Lights or ride the swell in Sky Harbor. The last wave combines three paths. |
| `less_is_better` | Stand on raised red or blue before time runs out. The Theatre and Arcade stages have the same voting zones. Other players are hidden until reveal, when the rear and front light strips show one lamp per vote. The smaller occupied side scores; with fewer than three players neutral votes fill out the ballot. |
| `wait_for_it` | Everyone plays 18 simultaneous commands drawn from 55, one per family. Each has a common timer and one second of results. Every successful participation task pays one point. Future time limits adapt per command towards two-thirds completion using multiplayer results since server start, within two seconds of the default and never below three seconds. Solo and test games do not train the timer. Speed and quantity challenges award 3, 2 and 1 points to the top three positive results. Earlier completion of the same count wins the tie. Equal match totals share a place. Grass, wheat, snow, planting and painting use a shared field with pushing. Resources are first come, first served. Only bridge, tower and stair repairs have separate plots. |
| `color_floor` | Match the block in your hand on a circular festival stage 33 blocks across. Safe patches shrink from 2×2 to single tiles after stage six. Targets move at least two blocks after each drop and never reuse tiles from two stages ago. Every tile has a target within eight blocks. Across twelve stages the countdown falls from 4.4 to 1.7 seconds, with a two-second reveal after each drop. The palette grows from eight concrete colors to 32 materials including glazed terracotta. |
| `anvils` | Dodge ten staggered anvil waves on the 42×42 foundry floor or shelter under slabs. Relocation time shrinks from ten to six seconds, roofs move and become fewer and smaller. Anvil contact eliminates; punches push without damage from `anvils.pvpWave`. |
| `build_memory` | Copy the jury's model from memory on a screened private pad in the Archive or Observatory. Both studios keep the grid centered as it grows. First two models are small; later ones are larger, rotated or recolored. Study time grows from 12 to 19 s; build time grows from 20 to 55 s. Slots 7–9 hold a pickaxe, axe and shears; breaking your own blocks returns them. See scoring below. |
| `tool_race` | Mine exactly 50 blocks in a private glass shaft in the Geode or Reactor, with the same shuffled wood/dirt/stone sequence as everyone else. Use iron axe, shovel and pickaxe (slots 1–3); a wrong tool is slower, not fatal. Finish time ranks first; after three minutes unfinished racers rank by progress. |
| `hole_in_the_wall` | Dodge moving walls on Plus, Snake, Donut, Butterfly or Grid. Each has its own backdrop (aqueducts, jungle ruins with a two-tier waterfall, planets, hanging gardens or a neon skyline). Butterfly uses the Snake wall deck on diagonal bridges. Grid uses the Donut deck on intersecting lanes. It runs at night with embedded sea lanterns that keep the lanes lit through both shrinks. The other layouts use daylight. The floor shrinks at one and two thirds of the round with three-second warnings; the central Donut pit remains lethal. Walk, jump or crouch through shortcuts; precision routes appear after ten walls. Moving walls can be ridden but side contact pushes. No PvP; falling eliminates. Default two minutes (`holeInTheWall.durationSeconds`). |
| `furry_quest` | One sniper watches 40 animals from a farm watchtower; hiders blend in and complete secret tasks. See below. |
| `parkour_race` | Race through identical vanilla movement and building tasks in private lanes. See [Parkour Sprint](#parkour-sprint). |

**Build Memory** has 36 easy, 36 medium and 36 advanced models. Round 1 uses an easy model and round 2 uses a medium model on the 5×5 pad. Rounds 3–8 use advanced models on a 7×7 pad. The three pairs progress from 30–36 to 38–42 to 44–56 blocks. Models never repeat within a match. Every design fits in four vertical layers. Color variants keep related parts together. The guardian highlights missing, wrong and extra blocks. Orientation and upper/lower placement count. Sign text and automatic connections do not affect the score. The player with the most errors leaves, with ties broken by the time of the last edit, then roster order. If everyone builds perfectly, nobody leaves in rounds 1–3 and the slowest builder leaves starting in round 4. Tool Race, Anvils, Color Floor and Build Memory have fixed clear daytime.

**Furry Quest / Фурри-квест:** hold the spyglass to aim and release to shoot. The slot-2 marker uses right-click for gold and left-click for gray. Repeat the click to clear a mark. Hover over the marker or chase axe for controls. Hitting livestock scatters nearby animals for three seconds and blinds the hunter for ten seconds; the fourth livestock hit gives hiders the win. Hiders move and look normally from animal eye height. Each gets four distinct tasks, exactly one high-risk, in any order. The sidebar and private markers show destinations; nearby hints explain controls. Low-risk tasks are drinking, walking on six water bowls and foraging. Medium tasks are circling the oak three times, collecting/weaving wool for five seconds per station, catching three fish or swapping the scarecrow's hat. High-risk tasks are ringing the bell, playing the three audible chimes or staying near the purple-outlined double agent. Contact needs 15 seconds within four blocks, pausing outside and resetting after five seconds away. Once surviving hiders finish within the 150-second round, the sniper gets a final ten seconds; any hiders left alive share the win.

### Dubki VPN

Stand in an oak's ring to download your term paper. First to 100% wins. If the 135 seconds run out, the most data wins. Equal downloads share a place. Speeds double in the final 18 seconds.

Party Games, saved tournaments and the standalone queue `/play party dubki_vpn` share the same rules. The queue accepts 2–16 players. Practice with `/party test dubki_vpn` skips opponent gadgets and events that require other players.

| Players at round start | Layout | Fast routes |
| --- | --- | --- |
| 1–3 | Two opposite oaks | Gold pads on either side of the center |
| 4–5 | Three oaks in a triangle | One gold pad on each side |
| 6–16 | Four oaks around the plaza | Four diagonal gold pads |

The layout stays fixed during a round. The brightest Wi-Fi sign and the most filled bars indicate the fastest current connection. The number above each ring gives its speed in percent per second. Green means room to join. Yellow warns of a full or slowed connection. Red means switch oaks. Follow the arrow and green sparks. Sharing normally slows the connection. Exceeding its capacity stalls everyone in the ring. When a disruption leaves a single oak on the small court, that oak has room for everyone.

Right-click the feather to dash every four seconds, punch to push and sprint over gold to accelerate. Collect a diamond for 1.5%. Reach the next diamond at another oak within six seconds to get 3% instead. Diamonds respawn after 2.8 seconds with one or two players, 2.4 seconds with three to five and two seconds with six or more.

A one-use gadget arrives in slot 2 every 12 seconds. Right-click to use it. The feather and all four gadgets show one line explaining the action in the inventory and when selected. The cable pulls a rival and Change IP swaps places with one. Both reach 12 blocks. AdBlock protects against rival actions and event knockback for five seconds. Aim DDoS at an oak to jam it for 2.6 seconds.

A full round draws nine distinct events from 32. The first starts ten seconds in and the next eight start at 12-second intervals. The boss bar shows the goal until the first two-second event preview, then gives the current rule and timer during each event. A one-second subtitle tells players what to do. CAPTCHA, the camera and the button give a second cue when the action changes. Each group of three combines a simple rule and a physical challenge in either order, then a disruption. Every group includes at least one of the ten events from Cookie to Spam button below. The goose and the ad never share a group or appear back to back. The next multiplayer match skips events that actually started in the previous match, even across the standalone queue and tournaments. This history lasts until the server restarts. Practice leaves it untouched.

| Event | What to do |
| --- | --- |
| Dean's Wi-Fi | Take the single fast slot in the center. |
| Mobile hotspot | Stay within four blocks of the glowing player. The host earns more with every guest. |
| Group project | Gather under one oak. More players make it faster and everyone fits. |
| Student grant | Collect double-value diamonds, including roaming bonuses. |
| Gym class | Sprint anywhere in the courtyard to download at 1.8% per second. |
| Printer | Catch loose pages worth 3% on gold pads. A second batch appears after four seconds. |
| Library | Sneak in a ring for double download speed. |
| Bass | Jump the two glowing rings. A drum count precedes each wave. A personal chime and JUMP cue come just before the ring reaches you. Clearing the front edge counts even if you land on the back edge. |
| Flying slippers | Step out of the warning circles within 1.6 seconds. Watch for the second volley. |
| Copy homework | Punch a rival to steal 1.5% at most once every two seconds. |
| Beaver | Move off the oak with a severed cable for six seconds. |
| Cat torrent | The affected oak runs at half speed. |
| Kettle | The whole network loses power for two seconds. |
| Reverse | Leave the affected oak before it drains your progress. |
| Goose | Catch the goose, then dodge your classmates. Punch the carrier to take it after a short grace period. Whoever holds it at the bell gets 5%. |
| Cloud upload | Step onto gold to launch through an emerald worth 3%. Each cloud refills after three seconds. Leave the pad to launch again. |
| Oak CAPTCHA | Sneak and stand still on the court for two seconds to earn 3%. Halfway through, jump for another 3% even if you missed the first test. |
| Dean on a scooter | The dean lines up three charges at the current leader. Step aside once the lane appears. Anyone in its path can take the hit. |
| Family plan | Share an oak with your partner. A cable stretched over eight blocks pulls both ends together. Odd groups have one trio. |
| Recycle bin | Sneak to resist the suction or dive in to recover 2% once. The bin spits you back out. |
| Ad break | Click or run into the red X to restore Wi-Fi for everyone and collect 5%. Watch its feet. The ad times out after eight seconds. |
| RKN van | Clear the red lane. The van breaks one oak at a time, turns and makes another pass. DDoS pauses and the oaks regrow. |
| Cookie | Punch or right-click the giant cookie to kick it away. Score in any orange goal ring for 4%. The last kicker gets the credit. Follow the yellow ring for the next kickoff. |
| Parcel pickup | Run through the center to collect a box, then follow your arrow to the delivery oak for 4%. Each player gets one order. |
| Roach derby | Your first jump picks your lane. Land and jump again to boost your team's roach. Jumpers on the winning side get 3%. Ties pay both teams. |
| Lecture camera | Face away from the center for the first shutter, then face the camera for an ID photo worth 3%. A bad pose sends you flying. |
| Expulsion letter | The envelope homes in on the leader first. Punch it back to redirect it toward a distant rival. The first two returns per player earn 2% each. |
| Autosave | Move at least six blocks from your clock for 2%. After six seconds everyone returns to their marker with their progress intact. |
| Tech support | Each purple portal transfers you to the next oak. Take a second transfer for a one-time 3% bonus. |
| File compressor | Sneak to shrink under the rolling pin. It crosses the courtyard twice, turning 90 degrees between passes. |
| Noodle flood | Stand on gold for 2% when the broth boils or get launched. There are two boils. Sprint boosts pause during this event and Cloud upload. |
| Spam button | Click the center button on green. Amber is a decoy. False starts launch you away. The first valid click earns 4%. |

The van has a 40% chance to visit at 34 seconds when eligible. It skips the next multiplayer match after an appearance. The turn is signalled before the second pass. All props use vanilla displays, and the van only removes generated tree blocks inside the courtyard.

The previous 20-round default pool picks up this round automatically. For a custom pool, add `dubki_vpn` to `partyGames.modes` in `games/party.yml`. Saved sequences retain their chosen rounds.

## Gartic Phone

`/play party gartic_phone` is standalone for 2–12 players and excluded from Party Games pools. Write a private prompt in chat, then alternate building the latest text and guessing the latest build. Chains rotate one player each turn; only the previous contribution is visible. Play one turn per player (at least three in practice and two-player games), then reveal chains and authors in order. There is no winner or points.

Each private Creative plot measures **27×27 blocks** with **50 blocks of build height**. Use **E**, pick-block and an unrestricted hotbar. Press **Sneak + swap hands** (Shift+F) to lock your build. Both manual and timed submissions preserve block states, signs, container contents and entities inside the plot, including mobs, armor stands and item frames. Players are excluded. Chat answers lock immediately and are limited to 120 characters. Chat keeps the full prompts and guesses. Long entries appear as previews above the hotbar or during the reveal. Ready players can finish a turn early together. On timeout missing prompts get a starter, unfinished builds are saved, and missing guesses are marked. Leaving withdraws you; reconnect to spectate.

Mobs stay in place. Left-click an entity in your plot to remove it while building. Once you submit, the scene is locked for guessing and replay.

`garticPhone.promptSeconds`, `buildSeconds`, `guessSeconds`, `revealSeconds` default to 30/270/30/6 respectively, with reveal counted per contribution. The first upgrade changes the former 90-second build default to 270 seconds and preserves other configured durations.

## PvP and Sumo

### Round-robin BO3

`pvp` and `sumo` support 2–12 players. Each pair plays once in rotating tours; odd rosters have byes. Duels run one at a time and waiting players spectate. Win two rounds for three tournament points. Draws replay; tied points compare direct meetings, then tied leaders play randomly seeded extra BO3s for the title with no additional league points. Leaving/disconnecting withdraws for the tournament and incomplete matches are forfeits; if both withdraw neither scores. Rejoining only spectates.

PvP draws two distinct classes, swaps kits and sides in round two, and gives both players the same random class in a deciding round. Equipment, health, abilities and the arena reset each round. Five-second countdowns freeze movement, building and combat; deaths pause results for three seconds and same-tick mutual kills draw. After 90 seconds the border shrinks for 30 seconds; if both survive, health plus absorption decides. Set `pvp.roundSeconds`, `pvp.countdownSeconds` and `pvp.intermissionSeconds`.

Admins can run `/party duel <class_A> <class_B>` with exactly two free players. `/party classes` lists IDs 1–15; `-1` draws independently and duplicate classes are allowed. The command author is A (console uses alphabetical order). Chosen kits open the BO3, then swap; round three is still a shared random kit. For example `/party duel 11 14` is Lancer against Thunderer.

Sumo gives a Knockback I stick on a round 19-block platform overlooking a mountain shrine with no health damage, armor, building or hidden floor. Sprinting hits push farther; bare hands are weaker. A fall loses the round; a same-tick double fall replays it. Starts are eight blocks apart and swap in round two. The arena loses its outer ring after 45 seconds, then one every three seconds; it is restored between fights. The five-second countdown and three-second result pause apply. Set `sumo.roundSeconds`, `sumo.countdownSeconds` and `sumo.intermissionSeconds`.

### One-life variants

`pvp_ffa`, `pvp_ffa_plus`, `sumo_ffa` and `pvp_select` support 2–16 players. Everyone starts around a circle. Last survivor wins three points, a simultaneous final elimination draws, and a reconnect does not grant another life. Group PvP (`pvp_ffa`) rolls independently from the 15 classic classes; **Group PvP+** (`pvp_ffa_plus`) clones Group PvP rules and expands the random pool to **39 classes** (the same 15 classic classes plus 24 extra classes below). Repeat classes are possible. Fire and frost abilities pick nearby visible opponents, while lightning can hit multiple targets. After the three-second death screen, use spectator controls to follow survivors. Group Sumo spectators move immediately when they fall.

**Choose Kits** (`pvp_select`) uses the same group PvP rules but opens a private kit menu first. Click a class and use the hotbar star to reopen/change it. Choices lock when all are ready or 30 seconds pass; missing players receive a random kit. The ordinary countdown then begins. Duplicate choices are allowed.

PvP overtime starts after 180 seconds and shrinks the border for 30 seconds, then continues to the last survivor without a health tie-break. Group Sumo starts shrinking after 45 seconds. Both are configurable via `pvpFfa.overtimeSeconds` and `sumoFfa.overtimeSeconds`.

### PvP classes and terrain

PvP, group PvP, Arms Race and One Shot randomly choose Stone Courtyard, Desert Ruins, Tide Docks, Sun Court or Orbit, symmetric protected **49×49** arenas. The same map persists within a session. Outside the border each direction has its own landmarks. For example, look for the windmill and airship in Stone Courtyard or the pyramid and oasis in Desert Ruins. PvP players can place wool up to five blocks above the floor, but cannot damage original cover or escape via the open roof. Placed blocks and projectiles reset between rounds. Crafting and dropping are disabled.

All classes have 20 HP, unbreakable gear, 32 wool (Engineer and Architect 64), shears and 16 steak in slot 9. Eat for vanilla regeneration. Class descriptions appear in chat and the slot-8 ability tooltip. Helpful splashes affect the caster only, harmful ones active opponents only.

| Class | Kit and slot-8 ability |
| --- | --- |
| Guardian | Shield, stone sword and heavy armor. Bastion: Resistance II and self Slowness I for 4 s, 22 s cooldown. |
| Ranger | Power I bow and wooden sword. Retreat: backward dash + Speed I for 4 s, 16 s cooldown. Special arrow stock below. |
| Berserker | Iron axe and backup stone sword; melee heals half a heart every 3 s at most. Blood Fury: costs a heart for Strength I + Speed I for 4 s, 22 s cooldown; cannot kill the caster. |
| Duelist | Sharpness I iron sword and two pearls; backstabs add 2 damage every 5 s at most. Lunge: forward dash + Speed I for 3 s, 14 s cooldown. |
| Mage | Knockback I ritual blade and 14 splash potions. Magic Stock: restores one each harming, poison, slowness and nausea (cap two each), not healing; 24 s cooldown. |
| Engineer | Quick Charge III/Piercing I crossbow, stone sword, 64 wool. Fortify: four absorption hearts for 6 s and up to 16 more wool (cap 64), 24 s cooldown. |
| Aerial Knight | Density I & Wind Burst I mace, backup sword, eight wind charges and Feather Falling III boots. Wind Leap: jump upward and refill up to four charges (cap eight); no Slow Falling to interfere with mace attacks. 20 s cooldown. |
| Paladin | Iron sword and shield. Purify: heal 1.5 hearts, clear debuffs/fire and add 2 s of Resistance I, 24 s cooldown. |
| Cryomancer | Sharpness I stone sword and 16 snowballs. Snowballs deal no health damage but inflict Slowness IV for 4 s and Weakness I for 3 s on players/mounts, at most once per half second. Frost: refill up to eight snowballs (cap 16), gain Speed I and slow a visible nearby opponent, 20 s cooldown. |
| Pyromancer | Fire Aspect I sword, Flame I bow and permanent Fire Resistance. Flare ignites a visible opponent within eight blocks for 5 s; 20 s cooldown, no target costs nothing. |
| Lancer | Netherite spear, backup stone sword and one saddled, armored horse on Go. Horse cannot be resummoned/healed. Spur boosts the horse or gives Speed I on foot for 3 s, 10 s cooldown. |
| Harpooner | Loyalty III trident (+2 melee damage) and backup sword. Dry Riptide spins for 0.6 s with moderate knockback and up to 6 pre-armor damage once per target; shields block. 20 s cooldown. Wait until the trident returns to activate. |
| Thunderer | Iron axe gives Glowing for 3 s on an unblocked hit, every 8 s at most. Thunderstrike targets a block within 48; preview is gold when ready, red on cooldown. After a 1 s warning, exposed enemies within three blocks take 8→3 damage; the strike cannot harm its owner or change terrain. 3 s cooldown. |
| Demolitionist | Blast Protection II chestplate, stone sword and 12 primed TNT charges. Right-click slot-4 TNT to place; left-click to throw. Carpet Bombing previews a 7×7 zone within 48 blocks and drops nine weaker TNT after a half-second warning; also refills up to four charges (cap 12), 18 s cooldown. |
| Shadow | Diamond sword, light leather and two private Invisibility splashes (up to 20 s each). Invisibility hides armor, not held items; fire/Glowing still reveal you, hits do not cancel it. Hit with the Dark Wand in slot 8 for 2 s of Blindness and 3 s of Slowness, no damage, 20 s cooldown; blocked hits do not spend it. |

#### Extra Group PvP+ classes (`pvp_ffa_plus`)

| Class | Kit and slot-8 ability |
| --- | --- |
| Chronomancer | Iron sword and medium armor; records position and HP every second. Time Rewind teleports you back 4 s (if inside the safe zone), extinguishes fire and restores up to 3 lost hearts; 20 s cooldown. |
| Necromancer | Soul Scythe (melee Wither I for 2.5 s every 6 s) and Harming splash. Raise Undead summons two loyal 10-HP zombies for 14 s that hunt nearby opponents; 22 s cooldown. |
| Grappler | Iron sword and Grappling Hook (fishing rod zips you to blocks every 4 s or yanks an enemy toward you every 5 s). Anchor Yank pulls all visible enemies within 9 blocks for 3 damage and Slowness II; 16 s cooldown. |
| Juggernaut | Diamond axe, backup stone sword, diamond/netherite armor (+0.4 chest knockback resistance) and permanent Slowness I. Seismic Slam leaps and slams after 0.4 s for 7→3 damage in 5 blocks, launches foes and grants 2 absorption hearts; 18 s cooldown. |
| Vampire | Crimson Fang and light crimson armor; melee heals 1.5 HP every 2.5 s and deals +2 execute damage at ≤50% HP every 4 s. Bat Swarm dashes with Speed II, Jump II and Absorption, biting a visible enemy within 7 blocks for 4 damage and 3 HP heal; 18 s cooldown. |
| Spider | Sharpness I stone sword, permanent Jump Boost I, 6 temporary cobwebs (8 s) and melee Poison every 6 s. Web Snare shoots a cocoon spawning a 5-block temporary cobweb cross (5 s), slowing/poisoning caught foes and refilling +2 cobwebs; 16 s cooldown. |
| Voidwalker | Iron sword and 2 Ender Pearls that deal zero self-damage and grant Speed I for 2 s. Spatial Swap trades places with an aimed visible enemy within 28 blocks, applying Blindness + Nausea to them and Absorption to you; 20 s cooldown. |
| Samurai | Katana (diamond sword); every 3rd consecutive hit within 5 s deals +4 Iaijutsu damage and grants Speed II. Deflect Stance lasts 1.5 s: negates the first hit, counters melee attackers for 5 damage + knockback, grants Strength I + Speed II and halves cooldown; 16 s cooldown. |
| Sniper | Piercing III crossbow, Spyglass and unlimited arrows; crossbow hits from ≥14 blocks deal +4 damage and apply Glowing. Railgun Shot fires an instant 48-block beam for 9 damage (11 past 18 blocks) with Glowing and Slowness II; 16 s cooldown. |
| Druid | Stone sword, Thorns II bark armor (2 melee lashback damage + Slowness III every 4 s) and 2 heals. Sacred Grove plants a 6 s radius-4 aura that heals/protects you and damages/slows enemies inside; 22 s cooldown. |
| Graviton | Knockback I sword, permanent Jump Boost II and complete fall-damage immunity. Singularity spawns a 3 s vortex up to 32 blocks away that pulls visible enemies inward before imploding for 5 damage; 20 s cooldown. |
| Gambler | Sharpness III golden sword; every 3 s melee rolls a bonus (Lucky Crit, Heal, Jinx or Knockback). Roll the Dice triggers 1 of 6 outcomes: Jackpot buffs, Golden Shield, Chaos Nova, Phantom Rush + Pearls, Curse Wave, or a half-cooldown Bust; 16 s cooldown. |
| Architect | 64 wool, Power I bow and renewable arrows. **Bastion** (16 s cooldown) — Raise a 5×3 wall with a firing slit two blocks ahead for 8s. Shears can cut through it. |
| Trapper | Mine deals 10 damage and slows for 2.5s. Multishot crossbow with renewable arrows. **Pressure Mine** (16 s cooldown) — Place red wool on the floor within 6 blocks. The mine arms after 1s and catches the first enemy within 2.5 blocks until it expires at 14s. |
| Sentry | Turret deals 3 damage per second. Guard it against shears with your shield. **Auto Turret** (20 s cooldown) — Place orange wool on the floor within 6 blocks. For 6s it shoots the nearest visible enemy within 12 blocks. |
| Bankshot | Quick Charge I crossbow with renewable arrows. **Ricochet** (14 s cooldown) — Fire a 45-block beam that bounces up to three times. The first enemy hit takes 7 damage plus 2 per bounce. |
| Disc Thrower | Sweeping Edge II iron sword and an Ender Pearl for repositioning. **Chakram** (14 s cooldown) — Throw a disc up to 14 blocks. It returns to you, dealing 6 damage per enemy on each pass. |
| Corsair | Iron axe to break shields and a backup stone sword. **Grapeshot** (15 s cooldown) — Fire a cone up to 9 blocks and recoil backwards. Deals up to 12 damage at point blank, less at range and along the edges. |
| Falcon | Feather Falling IV boots. No fall damage during your dive. **Dive** (16 s cooldown) — Launch from the ground. Hold Sneak in midair to dive forward. Landing launches nearby foes within 3.8 blocks and deals 8 damage. |
| Monk | Fast staff with iron sword damage and Knockback I. **Wind Palm** (18 s cooldown) — Repel visible foes within 5 blocks. For 5s enemy arrows that hit you heal 1 heart instead of dealing damage. |
| Weaponmaster | Switch between iron sword and axe within 3s for +3 damage on the next strong hit against the same target. **Steel Whirl** (18 s cooldown) — Strike visible enemies within 3.5 blocks three times over 2.25s for 4 damage per pulse. The whirl follows you. |
| Inquisitor | Power I bow, renewable arrows and a speed potion. **Seal of Reckoning** (18 s cooldown) — Mark a visible enemy in your sights within 16 blocks. They take 10 damage after 4s unless they hurt you first. |
| Exorcist | Transfers last up to 5s at level II or lower. Permanent class traits stay intact. **Exorcism** (16 s cooldown) — Aim at a foe within 16 blocks. Steal one combat buff, transfer one debuff to them and inflict Weakness for 3s. |
| Phoenix | Fire Aspect I iron sword. Rebirth extinguishes you. **Rebirth** (24 s cooldown) — For 4s the first lethal hit from an enemy leaves you at 3 hearts with Resistance II for 1.5s. |

Shears can dismantle cyan walls, red mines and orange turrets. They also disappear when their owner leaves the fight. Exorcism takes the first temporary buff in order of Strength, Resistance, Regeneration and Speed. It passes on the first of Wither, Poison, Blindness, Slowness and Weakness.

All kits with a bow or crossbow get renewable ordinary arrows. Ranger also starts with ten of each special arrow (finite): damage, slowness, poison, weakness, nausea, spectral, then ordinary in inventory slots 10–16. Move a stack to the offhand to prioritize it. Mage stock is two each of Harming I, Poison I, Slowness I, Nausea and Weakness I, three Healing I, and one Speed I; its refill only affects the four designated offensive stocks.

Demolitionist can have four manual charges live. Place every 0.3 s or throw every second; a successful placement can still occur while throwing is on cooldown. The 1.5-second fuse deals up to 16 damage before armor/cover. Direct contact with an enemy or their horse detonates thrown TNT early for half damage, with no extra direct hit. Airstrike charges have separate tracking and a lower damage cap. No PvP TNT breaks blocks; explosives may hurt their owner.

## Arms Race and One Shot

**Arms Race** (`arms_race`, 2–16) is a ten-minute FFA. A kill with your current weapon advances one stage and heals two hearts. Everyone wears chainmail; arrows refill, but passive regeneration is off. Bare hands, bow melee and earlier-stage projectiles cannot advance or deal damage. Environmental deaths credit a valid last hit within eight seconds if the attacker still has the same stage.

The chain is diamond sword → iron sword → diamond axe → stone sword → iron axe → bow → crossbow → stone axe → wooden sword → wooden axe → golden sword → **golden shovel**, whose kill wins. Timeout ranks by kills, then fewer deaths, then earliest arrival at the current stage. No kills is a draw. Standalone scoring is one point per qualifying kill plus three for the winner. Settings: `armsRace.durationSeconds`, `countdownSeconds`, `respawnSeconds`, `spawnProtectionSeconds` under `armsRace`.

**One Shot** (`one_shot`, 2–16) uses the same five arenas, a wooden sword, a bow and one arrow, no armor. Any bow hit is lethal even partially charged. Kills (including sword kills) grant one arrow. Missed arrows cannot be recovered; if empty for ten seconds one comes back. Picking up or earning an arrow cancels refill. An arrow or shield pickup appears every six seconds by default, at most three at once, and lasts 30 seconds. A shield blocks one damage event from any side and cannot stack; arrows stack to 64. Full players leave the pickup for others. Placements compare kills only, with 3/2/1 points. Default two minutes; set `oneShot.durationSeconds` and `oneShot.bonusSeconds`.

Both modes respawn after at least three seconds at a spawn away from opponents, with two seconds of protection that ends when attacking. Arms Race keeps the weapon stage; One Shot starts each life with one arrow and no shield. Old-life projectiles are removed. Reconnects preserve progress/statistics and use the respawn timer; late joiners spectate. A lone remaining player triggers a 15-second reconnect window outside solo practice. Arena editing, item drops and crafting are off.

## TNT Run, Mob Count and Rhino

All three are one-life games for 2–16 players with a shared five-second `survival.countdownSeconds`. Health damage, PvP, building and crafting are off. Falling or leaving eliminates you; reconnects spectate. The last survivor wins and simultaneous final falls draw. At a time or round limit, surviving players share victory, three points each. Solo practice lasts until falling or reaching the limit.

- **TNT Run (`tnt_run`):** run over three TNT layers in daylight, six blocks apart. Flush lights on the lower levels collapse like the surrounding tiles. Archipelago links seven, six and eight circular islands with radial bridges and a lower boardwalk. Turbine changes blade count and reverses the curve on the middle floor. Honeycomb rotates hexagonal pads linked by narrow necks. All three layouts start on a continuous launch ring. Every floor block collapses, including colored rims, planks and bridges. A stepped-on tile turns red and vanishes after half a second; standing still does not refresh it. Every 30 s the collapse delay shortens to a minimum of three ticks. There is no hidden support beneath the last layer. Set `tntRun.durationSeconds` (default 180) and `tntRun.collapseTicks`.
- **Mob Count / Пересчёт (`mob_count`):** count the harmless mobs by species on the village green. The surrounding market and orchard contain no extra mobs. After they vanish, the number prompt asks which species appeared that many times. From the hub, run to the corresponding labeled sector; the other sectors, separators and hub fall away. Starts at four species/ten mobs; grows to five species/up to 60 mobs. Count time goes from ten to six seconds, with a three-second hub freeze and ten seconds to answer. Set `mobCount.countSeconds`, `answerSeconds` and `rounds` (default twelve) under `mobCount`.
- **Rhino / Носорожий переполох (`rhino`):** Beyond the arena stand a sandstone arch, an acacia grove, banded mesas and a suspension bridge. Glowing ravagers commit to a straight charge that knocks you back. Two start, up to six join as charges accelerate every 45 s. After 45 s the floor shrinks a ring every 15 s to radius five; new holes open every 45 s while the central refuge remains solid. Pick up one orange mine bottle at a time and right-click to throw. Its fuse starts at spawn, defaults to eight seconds, and never resets on pickup, throw, drop or bounce. Explosions push but do not hurt or break blocks. Set `rhino.durationSeconds` (default 240), `ravagers`, `mineFuseSeconds` and `mineSpawnSeconds` under `rhino`.

## Parkour Sprint

`parkour_race` draws seven or eight distinct tasks from 24, with the same order for everyone. A covered grandstand marks the back of every starting platform. Face away from it to start the race. A procedural skyline follows the height of the route, with balloons and floating islands outside the sealed course. It builds in the same 4,096-block batches. Parallel lanes are identical; you can see but cannot interact with other racers. The default four-minute limit is `parkourRace.durationSeconds` (60–600 s). Land grounded, not gliding or riding, on the next quartz checkpoint. Clock in slot 9: left-click for a hint, right-click to reset the current attempt. A private green outline, direction arrow, distance and height difference show the next checkpoint.

Every checkpoint grants a fresh exclusive kit and clears previous building, water, items, vehicles, effects and projectiles. Clock reset restores the current kit and clears that attempt without resetting the race timer. Native damage applies; a lethal or out-of-bounds attempt resets before it can claim the destination. Checkpoints cannot be skipped with Elytra. PvP, drops and crafting are off. Finish order comes first; after timeout, rank unfinished racers by checkpoint and progress in section, sharing exact ties. Leaving withdraws; reconnecting only spectates.

| Task | Kit and route |
| --- | --- |
| Bridge | 22 wool and shears; cross an 18-block gap. |
| Wind ascent | 36 wool and eight wind charges; climb 28 blocks at the wall. |
| Water drop | One bucket for a 44-block drop. |
| Midair chest clutch | Jump to the chest six blocks past the edge, take its bucket (hover and press hotbar 1), then clutch the 56-block fall. Place water in the bottom three rows only. |
| Scaffolding tower | 30 scaffolding for a 24-block climb. |
| Ladder wall | 24 ladders for a 20-block climb. |
| Slime rebound | Four slime blocks; place on the bare landing pad 36 blocks down and bounce to the next island. |
| Pearl throw | Three pearls for a 32-block gap. |
| Swim tunnel | One bucket and a dry one-block-high tunnel with alternating openings. Place and move the water source. |
| Ladder clutch | Eight ladders for a last-second catch on the three-block bottom support. |
| Cobweb clutch | Three cobwebs and shears for a 28-block drop. |
| Elytra flight | Elytra and one Flight Duration 2 rocket; gain altitude first, then glide to the landing. |
| Ladder traverse | 12 wool + 12 ladders to cross 20 blocks from narrow ledges. Alternate blocks and side-mounted ladders. |
| Block staircase | 32 wool and shears; bridge up and forward by 14 blocks. |
| Flower-pot staircase | 16 wool and 18 pots. Place a pot on each wool block and attach the next wool to its forward face, one block up and forward. Build only in the central marked three columns; broken supports do not drop. |
| Low-ceiling hops | Cross short holes under a two-block ceiling, without items. |
| Riptide launch | Riptide III trident and a starting pool. |
| Water ascent | Bucket and a wall for a 20-block climb. |
| Powder-snow clutch | Powder snow bucket for a 40-block drop. |
| Wind-charge clutch | Three wind charges for a 44-block drop; burst one into the floor just before landing. |
| Honey-wall slide | Catch the six-block-high honey side near the bottom of the 36-block drop. The solid cap is not a safe landing. |
| Boat slalom | Oak boat, water and three offset gates. Dismount to claim the checkpoint. |
| Ice-boat chicane | Oak boat and an 80-block packed-ice road with long curves and guardrails; walking is legal. |
| Wind-charge hops | Four wind charges and a raised middle ledge. |

## Magic Battle / Магическая битва

`magic_battle` is standalone for 2–12 players, outside the Party Games pool. One life, no native melee or vanilla regeneration. Last survivor wins; podium awards are 3/2/1. Start with 64 wool and up to two chosen basic wands. You have 30 seconds to choose and confirm one or two of Firebolt, Ice Lance, Gale, Stone Shot, Mend and Rift. The slot-5 book reopens selection until lock. Timeout keeps a partial choice, or gives Firebolt + Ice Lance if empty. Players stay frozen until the combat countdown ends.

Ordinary wands cast one fixed spell on right-click. Glinting wands have two from the same school: right-click first, left-click second, sneak to preview the second aimed spell. Cooldowns are per player and spell, even across wands; item tooltips show both costs/timers. Mana starts at 100 and regenerates 7/s, plus 5/s near the central lighthouse. Aimed spells show a private preview and a public warning after committing. Projectiles generally travel at 3.2 blocks/tick (Fireball and Frozen Orb at 2), with 96-block maximum range.

Each chest offers two random wands and 16 wool, shared among all viewers. Any spell can appear; each wand has a 25% chance to roll a second spell. Chests refresh when reopened after 45 seconds; they do not restore mana. Claim items by clicking; if full, they remain. Sneak + right-click to cast or place wool without opening a chest. Wands can be moved, dropped and looted in combat.

Cover blocks projectiles and offensive areas. Mine terrain/builds with a non-wand item; Fireball, Meteor, Earthquake and Erosion can also break terrain. Temporary structures expire; the arena is disposable. Death gives a three-second death screen, then spectating; reconnecting does not give a second life. After 180 s the border shrinks toward the lighthouse over 30 s and increasing damage checks camping. Set `magicBattle.roundSeconds`, `countdownSeconds` and `chestRechargeSeconds` under `magicBattle`.

### Spells

Damage and healing are in HP (two per heart).

| School | Spell | Mana / cooldown | Effect |
| --- | --- | --- | --- |
| Fire | Firebolt | 16 / 1.8 s | 6 damage and 3 s burning. |
| Fire | Fireball | 32 / 5 s | 10→4 damage in radius 3, 4 s burning and terrain damage. |
| Fire | Meteor | 50 / 12 s | 1.2 s warning, 14→4 damage in radius 4.5. |
| Fire | Flame Cone | 26 / 4 s | Visible cone up to 8 blocks: 7 damage and 4 s burning. |
| Fire | Cinder Rain | 38 / 9 s | 1 s warning, radius-4 zone up to 48 blocks away for 5 s; 3 damage/s and fire. |
| Fire | Phoenix Step | 24 / 6 s | Dash and leave a 3 s flame trail, 3 damage/s and fire; no fall immunity. |
| Fire | Combustion | 30 / 7 s | Consume burning on visible enemies within 10 blocks for 10 instant damage. |
| Ice | Ice Lance | 14 / 2 s | 5 damage and Slowness II for 3 s. |
| Ice | Frost Nova | 30 / 6 s | Visible foes within six blocks take 6 damage and Slowness III for 2 s. |
| Ice | Ice Wall | 25 / 7 s | Temporary 5×3 wall within 12 blocks for 8 s; no suffocation. |
| Ice | Blizzard | 36 / 9 s | 0.7 s warning, radius-4 blizzard within 48 for 5 s; 2 damage/s and Slowness II. |
| Ice | Frozen Orb | 28 / 5 s | Reflectable explosion: 6→3 damage in radius 3.5 and Slowness II for 4 s. |
| Ice | Ice Armor | 26 / 10 s | Six temporary absorption HP for 5 s. |
| Ice | Shatter | 28 / 6 s | Cone up to 9 blocks: 11 damage if slowed and consumes Slowness, otherwise 4. |
| Storm | Gale | 18 / 3.5 s | 4 damage and strong knockback. |
| Storm | Wind Step | 20 / 5 s | Dash and lift, usable in midair. |
| Storm | Thunderstrike | 38 / 6 s | 0.8 s warning, 10→4 damage in radius 3, 4 s Glowing. |
| Storm | Chain Lightning | 36 / 8 s | Aim within 36, up to two jumps within eight blocks each, 8/6/4 damage. Cover blocks. |
| Storm | Updraft | 28 / 9 s | 0.7 s warning, radius 3 within 48 for 4 s; lift everyone and deal 1 damage/s to foes. |
| Storm | Dispel | 30 / 9 s | Remove visible enemy spells/zones within seven blocks, push nearby enemies and deal 2 damage. |
| Storm | Skyhook | 22 / 6 s | Launch toward a block within 32; no wall bypass or fall immunity. |
| Earth | Stone Shot | 14 / 2 s | Accurate projectile for 7 damage. |
| Earth | Earth Bridge | 25 / 6 s | Up to 12 planks ahead, lasting 20 s. |
| Earth | Earthquake | 40 / 8 s | 0.7 s warning; 8 damage and launch in radius 5. |
| Earth | Stone Dome | 34 / 12 s | Breakable 5×5 roofed shelter for 5 s; skips occupied blocks. |
| Earth | Fault Line | 30 / 7 s | Narrow ground wave up to 20 blocks, 8 damage and launch; stops at cover. |
| Earth | Erosion | 24 / 7 s | 0.7 s warning, then break blocks in radius 4 up to 48 blocks away; no damage. |
| Earth | Stone Pillar | 22 / 6 s | Lift yourself three blocks for 8 s; needs clear space. |
| Life | Mend | 24 / 7 s | Heal 6 HP; full health spends nothing. |
| Life | Aegis | 28 / 8 s | Reflect projectiles once each and halve other damage for 3 s. |
| Life | Sanctuary | 40 / 18 s | Radius-4 zone for 6 s; caster gains 1 HP and 8 mana/s while inside. |
| Life | Purify | 18 / 6 s | Clear a harmful effect, fire or freezing and heal 2 HP; needs something to cleanse. |
| Life | Second Wind | 55 / 30 s | Next lethal hit within 8 s leaves 6 HP and extinguishes you; no void protection. |
| Life | Life Tether | 24 / 6 s | Reflectable projectile deals 5 damage and heals caster 2 HP on a damaging hit. |
| Life | Mana Channel | 8 / 18 s | At ≤65 mana, stand still without casting for 2 s to regain 48. Damage or motion interrupts without refund. |
| Void | Rift Bolt | 20 / 3 s | 7 damage, drain up to 8 mana and take half for yourself. |
| Void | Blink | 26 / 6 s | Up to ten blocks along gaze, respecting walls, bodies and border. |
| Void | Gravity Well | 45 / 12 s | 0.7 s warning; pull visible foes within five blocks and deal 2 damage/s for 3 s. |
| Void | Silence | 28 / 9 s | Reflectable projectile deals 3 damage and blocks casting for 2 s, not movement or building. |
| Void | Exchange | 42 / 14 s | Swap with an enemy within 24 blocks; both must be grounded, clear and inside the border. |
| Void | Rewind | 30 / 12 s | Return to position three seconds ago, not health, mana or cooldowns. Needs an unoccupied in-bounds destination. |
| Void | Dark Veil | 32 / 10 s | 5 s invisibility, held items visible; leave a radius-5 veil that briefly blinds visible enemies inside. |

### Lighthouse map setup and attribution

**Lighthouse (SW-Lighthouse)** was built by **JangoMango**, published by **NetherGames Network**, and is licensed [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Obtain the [pinned Bedrock world](https://github.com/NetherGamesMC/assets/tree/5cfda13ef2873c3a048d4a665fe100d1d24542b1/Skywars/arenas/SW-Lighthouse) and its spawn metadata from [`Skywars/arenas.yml`](https://github.com/NetherGamesMC/assets/blob/5cfda13ef2873c3a048d4a665fe100d1d24542b1/Skywars/arenas.yml) at the same revision. Keep attribution and identify the conversion when redistributing it; see [NOTICE](../../../../../../../../NOTICE). The converted terrain uses Java block states and coordinates, with twelve original island spawn columns and chest positions; it does not import source entities, chest contents or executable code.

The map is not bundled or downloaded at runtime. Place the conversion at `maps/magic/lighthouse.bin.gz` under the plugin data folder. Put the Bedrock world's `db/` and the pinned `arenas.yml` side by side in a local source directory, then run the [converter](../../../../../../../../src/checks/tools/import_magic_lighthouse.py) from the repository root:

```sh
data_dir=plugins/PotatoMinigames
python3.12 -m venv /tmp/magic-map-converter
/tmp/magic-map-converter/bin/pip install amulet-leveldb==1.0.7 PyYAML==6.0.3
/tmp/magic-map-converter/bin/python src/checks/tools/import_magic_lighthouse.py /path/to/lighthouse-source "$data_dir/maps/magic/lighthouse.bin.gz"
```

The plugin constructs a fresh match copy in slices; no client pack or WorldEdit is needed.

## Miners / Битва шахтёров

`miners` supports 2–12 players. Start in a private 16×16×16 stone box with the same ore quotas as everyone else, but a different layout. You get an Efficiency III iron pickaxe, stone sword, leather armor, 64 cobblestone, Night Vision and Haste I, but no food. After a frozen countdown, mine privately for 25 seconds. Then the protected partitions become mineable diorite and PvP begins. Hover over the compass for the ore rewards. Once the mines open, the compass tracks the nearest survivor.

Equipment upgrades replace only a weaker item of the same type, wherever it was moved. Consumables and ammo drop for pickup. Ordinary/good/rare rolls are 70/25/5%; armor and combat enchants reach II, mining Efficiency V. There is no guaranteed upgrade from each ore.

| Ore | Count per box | Rewards |
| --- | ---: | --- |
| Coal | 80 | Food or upgraded pickaxe. |
| Iron | 64 | Armor; 6% chance of a shield. |
| Diamond | 24 | Sword/axe/bow/crossbow upgrades; 1/60 chance of a Density mace with four wind charges. Ranged finds include regular and spectral ammo. |
| Lapis | 24 | Combat splashes, regeneration/fire resistance and rare strength/absorption. Detection Potion (2.5%) reveals all other survivors for 5 s after preparation. |
| Redstone | 32 | TNT, pearls, wind charges, cobwebs, Gust Feathers (dash) or Leap Charms (upward launch). Right-click charms in combat; shared one-second cooldown, no fall immunity. |
| Emerald | 8 | 10% chance of one Totem of Undying (hold it to revive); otherwise good/rare rewards or a golden apple. |
| Gold | 16 | +1 (80%) or +2 (20%) max hearts, capped at fourteen total. Only new hearts are filled. |
| Lapis block | 8 | One random finite mining perk. |

| Mining perk | Use |
| --- | --- |
| Drill | Mine normally for a 3×3 plane perpendicular to aim; three completed breaks. |
| Tunnel Borer | Right-click to dig ten cells along the aimed line. |
| Ore Vision | Private ore outlines within eight blocks for three seconds. |
| Lucky Vein | Next three ordinary ore rolls use 50/40/10 odds. Gold and perk blocks do not spend it. |
| Sifter | Next twenty natural stone blocks each have a 15% consumable chance. |
| Mining Bomb | Right-click placement mines a three-block-radius sphere. In combat it can damage any player within four blocks, including the owner. |
| Geological Audit | For twenty seconds, count ore within five blocks, including neighbors. |

Perks except the Drill are main-hand right-click items. Invalid targets or attempts to activate an already active perk do not spend a charge. Walls stop mining; an ore only pays once. In combat, right-click TNT to place or left-click to throw, with a 2.5-second fuse, 0.3 s placement and 2 s throw cooldowns, up to four live charges. TNT mines editable terrain and uses the same loot rules. The arena shell is protected and placed cobblestone does not pay loot. Mining cobblestone is capped at 128 carried blocks.

After three minutes of combat, survivors glow and the zone shrinks for two minutes to 4×4. The translucent walls do not block mining or movement; outside damage starts at 2 HP/s and increases after the shrink. Nametags are hidden before the finale; Detection Potions and spectral hits temporarily reveal opponents. Last survivor gets three points; simultaneous final deaths draw. Death shows the killer and a three-second screen; reconnecting only spectates. Set `miners.preparationSeconds`, `combatSeconds` and `finaleSeconds` under `miners`.

## Checks

Run the affected Gradle `checkParty*` / mode-specific check. See [Paper fixtures for Parkour and PvP](../../../../../../../../src/checks/native/parkour/README.md) and MockBukkit fixtures for [One Shot](../../../../../../../../src/checks/mock/one-shot/README.md) and the [Party menu](../../../../../../../../src/checks/mock/party-menu/README.md).
