package me.petr1furious.potatominigames.games.party;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.SpectralArrow;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Session-scoped PvP+ abilities. Each player can maintain at most one cast. */
final class PvpSpecialists {
    private final PvpExpandedCombat combat;
    private final Map<UUID, Cast> active = new HashMap<>();

    private record Strike(UUID target, Material weapon, int tick) {}

    private final Map<UUID, Strike> strikes = new HashMap<>();

    PvpSpecialists(PvpExpandedCombat combat) {
        this.combat = combat;
    }

    boolean activate(
            PvpClass kit,
            Player caster,
            Plugin plugin,
            DuelArena arena,
            Predicate<Player> fighting,
            Supplier<List<Player>> opponents) {
        Cast cast = new Cast(kit, caster, plugin, arena, fighting, opponents);
        return switch (kit) {
            case ARCHITECT -> cast.wall();
            case TRAPPER, SENTRY -> cast.deploy();
            case RICOCHET -> cast.ricochet();
            case CHAKRAM -> cast.disc();
            case CORSAIR -> cast.blast();
            case FALCON -> cast.dive();
            case MONK -> cast.guard();
            case WEAPONMASTER -> cast.whirl();
            case INQUISITOR, EXORCIST -> cast.target();
            case PHOENIX -> cast.rebirth();
            default -> false;
        };
    }

    boolean alternate(UUID id, UUID target, Material weapon, int tick) {
        if (weapon != Material.IRON_SWORD && weapon != Material.IRON_AXE) return false;
        Strike old = strikes.put(id, new Strike(target, weapon, tick));
        return old != null
                && target.equals(old.target)
                && old.weapon != weapon
                && tick - old.tick <= 60;
    }

    /** Called after parries and attack modifiers, before vanilla applies damage. */
    void defend(Player victim, Player attacker, EntityDamageEvent event) {
        Cast cast = active.get(victim.getUniqueId());
        if (cast == null || event.isCancelled() || event.getFinalDamage() <= 0) return;
        if (cast.kit == PvpClass.FALCON && event.getCause() == EntityDamageEvent.DamageCause.FALL) {
            event.setCancelled(true);
            return;
        }
        if (attacker == null || victim.equals(attacker)) return;
        if (cast.kit == PvpClass.INQUISITOR && attacker.equals(cast.mark)) {
            cast.stop();
            message(attacker, "pvp.seal_broken", NamedTextColor.GREEN);
            message(victim, "pvp.seal_broken", NamedTextColor.YELLOW);
        } else if (cast.kit == PvpClass.MONK
                && event instanceof EntityDamageByEntityEvent hit
                && (hit.getDamager() instanceof Arrow
                        || hit.getDamager() instanceof SpectralArrow)) {
            event.setCancelled(true);
            hit.getDamager().remove();
            PvpCombat.heal(victim, 2);
            burst(victim.getEyeLocation(), Particle.HAPPY_VILLAGER);
        } else if (cast.kit == PvpClass.PHOENIX && event.getFinalDamage() >= victim.getHealth()) {
            cast.stop();
            event.setCancelled(true);
            victim.setFireTicks(0);
            victim.setHealth(6);
            effect(victim, PotionEffectType.RESISTANCE, 30, 1);
            burst(victim.getLocation().add(0, 1, 0), Particle.TOTEM_OF_UNDYING);
            victim.getWorld().playSound(victim.getLocation(), Sound.ITEM_TOTEM_USE, .7f, 1.3f);
        }
    }

    void forget(UUID id) {
        strikes.remove(id);
        strikes.values().removeIf(s -> s.target.equals(id));
        for (Cast cast : List.copyOf(active.values()))
            if (cast.caster.getUniqueId().equals(id)
                    || cast.mark != null && cast.mark.getUniqueId().equals(id)) cast.stop();
    }

    void clear() {
        for (Cast cast : List.copyOf(active.values())) cast.stop();
        strikes.clear();
    }

