package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiCampus.*;
import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.*;
import org.bukkit.plugin.Plugin;

import java.util.*;

/** Props last at most one event. Only the second racer needs a second moving model. */
final class DubkiCampusShow {
    private static final Point SOUTH = new Point(0, 1);
    private final DubkiEffects fx;
    private final DubkiActor main, blue;
    private final Map<UUID, Display> markers = new HashMap<>();
    private final Map<UUID, Player> shrunk = new HashMap<>();
    private final NamespacedKey scale;
    private DubkiCampus current;
    private Point last;
    private UUID recipient;
    private int signal = -1;
    private int age;

    DubkiCampusShow(Plugin plugin, DubkiEffects fx) {
        this.fx = fx;
        main = new DubkiActor(plugin);
        blue = new DubkiActor(plugin);
        scale = new NamespacedKey(plugin, "dubki_archive");
    }

    void update(
            DubkiNetwork net,
            List<Player> players,
            Collection<Player> audience,
            Map<UUID, Point> positions,
            Map<UUID, Double> heights) {
        if (current != net.stunts.campus()) {
            close();
            current = net.stunts.campus();
        }
        if (current == null) return;
        age = net.eventAge();
        switch (net.event()) {
            case COOKIE -> cookie(net.layout, audience);
            case PARCEL -> parcel(net, players, audience);
            case DERBY -> derby(audience);
            case CAMERA -> camera(audience);
            case LETTER -> letter(audience, positions, heights);
            case REWIND -> rewind(players, audience);
            case SUPPORT -> support(net.layout);
            case PRESS -> press(players, audience);
            case NOODLES -> noodles(net.layout, audience);
            case BUTTON -> button(audience);
            default -> throw new IllegalStateException();
        }
        markers.entrySet()
                .removeIf(
                        entry -> {
                            if (positions.containsKey(entry.getKey())) return false;
                            entry.getValue().remove();
                            return true;
                        });
    }

    boolean isButton(Entity entity) {
        return main.isButton(entity);
    }

    void release(Player player) {
        UUID id = player.getUniqueId();
        Display d = markers.remove(id);
        if (d != null) d.remove();
        if (shrunk.remove(id) != null) {
            var attribute = player.getAttribute(Attribute.SCALE);
            if (attribute != null) attribute.removeModifier(scale);
        }
    }

    void close() {
        for (var player : List.copyOf(shrunk.values())) release(player);
        markers.values().forEach(Entity::remove);
        markers.clear();
        main.clear();
        blue.clear();
        signal = -1;
        recipient = null;
        last = null;
        current = null;
    }

    private Location centre(double y) {
        return fx.at(Point.ORIGIN, y);
    }

    private void cookie(DubkiLayout layout, Collection<Player> audience) {
        if (current.goal() != null) {
            var pos = fx.at(current.goal(), 1);
            pos.getWorld()
                    .spawnParticle(
                            Particle.BLOCK,
                            pos,
                            67,
                            .66,
                            .59,
                            .59,
                            .26,
                            Material.BROWN_TERRACOTTA.createBlockData());
            DubkiEffects.ring(pos, 1.58, 22, Color.YELLOW);
            PartySounds.play(audience, Sound.ENTITY_PLAYER_BURP, .87f, 1.38f);
            PartySounds.play(audience, Sound.BLOCK_NOTE_BLOCK_PLING, .72f, 1.55f);
            main.clear();
            last = null;
        }
        if (!current.kicking()) {
            DubkiEffects.ring(fx.at(current.ball(), .21), 1, 12, Color.YELLOW);
            return;
        }
        var ball = current.ball();
        var pos = fx.at(ball, .08 + .19 * Math.abs(Math.sin(age * .91)));
        if (last != null && last.distance2(ball) > .02) {
            var trail = fx.at(last, .82);
            trail.getWorld().spawnParticle(Particle.CRIT, trail, 4, .17, .13, .17, .018);
        }
        main.show(Event.COOKIE, pos, SOUTH, 0, audience);
        last = ball;
        if (age % 4 == 0)
            for (var oak : layout.oaks)
                DubkiEffects.ring(fx.at(layout.center(oak), .18), GOAL, 16, Color.ORANGE);
    }

