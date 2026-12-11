package me.petr1furious.potatominigames.games.rounds;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/** Rarity tiers with base, underdog catch-up and chaos draw weights. */
enum CardRarity {
    COMMON("common", NamedTextColor.WHITE, 46, 38, 30),
    RARE("rare", NamedTextColor.AQUA, 30, 32, 30),
    EPIC("epic", NamedTextColor.LIGHT_PURPLE, 14, 17, 22),
    LEGENDARY("legendary", NamedTextColor.GOLD, 5, 7, 10),
    CURSED("cursed", NamedTextColor.RED, 5, 6, 8);

    final String id;
    final NamedTextColor color;
    final int baseWeight;
    final int underdogWeight;
    final int chaosWeight;

    CardRarity(
            String id, NamedTextColor color, int baseWeight, int underdogWeight, int chaosWeight) {
        this.id = id;
        this.color = color;
        this.baseWeight = baseWeight;
        this.underdogWeight = underdogWeight;
        this.chaosWeight = chaosWeight;
    }

    int weight(boolean underdog, boolean chaos, boolean luckBonus) {
        int w = chaos ? chaosWeight : (underdog ? underdogWeight : baseWeight);
        if (luckBonus) {
            if (this == EPIC) w += 4;
            else if (this == LEGENDARY) w += 2;
            else if (this == COMMON) w = Math.max(10, w - 6);
        }
        return w;
    }

    Component label() {
        return I18n.tr("rounds.rarity." + id).color(color);
    }
}