    // A replacement block at the same coordinates must never belong to an expired cast.
    void broken(Block block) {
        for (Cast cast : active.values()) cast.blocks.remove(block);
    }

    static Vector reflect(Vector direction, Vector normal) {
        return direction.clone().subtract(normal.clone().multiply(2 * direction.dot(normal)));
    }

    static double blastDamage(double distance, double alignment) {
        if (distance > 9 || alignment < .88) return 0;
        return (12 - distance) * (alignment >= .975 ? 1 : .55);
    }

    private static void message(Player player, String key, NamedTextColor color) {
        player.sendActionBar(I18n.tr("party.duels." + key).color(color));
    }

    private static void effect(Player p, PotionEffectType type, int ticks, int level) {
        p.addPotionEffect(new PotionEffect(type, ticks, level));
    }

    private static void burst(Location at, Particle particle) {
        at.getWorld().spawnParticle(particle, at, 16, .4, .45, .4, .04);
    }

    private static void trail(Location start, Vector direction, double length, Particle particle) {
        Location at = start.clone();
        Vector step = direction.clone().multiply(.45);
        for (double d = 0; d < length; d += .45) {
            at.getWorld().spawnParticle(particle, at, 1, 0, 0, 0, 0);
            at.add(step);
        }
    }

    private static boolean clearLine(Location from, Location to) {
        Vector delta = to.toVector().subtract(from.toVector());
        return delta.lengthSquared() < 1e-6
                || from.getWorld()
                                .rayTraceBlocks(
                                        from, delta, delta.length(), FluidCollisionMode.NEVER, true)
                        == null;
    }

    private final class Cast {
        final PvpClass kit;
        final Player caster;
        final Plugin plugin;
        final DuelArena arena;
        final Predicate<Player> fighting;
        final Supplier<List<Player>> opponents;
        final List<Block> blocks = new ArrayList<>();
        Player mark;
        BukkitTask task;
        int age;

        Cast(
                PvpClass kit,
                Player caster,
                Plugin plugin,
                DuelArena arena,
                Predicate<Player> fighting,
                Supplier<List<Player>> opponents) {
            this.kit = kit;
            this.caster = caster;
            this.plugin = plugin;
            this.arena = arena;
            this.fighting = fighting;
            this.opponents = opponents;
        }

        boolean run(int ticks, int period, IntPredicate step) {
            UUID id = caster.getUniqueId();
            Cast previous = active.get(id);
            if (previous != null) previous.stop();
            active.put(id, this);
            task =
                    Bukkit.getScheduler()
                            .runTaskTimer(
                                    plugin,
                                    () -> {
                                        age += period;
                                        if (!fighting.test(caster)
                                                || !step.test(age)
                                                || age >= ticks) stop();
                                    },
                                    period,
                                    period);
            return true;
        }

        void stop() {
            if (!active.remove(caster.getUniqueId(), this)) return;
            task.cancel();
            for (Block block : blocks) {
                if (arena.isPlaced(block)) {
                    block.setType(Material.AIR, false);
                    arena.broken(block);
                }
            }
            blocks.clear();
        }

        void damage(Player victim, double amount) {
            if (fighting.test(caster) && fighting.test(victim))
                combat.runAbilityDamage(caster.getUniqueId(), () -> victim.damage(amount, caster));
        }

        boolean fail(String key) {
            message(caster, key, NamedTextColor.YELLOW);
            return false;
        }

        boolean place(Block block, Material type) {
            if (!arena.canPlace(block)
                    || !block.getType().isAir()
                    || !block.getWorld()
                            .getNearbyEntities(
                                    BoundingBox.of(block), e -> e instanceof LivingEntity)
                            .isEmpty()) return false;
            block.setType(type, false);
            arena.track(block);
            blocks.add(block);
            return true;
        }

