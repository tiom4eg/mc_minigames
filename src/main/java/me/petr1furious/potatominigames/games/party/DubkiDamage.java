package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

import java.util.*;
import java.util.function.BiConsumer;

/** Only a generated oak can be broken. The gate, floor and signal meter stay intact. */
final class DubkiDamage {
    private final DubkiEffects effects;
    private final BiConsumer<Player, Location> relocate;
    private final Map<Block, BlockData> missing = new HashMap<>();
    private Site down;

    DubkiDamage(DubkiEffects effects, BiConsumer<Player, Location> relocate) {
        this.effects = effects;
        this.relocate = relocate;
    }

    void update(DubkiNetwork net, Collection<Player> players) {
        var hit = net.stunts.closed();
        if (hit == down) return;
        if (down != null) {
            var pos = effects.at(net.layout.trunk(down), 2);
            restore(net.layout, players);
            pos.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, pos, 35, 1.5, 1.5, 1.5, 0);
            pos.getWorld().playSound(pos, Sound.BLOCK_BAMBOO_SAPLING_PLACE, .86f, 1.36f);
        }
        if (hit == null) return;
        down = hit;
        var pos = effects.at(net.layout.trunk(hit), 2);
        var world = pos.getWorld();
        DubkiArena.tree(
                (x, y, z, type) -> {
                    if (y <= 0 || Math.abs(x) > 18 || Math.abs(z) > 18) return;
                    var block =
                            world.getBlockAt(
                                    (int) DubkiArena.CENTER + x,
                                    DubkiArena.FLOOR + y,
                                    (int) DubkiArena.CENTER + z);
                    if (block.getType() != type) return;
                    missing.put(block, block.getBlockData());
                    block.setType(Material.AIR, false);
                },
                net.layout,
                hit);
        world.spawnParticle(
                Particle.BLOCK, pos, 75, 1, 1.4, 1, .53, Material.OAK_LOG.createBlockData());
        world.spawnParticle(
                Particle.BLOCK,
                pos.clone().add(0, 4, 0),
                90,
                2,
                2,
                2,
                .43,
                Material.OAK_LEAVES.createBlockData());
        world.playSound(pos, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, .95f, .85f);
    }

    void restore(DubkiLayout layout, Collection<Player> players) {
        if (down == null) return;
        for (var player : players) {
            var body = player.getBoundingBox();
            if (missing.keySet().stream().anyMatch(b -> body.overlaps(BoundingBox.of(b)))) {
                var safe =
                        effects.at(layout.center(down), .03)
                                .setDirection(player.getLocation().getDirection());
                relocate.accept(player, safe);
            }
        }
        missing.forEach((b, data) -> b.setBlockData(data, false));
        missing.clear();
        down = null;
    }
}
