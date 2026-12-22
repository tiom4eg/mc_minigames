package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;
import static me.petr1furious.potatominigames.games.party.DubkiTraffic.*;

import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.plugin.Plugin;

import java.util.*;
import java.util.function.BiConsumer;

/** All event visuals are advanced by the round clock. No detached entity tasks. */
final class DubkiShow {
    private static final List<Color> LINKS =
            List.of(
                    Color.AQUA,
                    Color.LIME,
                    Color.ORANGE,
                    Color.FUCHSIA,
                    Color.WHITE,
                    Color.YELLOW,
                    Color.PURPLE,
                    Color.TEAL);
    private final DubkiEffects effects;
    private final DubkiActor actor;
    private final DubkiDamage damage;
    private final DubkiCampusShow campus;
    private final Map<Point, List<Display>> clouds = new HashMap<>();
    private final Map<UUID, BlockDisplay> crowns = new HashMap<>();
    private Location last;
    private UUID holder;
    private Event previous;

    DubkiShow(Plugin plugin, DubkiEffects effects, BiConsumer<Player, Location> relocate) {
        this.effects = effects;
        actor = new DubkiActor(plugin);
        campus = new DubkiCampusShow(plugin, effects);
        damage = new DubkiDamage(effects, relocate);
    }

    void update(
            DubkiNetwork net,
            List<Player> players,
            Collection<Player> audience,
            Map<UUID, Point> positions,
            Map<UUID, Double> heights) {
        var stunts = net.stunts;
        var event = net.preview() == Event.RKN ? Event.RKN : net.event();
        var age = net.eventAge();
        damage.update(net, players);
        campus.update(net, players, audience, positions, heights);
        if (event == Event.CLOUD || !clouds.isEmpty()) clouds(net);
        if (event == Event.CAPTCHA || !crowns.isEmpty()) grow(net, players, positions);
        if (event == Event.CABLE) ties(net, positions, heights);
        if (event != previous) {
            last = null;
            holder = null;
        }
        previous = event;
        if (event == Event.RKN || event == Event.DEAN) road(net, audience);
        if (stunts.actor() == null) {
            if (last != null && event == Event.AD) {
                var world = last.getWorld();
                world.spawnParticle(
                        Particle.BLOCK,
                        last.clone().add(0, 1.6, 0),
                        55,
                        .63,
                        .6,
                        .18,
                        .25,
                        Material.RED_CONCRETE.createBlockData());
                PartySounds.play(audience, Sound.BLOCK_NOTE_BLOCK_PLING, .75f, 1.55f);
            }
            last = null;
            actor.clear();
            return;
        }

        var pos = effects.at(stunts.actor(), 0);
        var world = pos.getWorld();
        if (event == Event.GOOSE) {
            if (stunts.carrier() != null)
                pos.add(0, heights.getOrDefault(stunts.carrier(), 0.) + 1.94, 0);
            if (!Objects.equals(holder, stunts.carrier())) {
                holder = stunts.carrier();
                world.spawnParticle(Particle.WHITE_SMOKE, pos, 10, .4, .3, .4, .045);
                DubkiEffects.ring(pos, .9, 10, Color.ORANGE);
                honk(pos);
            }
            if (age % 10 == 0) honk(pos);
            pos.add(0, .16 * Math.abs(Math.sin(age * 1.32)), 0);
            pos.setPitch((float) (Math.sin(age * 1.32) * 6));
        } else if (event == Event.AD && stunts.dodge() >= 0) {
            if (age == stunts.dodge() && last != null) {
                world.spawnParticle(Particle.CLOUD, last, 17, .3, .22, .3, .09);
                DubkiEffects.cable(
                        last.clone().add(0, 1, 0), pos.clone().add(0, 1, 0), Color.YELLOW);
                PartySounds.play(audience, Sound.ENTITY_SLIME_JUMP, .9f, 1.55f);
            }
            pos.add(0, .43 * Math.abs(Math.sin((age - stunts.dodge()) * .76)), 0);
        } else if (event == Event.RKN) {
            beacon(net, pos);
        } else if (event == Event.DEAN) {
            if (age % PERIOD >= WINDUP) {
                pos.setPitch(6);
                world.spawnParticle(Particle.CLOUD, pos, 4, .19, .15, .19, .06);
            }
        } else if (event == Event.BIN) {
            vacuum(pos, age);
            pos.setPitch((float) (Math.sin(age) * 4));
        }
        actor.show(event, pos, stunts.facing(), stunts.dodge() >= 0 ? 1 : 0, audience);
        last = pos;
    }