        boolean wall() {
            BlockFace front = caster.getFacing();
            Block center = caster.getLocation().getBlock().getRelative(front, 2);
            for (int i = -2; i <= 2; i++)
                for (int y = 0; y < 3; y++) {
                    if (i == 0 && y == 1) continue;
                    place(
                            center.getRelative(i * front.getModZ(), y, -i * front.getModX()),
                            Material.CYAN_WOOL);
                }
            if (blocks.isEmpty()) return fail("ability.no_room");
            caster.getWorld().playSound(center.getLocation(), Sound.BLOCK_WOOL_PLACE, 1, .6f);
            return run(160, 10, t -> !blocks.isEmpty());
        }

        boolean deploy() {
            var hit = caster.rayTraceBlocks(6, FluidCollisionMode.NEVER);
            boolean trap = kit == PvpClass.TRAPPER;
            if (hit == null
                    || hit.getHitBlock() == null
                    || hit.getHitBlockFace() != BlockFace.UP
                    || !place(
                            hit.getHitBlock().getRelative(BlockFace.UP),
                            trap ? Material.RED_WOOL : Material.ORANGE_WOOL))
                return fail("ability.deploy");
            Block base = blocks.getFirst();
            Location origin = base.getLocation().add(.5, 1.05, .5);
            return run(
                    trap ? 280 : 120,
                    trap ? 2 : 5,
                    t -> {
                        if (blocks.isEmpty() || !arena.isPlaced(base)) return false;
                        if (t < 20) return true;
                        if (t % 10 == 0)
                            origin.getWorld()
                                    .spawnParticle(
                                            trap ? Particle.SMOKE : Particle.ELECTRIC_SPARK,
                                            origin,
                                            3,
                                            .12,
                                            .1,
                                            .12,
                                            .01);
                        if (!trap && t % 20 != 0) return true;
                        Player best = null;
                        double range = trap ? 2.5 : 12;
                        double closest = range * range;
                        for (Player enemy : opponents.get()) {
                            double distance = enemy.getEyeLocation().distanceSquared(origin);
                            if (distance <= closest && clearLine(origin, enemy.getEyeLocation())) {
                                best = enemy;
                                closest = distance;
                            }
                        }
                        if (best == null) return true;
                        if (trap) {
                            origin.getWorld()
                                    .playSound(origin, Sound.ENTITY_GENERIC_EXPLODE, .7f, 1.4f);
                            burst(origin, Particle.CRIT);
                            effect(best, PotionEffectType.SLOWNESS, 50, 2);
                            damage(best, 10);
                            return false;
                        }
                        Vector direction =
                                best.getEyeLocation().toVector().subtract(origin.toVector());
                        if (closest > 1e-6)
                            trail(
                                    origin,
                                    direction.normalize(),
                                    Math.sqrt(closest),
                                    Particle.ELECTRIC_SPARK);
                        origin.getWorld()
                                .playSound(origin, Sound.BLOCK_DISPENSER_DISPENSE, .8f, 1.5f);
                        damage(best, 3);
                        return true;
                    });
        }

        boolean ricochet() {
            Location start = caster.getEyeLocation();
            Vector dir = start.getDirection();
            double remaining = 45;
            List<Player> enemies = opponents.get();
            for (int bounce = 0; bounce <= 3 && remaining > .01; bounce++) {
                var hit =
                        start.getWorld()
                                .rayTrace(
                                        start,
                                        dir,
                                        remaining,
                                        FluidCollisionMode.NEVER,
                                        true,
                                        .32,
                                        enemies::contains);
                double distance =
                        hit == null ? remaining : hit.getHitPosition().distance(start.toVector());
                trail(start, dir, distance, Particle.END_ROD);
                if (hit == null) break;
                if (hit.getHitEntity() instanceof Player enemy) {
                    damage(enemy, 7 + 2 * bounce);
                    break;
                }
                if (hit.getHitBlockFace() == null) break;
                Vector normal = hit.getHitBlockFace().getDirection();
                dir = reflect(dir, normal);
                start = hit.getHitPosition().toLocation(start.getWorld()).add(normal.multiply(.01));
                start.getWorld().playSound(start, Sound.BLOCK_AMETHYST_BLOCK_HIT, 1, 1.5f);
                remaining -= distance + .01;
            }
            return true;
        }

