package me.petr1furious.potatominigames.games.rounds;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;

import org.bukkit.Material;

/** Playable modes for the ROUNDS roguelite PvP minigame. */
enum RoundsMode {
    GROUP("group", Material.AMETHYST_CLUSTER, 2, 16, 3, 1, 3, 3, false, false),
    ENDURANCE("endurance", Material.NETHER_STAR, 2, 16, 5, 1, 2, 2, false, false),
    DUEL("duel", Material.IRON_SWORD, 2, 2, 3, 1, 3, 3, true, false),
    CHAOS("chaos", Material.DRAGON_BREATH, 2, 16, 5, 1, 2, 3, false, true);

    final String id;
    final Material icon;
    final int minPlayers;
    final int maxPlayers;
    final int totalRounds;
    final int starterWeaponPicks;
    final int starterPerkPicks;
    final int betweenRoundPicks;
    final boolean duel;
    final boolean chaos;

    RoundsMode(
            String id,
            Material icon,
            int minPlayers,
            int maxPlayers,
            int totalRounds,
            int starterWeaponPicks,
            int starterPerkPicks,
            int betweenRoundPicks,
            boolean duel,
            boolean chaos) {
        this.id = id;
        this.icon = icon;
        this.minPlayers = minPlayers;
        this.maxPlayers = maxPlayers;
        this.totalRounds = totalRounds;
        this.starterWeaponPicks = starterWeaponPicks;
        this.starterPerkPicks = starterPerkPicks;
        this.betweenRoundPicks = betweenRoundPicks;
        this.duel = duel;
        this.chaos = chaos;
    }

    int starterTotalPicks() {
        return starterWeaponPicks + starterPerkPicks;
    }

    Component title() {
        return I18n.tr("rounds.mode." + id + ".title");
    }

    Component description() {
        return I18n.tr("rounds.mode." + id + ".description");
    }

    static RoundsMode byId(String id) {
        if (id != null) {
            for (RoundsMode mode : values()) {
                if (mode.id.equals(id)) return mode;
            }
        }
        return GROUP;
    }
}