    private static void honk(Location pos) {
        pos.getWorld().playSound(pos, Sound.ENTITY_CHICKEN_AMBIENT, 1.3f, .71f);
        pos.getWorld().playSound(pos, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, .8f, 1.92f);
    }

    private void road(DubkiNetwork net, Collection<Player> audience) {
        boolean van = net.event() == Event.RKN || net.preview() == Event.RKN;
        int t = net.eventAge();
        var lane = net.stunts.lane();
        if (van && t == CRASH && last != null) {
            var world = last.getWorld();
            var hit = last.clone().add(0, 1, 0);
            world.spawnParticle(Particle.EXPLOSION_EMITTER, hit, 1);
            world.spawnParticle(Particle.LARGE_SMOKE, hit, 30, .75, .35, .75, .13);
            PartySounds.play(audience, Sound.ENTITY_GENERIC_EXPLODE, .92f, .81f);
            return;
        }
        if (lane == null) return;
        if (van) {
            if (net.time() % 2 == 0)
                PartySounds.play(
                        audience,
                        Sound.BLOCK_NOTE_BLOCK_BIT,
                        .53f,
                        net.time() % 4 == 0 ? .89f : 1.34f);
            if (t == TURN) PartySounds.play(audience, Sound.ENTITY_RAVAGER_STUNNED, .46f, 1.65f);
            if (t == 1) debris(net.stunts.actor());
        } else {
            if (t % PERIOD == 0) {
                PartySounds.play(audience, Sound.BLOCK_NOTE_BLOCK_COW_BELL, .72f, 1.62f);
                DubkiEffects.ring(effects.at(lane.to(), .16), 1.3, 14, Color.ORANGE);
            }
            if (t % PERIOD == WINDUP)
                PartySounds.play(audience, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, .44f, 1.88f);
        }

        var margin = lane.to().minus(lane.from()).unit().left().times(van ? 1.95 : 1.25);
        var color = van ? Color.RED : Color.ORANGE;
        // Alternating stripes make a continuous track without drawing every point every frame.
        var offset = net.time() % 2 == 0 ? margin : margin.times(-1);
        DubkiEffects.cable(
                effects.at(lane.from().plus(offset), .14),
                effects.at(lane.to().plus(offset), .14),
                color);
        var marker = lane.from().mix(lane.to(), (net.time() % 6) / 6.);
        DubkiEffects.ring(effects.at(marker, .17), .35, 5, Color.YELLOW);
    }

    private void debris(Point p) {
        var at = effects.at(p, 1.65);
        at.getWorld()
                .spawnParticle(
                        Particle.BLOCK, at, 65, 1.28, 1, 1, .4, Material.BRICKS.createBlockData());
    }

