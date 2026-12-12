package me.petr1furious.potatominigames.games.pubg;

import me.petr1furious.potatominigames.core.config.ConfigRegistry;
import me.petr1furious.potatominigames.core.config.Property;
import me.petr1furious.potatominigames.core.config.PropertyBag;
import me.petr1furious.potatominigames.core.config.PropertyCodec;

final class PubgConfig {
    private final PropertyBag bag = new PropertyBag("pubg");
    final Property<Integer> dropSeconds =
            bag.define("dropSeconds", PropertyCodec.INT, 15).validate(n -> n >= 5 && n <= 60);
    final Property<Integer> lootSeconds =
            bag.define("lootSeconds", PropertyCodec.INT, 45).validate(n -> n >= 10 && n <= 180);
    final Property<Integer> shrinkSeconds =
            bag.define("shrinkSeconds", PropertyCodec.INT, 150).validate(n -> n >= 30 && n <= 900);

    final Property<Integer> compactDropSeconds =
            bag.define("compactDropSeconds", PropertyCodec.INT, 10)
                    .validate(n -> n >= 5 && n <= 60);
    final Property<Integer> compactLootSeconds =
            bag.define("compactLootSeconds", PropertyCodec.INT, 25)
                    .validate(n -> n >= 10 && n <= 180);
    final Property<Integer> compactShrinkSeconds =
            bag.define("compactShrinkSeconds", PropertyCodec.INT, 75)
                    .validate(n -> n >= 30 && n <= 900);

    PubgConfig(ConfigRegistry registry) {
        registry.register(bag, "games/pubg.yml", "");
    }
}