        boolean disc() {
            Location disc = caster.getEyeLocation();
            Vector outward = disc.getDirection();
            Set<UUID> hit = new HashSet<>();
            return run(
                    45,
                    1,
                    t -> {
                        if (t == 15) hit.clear();
                        Vector dir =
                                t <= 14
                                        ? outward
                                        : caster.getEyeLocation()
                                                .toVector()
                                                .subtract(disc.toVector());
                        if (dir.lengthSquared() < .01) return false;
                        double step = t <= 14 ? 1 : Math.min(1.25, dir.length());
                        dir.normalize();
                        var wall =
                                disc.getWorld()
                                        .rayTraceBlocks(
                                                disc, dir, step, FluidCollisionMode.NEVER, true);
                        double distance =
                                wall == null
                                        ? step
                                        : wall.getHitPosition().distance(disc.toVector());
                        for (Player enemy : opponents.get()) {
                            if (!hit.contains(enemy.getUniqueId())
                                    && enemy.getBoundingBox()
                                                    .expand(.38)
                                                    .rayTrace(disc.toVector(), dir, distance)
                                            != null
                                    && clearLine(disc, enemy.getEyeLocation())) {
                                hit.add(enemy.getUniqueId());
                                damage(enemy, 6);
                            }
                        }
                        trail(disc, dir, distance, Particle.CRIT);
                        disc.add(dir.clone().multiply(Math.max(0, distance - .001)));
                        disc.getWorld().spawnParticle(Particle.SWEEP_ATTACK, disc, 1, 0, 0, 0, 0);
                        if (wall != null && t <= 14) age = 14;
                        return wall == null || t <= 14;
                    });
        }

        boolean blast() {
            Location from = caster.getEyeLocation();
            Vector dir = from.getDirection();
            for (Player enemy : opponents.get()) {
                Vector offset =
                        enemy.getLocation().add(0, 1.2, 0).toVector().subtract(from.toVector());
                double range = offset.length();
                double amount = blastDamage(range, range < .01 ? 1 : offset.normalize().dot(dir));
                if (amount > 0 && caster.hasLineOfSight(enemy)) damage(enemy, amount);
            }
            from.getWorld().playSound(from, Sound.ENTITY_GENERIC_EXPLODE, .8f, 1.7f);
            for (int i = -2; i <= 2; i++)
                trail(from, dir.clone().rotateAroundY(i * .2), 6, Particle.SMOKE);
            caster.setVelocity(dir.multiply(-1.1).setY(.34));
            return true;
        }

        boolean dive() {
            if (!caster.isOnGround() || caster.isInsideVehicle()) return fail("ability.takeoff");
            Location facing = caster.getLocation();
            facing.setPitch(0);
            caster.setVelocity(facing.getDirection().multiply(.48).setY(1.02));
            return run(
                    65,
                    1,
                    t -> {
                        if (t < 4) return true;
                        if (caster.isOnGround()) {
                            burst(caster.getLocation(), Particle.CLOUD);
                            caster.getWorld()
                                    .playSound(
                                            caster.getLocation(),
                                            Sound.ENTITY_GENERIC_EXPLODE,
                                            .6f,
                                            1.8f);
                            for (Player enemy : opponents.get()) {
                                if (!PvpClass.visibleTarget(caster, enemy, 3.8)) continue;
                                enemy.setVelocity(enemy.getVelocity().setY(.62));
                                damage(enemy, 8);
                            }
                            return false;
                        }
                        if (caster.isSneaking()) {
                            Location aim = caster.getLocation();
                            aim.setPitch(0);
                            caster.setVelocity(aim.getDirection().multiply(.86).setY(-1.28));
                        }
                        caster.getWorld()
                                .spawnParticle(
                                        Particle.CLOUD, caster.getLocation(), 2, .15, .1, .15, .01);
                        return true;
                    });
        }

