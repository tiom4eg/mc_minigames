package me.petr1furious.potatominigames.games.rounds;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;

import java.util.Locale;
import java.util.Random;

/** Round-level arena mutators active in Chaos mode and optional finale rounds. */
enum RoundsMutator {
    LOW_GRAVITY,
    SLIPPERY_FLOOR,
    SUPER_JUMP_PADS,
    OVERCLOCKED_ARENA,
    SUPPLY_DROPS,
    STORM_STRIKES,
    GIANT_BRAWL;

    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    Component title() {
        return I18n.tr("rounds.mutator." + id() + ".name");
    }

    Component description() {
        return I18n.tr("rounds.mutator." + id() + ".desc");
    }

    static RoundsMutator pick(Random random) {
        RoundsMutator[] all = values();
        return all[random.nextInt(all.length)];
    }
}