    private static void beacon(DubkiNetwork net, Location pos) {
        var facing = net.stunts.facing();
        var world = pos.getWorld();
        int sign = net.time() % 2 == 0 ? 1 : -1;
        var lamp = facing.left().times(.54 * sign);
        var at = pos.clone().add(lamp.x() + .63 * facing.x(), 3.29, lamp.z() + .63 * facing.z());
        world.spawnParticle(
                Particle.DUST,
                at,
                7,
                .22,
                .08,
                .22,
                0,
                new Particle.DustOptions(sign < 0 ? Color.RED : Color.BLUE, 1.8f));
        var exhaust = pos.clone().add(-2.1 * facing.x(), .3, -2.1 * facing.z());
        world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, exhaust, 2, .32, .04, .32, .012);
    }

    private static void vacuum(Location pos, int t) {
        var world = pos.getWorld();
        if (t % 8 == 0) world.playSound(pos, Sound.ENTITY_BREEZE_INHALE, .85f, .68f);
        for (int i = 0; i < 10; i++) {
            double f = ((t + i * 3) % 10) / 10.;
            double radius = 1 + f * 6;
            double a = i * 2.4 + t * .56;
            var point = pos.clone().add(radius * Math.cos(a), 1.95 - f * 1.5, radius * Math.sin(a));
            world.spawnParticle(Particle.CLOUD, point, 2, .03, .09, .03, .012);
        }
        world.spawnParticle(
                Particle.ITEM,
                pos.clone().add(0, 2.16, 0),
                4,
                .45,
                .2,
                .45,
                .045,
                new org.bukkit.inventory.ItemStack(Material.PAPER));
    }

    private void ties(DubkiNetwork net, Map<UUID, Point> positions, Map<UUID, Double> heights) {
        int index = 0;
        for (var link : net.stunts.cables()) {
            var a = positions.get(link.a());
            var b = positions.get(link.b());
            var start = effects.at(a, .84 + heights.getOrDefault(link.a(), 0.));
            var end = effects.at(b, .84 + heights.getOrDefault(link.b(), 0.));
            var color = LINKS.get(index++ % LINKS.size());
            if (a.distance2(b) > DubkiStunts.LENGTH * DubkiStunts.LENGTH) color = Color.RED;
            DubkiEffects.cable(start, end, color);
        }
    }

    private void clouds(DubkiNetwork net) {
        clouds.entrySet()
                .removeIf(
                        e -> {
                            if (net.stunts.clouds().contains(e.getKey())) return false;
                            e.getValue().forEach(Entity::remove);
                            return true;
                        });
        for (var pad : net.stunts.clouds()) {
            var spot = effects.at(pad, 3.96);
            var gem = spot.clone().add(0, .83 + .15 * Math.sin(net.time() * .61), 0);
            gem.setYaw(net.time() * 24f);
            var displays = clouds.get(pad);
            if (displays == null) {
                var parts = new ArrayList<Display>();
                clouds.put(pad, parts);
                parts.add(effects.display(gem, Material.EMERALD, Color.LIME));
                for (int i = -1; i <= 1; i++) {
                    var puff =
                            new DubkiModel.Part(
                                    Material.WHITE_WOOL,
                                    i * .82,
                                    i == 0 ? 0 : -.12,
                                    0,
                                    1.14,
                                    i == 0 ? .64 : .4,
                                    1.3,
                                    0);
                    parts.add(DubkiActor.block(spot, puff, true));
                }
            } else displays.getFirst().teleport(gem);
            spot.getWorld().spawnParticle(Particle.CLOUD, spot, 5, .7, .12, .4, .014);
            var beam = effects.at(pad, .15);
            beam.getWorld().spawnParticle(Particle.END_ROD, beam, 4, .4, .04, .4, .065);
            if (net.time() % 3 == 0) DubkiEffects.ring(beam, 1.54, 10, Color.YELLOW);
        }
    }

    private void grow(DubkiNetwork net, List<Player> players, Map<UUID, Point> positions) {
        crowns.entrySet()
                .removeIf(
                        e -> {
                            if (positions.containsKey(e.getKey()) && net.stunts.rooted(e.getKey()))
                                return false;
                            if (net.stunts.award(e.getKey()) > 0) {
                                var pos = e.getValue().getLocation();
                                pos.getWorld()
                                        .spawnParticle(
                                                Particle.BLOCK,
                                                pos,
                                                25,
                                                .46,
                                                .28,
                                                .46,
                                                .2,
                                                Material.FLOWERING_AZALEA_LEAVES.createBlockData());
                                pos.getWorld()
                                        .playSound(pos, Sound.BLOCK_NOTE_BLOCK_BASS, .78f, .55f);
                            }
                            e.getValue().remove();
                            return true;
                        });
        for (var player : players) {
            var id = player.getUniqueId();
            int growth = net.stunts.growth(id);
            if (growth <= 0 && !net.stunts.rooted(id)) continue;
            var at = player.getLocation();
            at.getWorld()
                    .spawnParticle(
                            Particle.HAPPY_VILLAGER,
                            at.clone().add(0, 1, 0),
                            3,
                            .32,
                            .67,
                            .32,
                            .05);
            if (!net.stunts.rooted(id)) continue;
            var top = at.clone().add(0, 2.35, 0);
            top.setPitch(0);
            top.setYaw(0);
            if (crowns.containsKey(id)) crowns.get(id).teleport(top);
            else {
                var shape =
                        new DubkiModel.Part(
                                Material.FLOWERING_AZALEA_LEAVES, 0, 0, 0, 1.63, .8, 1.63, 0);
                crowns.put(id, DubkiActor.block(top, shape, false));
                at.getWorld().playSound(at, Sound.ITEM_BONE_MEAL_USE, .85f, 1.06f);
                DubkiEffects.ring(at, .84, 12, Color.LIME);
            }
        }
    }

    boolean isButton(Entity entity) {
        return actor.isButton(entity) || campus.isButton(entity);
    }

    void release(Player player) {
        campus.release(player);
    }

    void close(DubkiLayout layout, Collection<Player> players) {
        campus.close();
        actor.clear();
        clouds.values().forEach(parts -> parts.forEach(Entity::remove));
        clouds.clear();
        crowns.values().forEach(Entity::remove);
        crowns.clear();
        damage.restore(layout, players);
    }
}