    private void parcel(DubkiNetwork net, List<Player> players, Collection<Player> audience) {
        main.show(Event.PARCEL, centre(.24 + .15 * Math.sin(age * .69)), SOUTH, 0, audience);
        for (var player : players) {
            var id = player.getUniqueId();
            if (current.carrying(id)) {
                var top = player.getLocation().add(0, 2.15, 0);
                top.setPitch(0);
                if (!markers.containsKey(id)) {
                    markers.put(
                            id,
                            DubkiActor.block(
                                    top,
                                    new DubkiModel.Part(
                                            Material.BARREL, 0, .31, 0, .62, .62, .62, 0),
                                    false));
                    player.playSound(player, Sound.BLOCK_BARREL_CLOSE, .72f, 1.34f);
                } else markers.get(id).teleport(top);
                if (age % 2 == 0) fx.path(player, current.address(id));
            } else if (markers.containsKey(id)) {
                release(player);
                player.playSound(player, Sound.BLOCK_NOTE_BLOCK_BELL, .9f, 1.22f);
                var pos = fx.at(net.layout.center(current.address(id)), .9);
                pos.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, pos, 22, .66, .55, .66, .05);
            }
        }
    }

    private void derby(Collection<Player> audience) {
        for (int i = 0; i < 2; i++) {
            var pos =
                    fx.at(
                            current.racer(i),
                            current.cheering(i) ? .39 : .07 + .055 * Math.sin(age * 2.7 + i));
            var color = i == 0 ? Color.RED : Color.AQUA;
            var world = pos.getWorld();
            if (age % 4 == 0) {
                double x = current.racer(i).x();
                DubkiEffects.cable(
                        fx.at(new Point(x, -6), .11), fx.at(new Point(x, 6), .11), color);
            }
            (i == 0 ? main : blue).show(Event.DERBY, pos, SOUTH, i, audience);
            if (current.cheering(i)) {
                var jet = pos.clone().add(0, .74, -1.63);
                world.spawnParticle(Particle.FLAME, jet, 11, .33, .09, .22, .048);
                world.spawnParticle(Particle.CLOUD, jet, 8, .36, .17, .16, .038);
                world.playSound(
                        pos, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, .39f, i == 0 ? 1.3f : 1.81f);
            }
            if (age == Event.DERBY.duration - 1 && current.racer(i).z() >= 5.99) {
                DubkiEffects.ring(pos.add(0, .65, 0), 1.53, 26, color);
                world.spawnParticle(Particle.FIREWORK, pos, 33, .61, .42, .61, .16);
            }
        }
        if (age % 3 == 0)
            DubkiEffects.cable(
                    fx.at(new Point(-3.8, 6), .19), fx.at(new Point(3.8, 6), .19), Color.WHITE);
        if (age == FINISH)
            PartySounds.play(audience, Sound.ENTITY_GOAT_SCREAMING_AMBIENT, .53f, 1.78f);
    }

    private void camera(Collection<Player> audience) {
        main.show(Event.CAMERA, centre(0), SOUTH, 0, audience);
        var lens = centre(2.53);
        if (current.flash()) {
            lens.getWorld().spawnParticle(Particle.END_ROD, lens, 42, .48, .25, .48, .21);
            PartySounds.play(audience, Sound.BLOCK_DISPENSER_DISPENSE, .92f, 1.49f);
        } else if (age % HALF < FLASH && age % SECOND == 0) {
            DubkiEffects.ring(lens, 1.8, 18, current.photo() ? Color.AQUA : Color.RED);
            PartySounds.play(audience, Sound.BLOCK_NOTE_BLOCK_HAT, .64f, 1 + age % HALF * .063f);
        }
        if (age == HALF) PartySounds.play(audience, Sound.ITEM_BOOK_PAGE_TURN, .88f, 1.54f);
    }

    private void letter(
            Collection<Player> audience, Map<UUID, Point> positions, Map<UUID, Double> heights) {
        var id = current.target();
        if (id == null) {
            main.clear();
            return;
        }
        var pos = fx.at(current.mail(), .19 + .19 * Math.sin(age * 1.32));
        main.show(Event.LETTER, pos, SOUTH, 0, audience);
        var at = fx.at(positions.get(id), heights.get(id) + 1.16);
        var seal = pos.add(0, 1.16, 0);
        if (!id.equals(recipient)) {
            seal.getWorld().spawnParticle(Particle.CLOUD, seal, 14, .32, .21, .23, .1);
            PartySounds.play(audience, Sound.ITEM_BOOK_PAGE_TURN, .8f, 1.44f);
            recipient = id;
        }
        if (age % 2 == 0) DubkiEffects.cable(seal, at, Color.RED);
        seal.getWorld().spawnParticle(Particle.END_ROD, seal, 3, .14, .14, .14, .02);
    }

    private void rewind(List<Player> players, Collection<Player> audience) {
        if (age > UNDO) return;
        for (var p : players) {
            var id = p.getUniqueId();
            var save = current.save(id);
            if (save == null) continue;
            if (age == UNDO) release(p);
            else {
                markers.computeIfAbsent(
                        id, ignored -> fx.display(fx.at(save, 1.24), Material.CLOCK, Color.AQUA));
                if (age % 4 == 0) DubkiEffects.ring(fx.at(save, .16), .82, 8, Color.AQUA);
            }
        }
        if (age % SECOND == 0 || age >= UNDO - SECOND && age % 2 == 0)
            PartySounds.play(audience, Sound.BLOCK_NOTE_BLOCK_HAT, .55f, .69f + age * .037f);
    }

    private void support(DubkiLayout layout) {
        for (var oak : layout.oaks) {
            var pos = fx.at(layout.center(oak), .16);
            if (age % 2 == 0) DubkiEffects.ring(pos, PORTAL, 15, Color.FUCHSIA);
            pos.getWorld()
                    .spawnParticle(
                            Particle.PORTAL, pos.clone().add(0, .51, 0), 12, .54, .44, .54, .57);
            for (int sign : List.of(-1, 1)) {
                var spark =
                        pos.clone()
                                .add(
                                        Math.cos(age * .78) * sign,
                                        .55 + .38 * Math.cos(age * .4),
                                        Math.sin(age * .78) * sign);
                pos.getWorld().spawnParticle(Particle.END_ROD, spark, 1, 0, 0, 0, 0);
            }
        }
    }

    private void press(List<Player> players, Collection<Player> audience) {
        if (age == HALF) {
            main.clear();
            PartySounds.play(audience, Sound.BLOCK_PISTON_EXTEND, .95f, .69f);
        }
        boolean side = current.across();
        double d = current.roller();
        var pos = fx.at(side ? new Point(d, 0) : new Point(0, d), 0);
        main.show(Event.PRESS, pos, side ? new Point(1, 0) : SOUTH, 0, audience);
        double line = d + 2;
        DubkiEffects.cable(
                fx.at(side ? new Point(line, -17) : new Point(-17, line), .17),
                fx.at(side ? new Point(line, 17) : new Point(17, line), .17),
                Color.ORANGE);
        if (age % 4 == 0)
            pos.getWorld().playSound(pos, Sound.BLOCK_WOODEN_PRESSURE_PLATE_CLICK_ON, .77f, .63f);
        for (var player : players) {
            var id = player.getUniqueId();
            if (player.isSneaking() == shrunk.containsKey(id)) continue;
            if (player.isSneaking()) {
                var attribute = player.getAttribute(Attribute.SCALE);
                if (attribute == null) continue;
                if (attribute.getModifier(scale) != null) attribute.removeModifier(scale);
                attribute.addTransientModifier(
                        new AttributeModifier(
                                scale, -.52, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
                shrunk.put(id, player);
            } else release(player);
            player.playSound(
                    player,
                    Sound.ENTITY_PUFFER_FISH_BLOW_OUT,
                    .73f,
                    player.isSneaking() ? 1.84f : .71f);
            pos.getWorld()
                    .spawnParticle(
                            Particle.CLOUD,
                            player.getLocation().add(0, .65, 0),
                            8,
                            .21,
                            .31,
                            .21,
                            .065);
        }
    }

    private void noodles(DubkiLayout layout, Collection<Player> audience) {
        var pos = centre(.05);
        var world = pos.getWorld();
        main.show(Event.NOODLES, pos, SOUTH, 0, audience);
        world.spawnParticle(Particle.WHITE_SMOKE, centre(2.22), 7, .49, .11, .49, .042);
        if (age % 2 == 0)
            for (var gold : layout.boosts) {
                var pad = fx.at(gold, .23);
                DubkiEffects.ring(pad, 1.4, 13, Color.YELLOW);
                world.spawnParticle(Particle.HAPPY_VILLAGER, pad, 4, .61, .37, .61, .03);
            }
        int t = age % HALF;
        if (t <= FLASH && t % SECOND == 0)
            PartySounds.play(audience, Sound.BLOCK_LAVA_POP, .8f, .7f + .07f * t);
        var broth = new Particle.DustOptions(Color.ORANGE, current.flash() ? 2.1f : 1.22f);
        world.spawnParticle(
                Particle.DUST,
                centre(.16),
                current.flash() ? 174 : 26,
                .62 * t,
                .03,
                .62 * t,
                0,
                broth);
        if (current.flash()) {
            world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, pos, 56, 7.6, .1, 7.6, .05);
            PartySounds.play(audience, Sound.ENTITY_PLAYER_BURP, .92f, .64f);
        }
    }

    private void button(Collection<Player> audience) {
        int phase = current.pressed() ? 3 : current.green() ? 2 : current.amber() ? 1 : 0;
        var pos = centre(0);
        main.show(Event.BUTTON, pos, SOUTH, phase, audience);
        if (phase != signal) {
            signal = phase;
            if (phase == 3) {
                pos.getWorld().spawnParticle(Particle.FIREWORK, centre(1), 64, .84, .24, .84, .25);
                PartySounds.play(audience, Sound.ENTITY_VILLAGER_YES, 1f, .81f);
            } else if (phase == 2)
                PartySounds.play(audience, Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.86f);
            else if (phase == 1)
                PartySounds.play(audience, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, .82f, .83f);
        }
        if (phase != 3 && age % 2 == 0)
            DubkiEffects.ring(
                    centre(.28),
                    2.47,
                    20,
                    phase == 2 ? Color.LIME : phase == 1 ? Color.ORANGE : Color.RED);
    }
}
