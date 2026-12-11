package me.petr1furious.potatominigames.games.rounds;

import me.petr1furious.potatominigames.core.config.*;

/** Persistent configuration properties for the ROUNDS minigame. */
final class RoundsConfig {
    final PropertyBag bag = new PropertyBag("rounds");
    final Property<Integer> roundSeconds =
            bag.define("roundSeconds", PropertyCodec.INT, 45).validate(n -> n >= 25 && n <= 180);
    final Property<Integer> overtimeStartSeconds =
            bag.define("overtimeStartSeconds", PropertyCodec.INT, 25)
                    .validate(n -> n >= 10 && n <= 120);
    final Property<Integer> starterDraftSeconds =
            bag.define("starterDraftSeconds", PropertyCodec.INT, 22)
                    .validate(n -> n >= 10 && n <= 60);
    final Property<Integer> betweenDraftSeconds =
            bag.define("betweenDraftSeconds", PropertyCodec.INT, 32)
                    .validate(n -> n >= 12 && n <= 60);
    final Property<Integer> countdownSeconds =
            bag.define("countdownSeconds", PropertyCodec.INT, 3).validate(n -> n >= 1 && n <= 10);
    final Property<Integer> intermissionSeconds =
            bag.define("intermissionSeconds", PropertyCodec.INT, 4)
                    .validate(n -> n >= 2 && n <= 15);

    RoundsConfig(ConfigRegistry registry) {
        registry.register(bag, "games/rounds.yml", "");
    }
}
