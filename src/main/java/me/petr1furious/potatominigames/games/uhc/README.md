# Ultra Hardcore

Join **Ultra Hardcore** from the lobby compass, or use `/play uhc solo` or `/play uhc teams`. Both modes share one running UHC match. In Teams, pick any of the 16 wool colours or leave your choice on **Auto**. Explicit picks stay put. Auto assignments minimize the difference between the largest and smallest nonempty team, with at least two teams; ties prefer more teams. If everyone explicitly picks the same colour, change a pick before starting.

## Match settings

The first person in the queue is the host. Open **Match settings** (the book in the queue menu) before the countdown finishes. Other players can read the settings. Applying an edit resets the countdown and early-start votes, not the chosen colours. Settings apply to the current lobby only. An empty lobby goes back to defaults.

| Setting | Default | Allowed |
| --- | --- | --- |
| Preparation | 12 min | 0–90 min |
| Time limit | 45 min | 5–120 min; at least 2 min of PvP |
| Starting width | 1000 blocks | 256–3000 blocks |
| CutClean / Timber | Both off | Independent switches |
| Finale | Shrink to 1 block | One-block finish or arena deathmatch |

## Match

- A fresh survival overworld is used for each match. The roster is locked on start. One life, normal drops, no natural healing, and no PvP during preparation; environmental damage still applies. Teammates cannot damage one another. The Nether, End, trading and enchanted golden apples are disabled.
- All leaf types have an extra 2% chance to drop an apple when broken normally or when they decay. Normal drops still apply. Shears and Silk Touch harvest the leaves themselves without the bonus roll.
- Golden apples give the vanilla potion effects and heal from their saturation if the hunger bar is full. Other foods do not restore health through saturation. An enemy kill drops the victim's player head. Put it in the centre of a crafting table and surround it with eight gold ingots to make one Golden Head. It gives the same absorption and saturation healing but 10 seconds of Regeneration II instead of 5. Only heads dropped in UHC count, and only active fighters can use this recipe.
- CutClean cooks matching ore and meat drops without rerolling them. With Timber, use an axe on the base of a rooted tree to fell its trunk; leaves decay normally.
- After preparation, the border shrinks at a constant rate and its centre drifts in four straight legs. Each successive square is inside the last; the shrinking zone never exposes previously closed ground. For the one-block finale it reaches 1×1 before the time limit. Arena mode instead moves survivors to a symmetric amphitheatre for the last part of the match, preserving health and equipment. The arena is generated in a separate disposable world and requires no assets. Its layout is inspired by [Nonatal's Amphitheatre PvP Arena](https://www.planetminecraft.com/project/amphitheatre-pvp-arena/); it does not import that build.
- The last surviving player or team wins. If opponents remain at the limit, the match is a draw. If you disconnect during play, your body stays in the match and can take damage. You can rejoin at any time while the match is running and your body is alive. If it dies, you return as a spectator. Eliminated players and late spectators watch through surviving players' eyes. Sneak (Shift by default) to switch targets. Spectators use the same chat as players but cannot interact with the match; `/play leave` returns them to the lobby.

Classic rules and inspiration: [UHC World](https://docs.uhcworld.fr/uhc/), [Hypixel UHC Champions](https://hypixel.minecraft.wiki/w/UHC_Champions). The default install includes no map download or global gameplay changes.