        boolean guard() {
            for (Player enemy : opponents.get()) {
                if (!PvpClass.visibleTarget(caster, enemy, 5)) continue;
                Vector away =
                        enemy.getLocation()
                                .toVector()
                                .subtract(caster.getLocation().toVector())
                                .setY(0);
                if (away.lengthSquared() > .001)
                    enemy.setVelocity(away.normalize().multiply(1.45).setY(.42));
            }
            return run(
                    100,
                    5,
                    t -> {
                        caster.getWorld()
                                .spawnParticle(
                                        Particle.ENCHANT,
                                        caster.getEyeLocation(),
                                        8,
                                        .6,
                                        .4,
                                        .6,
                                        .05);
                        return true;
                    });
        }

        boolean whirl() {
            return run(
                    45,
                    15,
                    t -> {
                        Location at = caster.getLocation().add(0, 1, 0);
                        at.getWorld().playSound(at, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1, .9f);
                        for (int i = 0; i < 12; i++) {
                            double a = Math.PI * i / 6;
                            at.getWorld()
                                    .spawnParticle(
                                            Particle.SWEEP_ATTACK,
                                            at.clone().add(2.8 * Math.cos(a), 0, 2.8 * Math.sin(a)),
                                            1);
                        }
                        for (Player enemy : opponents.get())
                            if (PvpClass.visibleTarget(caster, enemy, 3.5)) damage(enemy, 4);
                        return true;
                    });
        }

        boolean target() {
            mark = PartyTargeting.select(caster, opponents.get(), 16);
            if (mark == null) return fail("ability.specialist_target");
            if (kit == PvpClass.EXORCIST) {
                transfer(
                        mark,
                        caster,
                        List.of(
                                PotionEffectType.STRENGTH,
                                PotionEffectType.RESISTANCE,
                                PotionEffectType.REGENERATION,
                                PotionEffectType.SPEED));
                transfer(
                        caster,
                        mark,
                        List.of(
                                PotionEffectType.WITHER,
                                PotionEffectType.POISON,
                                PotionEffectType.BLINDNESS,
                                PotionEffectType.SLOWNESS,
                                PotionEffectType.WEAKNESS));
                effect(mark, PotionEffectType.WEAKNESS, 60, 0);
                burst(mark.getEyeLocation(), Particle.WITCH);
                return true;
            }
            mark.sendActionBar(
                    I18n.tr("party.duels.pvp.seal_warning", caster.getName())
                            .color(NamedTextColor.RED));
            mark.playSound(mark.getLocation(), Sound.BLOCK_BELL_USE, 1, .65f);
            return run(
                    80,
                    5,
                    t -> {
                        if (!fighting.test(mark)) return false;
                        mark.getWorld()
                                .spawnParticle(
                                        Particle.SOUL,
                                        mark.getEyeLocation().add(0, .6, 0),
                                        4,
                                        .2,
                                        .1,
                                        .2,
                                        .01);
                        if (t == 80) {
                            burst(mark.getEyeLocation(), Particle.SOUL_FIRE_FLAME);
                            damage(mark, 10);
                        }
                        return true;
                    });
        }

        void transfer(Player from, Player to, List<PotionEffectType> types) {
            for (PotionEffectType type : types) {
                PotionEffect current = from.getPotionEffect(type);
                // Leave permanent class traits and long-lived kit effects alone.
                if (current == null || current.isInfinite() || current.getDuration() > 400)
                    continue;
                from.removePotionEffect(type);
                effect(
                        to,
                        type,
                        Math.min(100, current.getDuration()),
                        Math.min(1, current.getAmplifier()));
                return;
            }
        }

        boolean rebirth() {
            return run(
                    80,
                    4,
                    t -> {
                        caster.getWorld()
                                .spawnParticle(
                                        Particle.FLAME,
                                        caster.getLocation().add(0, 1, 0),
                                        8,
                                        .35,
                                        .55,
                                        .35,
                                        .01);
                        return true;
                    });
        }
    }
}
