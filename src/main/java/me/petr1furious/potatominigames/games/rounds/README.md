# Rounds

Join from the lobby compass or with `/play rounds [mode]`. Draft stackable weapons and synergy cards between fast arena rounds to build combos and outscore opponents.

## Modes

| Mode | Players | Rounds | Draft picks (starter + per round) | Rules |
| --- | --- | ---: | --- | --- |
| `group` | 2–16 | 3 | 4 (1 weapon + 3 perks) + 3/round | Standard Group PvP; 10 cards total. |
| `endurance` | 2–16 | 5 | 3 (1 weapon + 2 perks) + 2/round | Longer 5-round progression; 11 cards total. |
| `duel` | 2 | 3 | 4 (1 weapon + 3 perks) + 3/round | 1v1 BO3 (first to 2 round wins); excludes FFA-only cards, kill points and Leader Bounty. |
| `chaos` | 2–16 | 5 | 3 (1 weapon + 2 perks) + 3/round | 15 cards total, boosted high-rarity odds and round-level arena mutators. |

## Draft, scoring and anti-snowball

- **Draft flow:** The first starter pick offers strictly weapons; remaining slots offer perks and up to **3** total weapons (`MAX_WEAPONS = 3`). Cards with shared tags gain a **1.15×** affinity weight, `requiresProjectile` perks only appear once you hold a projectile weapon, and `META_PLAGIARISM` is excluded from starter drafts. Each draft begins with 1 reroll (up to 4 with underdog and card bonuses). Timeout auto-picks avoid Cursed cards whenever any non-cursed option is offered.
- **Rarities:** Cards roll across five tiers with `(base / underdog / chaos)` weights: **Common** (`46/38/30`), **Rare** (`30/32/30`), **Epic** (`14/17/22`), **Legendary** (`5/7/10`) and **Cursed** (`5/6/8`). `META_GAMBLER_LUCK` adds +4 Epic, +2 Legendary and -6 Common (min 10) when outside the top half.
- **Underdog catch-up:** Players below the match median (or tied at the bottom below the leader) receive **4 choices** instead of 3, +1 extra reroll and underdog rarity weights.
- **Scoring & Leader Bounty:** FFA rounds award **3 / 2 / 1 / 0** placement points (`3 / 0` in `duel`), plus **+1 point** per 2 kills in a round (capped at **+2** kill points/round; disabled in `duel`). From Round 2 onward in non-Duel modes, the leader (>0 pts) carries a **Leader Bounty**: killing them awards **+1 point** and **+4 HP** (base kill heal is **+2 HP**).
- **Cover & anti-camp:** Fighters start each round with 12 wool (placed wool decays after **12 s**). Avoiding combat for **15 s** applies Glowing. Overtime clears placed blocks and shrinks the border.

## Procedural arenas and mutators

Each round generates one of five **49×49** arenas (`MAX_BUILD_Y = FLOOR + 5`) with jump pads and outer barriers:

| Arena | Layout |
| --- | --- |
| `sky_citadel` | Stone/quartz lanes, mid arches, low cover and shallow corner bounce-pits. |
| `frost_coliseum` | Ice rings, raised snow/quartz center platform and perimeter pillars. |
| `obsidian_foundry` | Blackstone/deepslate platforms over a glowing magma-glass trench with recovery pads. |
| `bamboo_gardens` | Mossy paths, bamboo cover walls, shallow ponds and corner pads. |
| `void_islands` | End-stone and purpur islands linked by narrow quartz bridges and jump pads. |

`chaos` (and finale mutator rolls) draw from seven **mutators**: `low_gravity`, `slippery_floor`, `super_jump_pads`, `overclocked_arena`, `supply_drops`, `storm_strikes` and `giant_brawl`.

## Engine balance guardrails

All combat math is bounded in `RoundsBalance`:

- **Hit & burst caps:** Combined damage multiplier clamps to **`[0.4, 2.0]`** and flat bonus to **`[-base, +6.5]`**. Per-target burst is capped at **`14.0`** damage per **`500 ms`** rolling window.
- **Sustain & HP:** Healing plus card absorption is capped at **`6.0`** per **`5,000 ms`**. Max HP clamps to **`[10.0, 34.0]`** (base `20.0`), hard-capped at **`12.0`** with Glass Cannon.
- **Stats & cooldowns:** Scale clamps to **`[0.75, 1.40]`**, speed modifier to **`[-0.25, +0.45]`**, passive DR to **`[0.0, 0.35]`**, and knockback to **`[0.25, 1.80]`**. Cooldown reduction caps at **`35%`**; protected cooldowns (`POS_SHIFT_PARRY`, `META_TIME_ANCHOR`, `PHY_QUANTUM_SWAP`) ignore CDR and cooldown-reduction procs.
- **Immunities & caps:** Control immunity lasts **`4 s`**, darkness immunity **`6 s`**, shield stamina is **`12.0`** (`4 s` shatter), Mace smash bonus caps at **`+6.0`** (`>= 1.5` block fall), and Meteor Slam deals **`3.0–6.0`** (`>= 3.5` block fall).

## Card pool (96 cards)

| Family | Count | Focus |
| --- | ---: | --- |
| `WEAPON` | 18 | Melee blades, bows/crossbows/harpoon, grapple/blink/gravity/lightning gadgets and `W_AEGIS_SHIELD`. |
| `AIRBORNE` | 12 | Multi-jumps, air damage, dive/meteor slams, recoil flight, hang time and `AIR_FLOOR_IS_LAVA`. |
| `ELEMENTAL` | 12 | Fire, frost, lightning and poison applications plus cross-element reaction triggers. |
| `POSITION` | 14 | Stances, `POS_SHIFT_PARRY`, elevation/range scaling, stealth/decoys and near-miss splash. |
| `BLOOD` | 12 | Low-HP bursts, lifesteal, shield/thorns, `BLD_LAST_BREATH` cheat-death and `BLD_GLASS_CANNON`. |
| `PHYSICS` | 12 | Size/knockback modifiers, `PHY_WALL_SLAM`, ricochet/multishot, mine wool and `PHY_QUANTUM_SWAP`. |
| `META` | 16 | Tag/cooldown engines (`META_RESONANCE`, `META_ECHO`, `META_OVERCLOCK`), anti-snowball counters, mirrors and `META_TIME_ANCHOR`. |

## Configuration, commands and checks

Timing settings live in `games/rounds.yml` (defaults and valid ranges):

| Key | Default | Range |
| --- | ---: | --- |
| `roundSeconds` | `45` | `25–180` |
| `overtimeStartSeconds` | `25` | `10–120` |
| `starterDraftSeconds` | `22` | `10–60` |
| `betweenDraftSeconds` | `32` | `12–60` |
| `countdownSeconds` | `3` | `1–10` |
| `intermissionSeconds` | `4` | `2–15` |

Player and admin commands use `/rounds start|test|stop|config|points|cards|build`. Run the pure JVM suite with:

```sh
sh ./gradlew checkRounds
```
