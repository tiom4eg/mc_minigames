package me.petr1furious.potatominigames.games.party;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Runtime state, math and timed abilities for the expanded Group PvP+ classes. */
final class PvpExpandedCombat {
    final PvpSpecialists specialists = new PvpSpecialists(this);
    static final int REWIND_SECONDS = 4;
    static final int REWIND_MIN_AGE = 2;
    static final double REWIND_MAX_HEAL = 6.0;
    static final int WITHER_COOLDOWN = 6;
    static final int WITHER_TICKS = 50;
    static final int HOOK_BLOCK_COOLDOWN_TICKS = 80;
    static final int HOOK_ENTITY_COOLDOWN_TICKS = 100;
    static final double ANCHOR_RANGE = 9.0;
    static final double ANCHOR_DAMAGE = 3.0;
    static final int SLAM_DELAY_TICKS = 8;
    static final double SLAM_RADIUS = 5.0;
    static final double SLAM_CORE_RADIUS = 1.5;
    static final double SLAM_DAMAGE = 7.0;
    static final double SLAM_EDGE_DAMAGE = 3.0;
    static final int VAMPIRE_LEECH_TICKS = 50;
    static final int VAMPIRE_EXECUTE_COOLDOWN = 4;
    static final double VAMPIRE_EXECUTE_THRESHOLD = 10.0;
    static final double VAMPIRE_EXECUTE_BONUS = 2.0;
    static final double VAMPIRE_BITE_RANGE = 7.0;
    static final double VAMPIRE_BITE_DAMAGE = 4.0;
    static final double VAMPIRE_BITE_HEAL = 3.0;
    static final int SPIDER_VENOM_COOLDOWN = 6;
    static final int SPIDER_VENOM_TICKS = 60;
    static final int SPIDER_WEB_DURATION_TICKS = 160;
    static final int SPIDER_SNARE_DURATION_TICKS = 100;
    static final int SPIDER_WEB_CAP = 6;
    static final double SWAP_RANGE = 28.0;
    static final int SAMURAI_COMBO_WINDOW_TICKS = 100;
    static final int SAMURAI_COMBO_HITS = 3;
    static final double SAMURAI_COMBO_BONUS = 4.0;
    static final int SAMURAI_PARRY_TICKS = 30;
    static final double SAMURAI_COUNTER_DAMAGE = 5.0;
    static final double SNIPER_LONGSHOT_RANGE = 14.0;
    static final double SNIPER_LONGSHOT_BONUS = 4.0;
    static final double RAILGUN_RANGE = 48.0;
    static final double RAILGUN_LONG_RANGE = 18.0;
    static final double RAILGUN_DAMAGE = 9.0;
    static final double RAILGUN_LONG_DAMAGE = 11.0;
    static final int DRUID_BARK_COOLDOWN = 4;
    static final double DRUID_BARK_DAMAGE = 2.0;
    static final double GROVE_RADIUS = 4.0;
    static final int GROVE_SECONDS = 6;
    static final double GROVE_HEAL = 2.0;
    static final double GROVE_DAMAGE = 1.5;
    static final double VORTEX_RADIUS = 5.5;
    static final int VORTEX_TICKS = 60;
    static final double VORTEX_EXPLODE_DAMAGE = 5.0;
    static final int GAMBLER_PASSIVE_COOLDOWN = 3;
    static final double GAMBLER_NOVA_RANGE = 7.0;
    static final double GAMBLER_NOVA_DAMAGE = 5.0;
    static final double GAMBLER_CURSE_RANGE = 12.0;

    private static final NamespacedKey WEB_SNARE =
            new NamespacedKey("potatominigames", "pvp_web_snare");

    record HistoryPoint(long second, Location location, double health) {}

    private static final class Combo {
        int hits;
        int lastTick;
    }

    private final Map<UUID, Deque<HistoryPoint>> history = new HashMap<>();
    private final Map<UUID, Long> witherReady = new HashMap<>();
    private final Map<UUID, Integer> hookReady = new HashMap<>();
    private final Map<UUID, Integer> vampireLeechReady = new HashMap<>();
    private final Map<UUID, Long> vampireExecuteReady = new HashMap<>();
    private final Map<UUID, Long> spiderVenomReady = new HashMap<>();
    private final Map<UUID, Integer> pearlGraceUntil = new HashMap<>();
    private final Map<UUID, Combo> samuraiCombos = new HashMap<>();
    private final Map<UUID, Integer> parryUntil = new HashMap<>();
    private final Map<UUID, Long> druidBarkReady = new HashMap<>();
    private final Map<UUID, Long> gamblerPassiveReady = new HashMap<>();
    private final Map<UUID, List<BukkitTask>> playerTasks = new HashMap<>();
    private final List<BukkitTask> webTasks = new ArrayList<>();
    private final Set<UUID> abilityDamage = new HashSet<>();
    private final Set<UUID> counterDamage = new HashSet<>();

    void recordHistory(UUID id, Location location, double health, long second) {
        Deque<HistoryPoint> points = history.computeIfAbsent(id, ignored -> new ArrayDeque<>());
        points.addLast(new HistoryPoint(second, location.clone(), health));
        while (points.size() > REWIND_SECONDS + 3) points.removeFirst();
    }

    HistoryPoint rewindTarget(UUID id, long now) {
        Deque<HistoryPoint> points = history.get(id);
        if (points == null || points.isEmpty()) return null;
        HistoryPoint best = null;
        long targetSecond = now - REWIND_SECONDS;
        for (HistoryPoint point : points) {
            if (now - point.second() < REWIND_MIN_AGE) continue;
            if (best == null
                    || Math.abs(point.second() - targetSecond)
                            < Math.abs(best.second() - targetSecond)) {
                best = point;
            }
        }
        return best;
    }

    static double rewindHealth(double currentHealth, double recordedHealth, double maxHealth) {
        double restored = Math.min(recordedHealth, currentHealth + REWIND_MAX_HEAL);
        return Math.clamp(Math.max(currentHealth, restored), 0.5, maxHealth);
    }

    boolean activateRewind(
            Player player,
            long now,
            Predicate<Location> arenaContains,
            BiConsumer<Player, Location> teleporter) {
        HistoryPoint snapshot = rewindTarget(player.getUniqueId(), now);
        if (snapshot == null) {
            player.sendActionBar(
                    I18n.tr("party.duels.ability.rewind_empty").color(NamedTextColor.YELLOW));
            return false;
        }
        Location dest = snapshot.location().clone();
        if (!arenaContains.test(dest) || !player.getWorld().getWorldBorder().isInside(dest)) {
            player.sendActionBar(
                    I18n.tr("party.duels.ability.rewind_unsafe").color(NamedTextColor.YELLOW));
            return false;
        }
        Location from = player.getLocation();
        from.getWorld()
                .spawnParticle(Particle.PORTAL, from.clone().add(0, 1, 0), 20, .35, .6, .35, .1);
        teleporter.accept(player, dest);
        player.setFireTicks(0);
        double targetHealth = rewindHealth(player.getHealth(), snapshot.health(), 20.0);
        player.setHealth(targetHealth);
        dest.getWorld()
                .spawnParticle(Particle.END_ROD, dest.clone().add(0, 1, 0), 18, .35, .6, .35, .05);
        dest.getWorld().playSound(dest, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 1.4f);
        player.sendActionBar(I18n.tr("party.duels.pvp.rewound").color(NamedTextColor.AQUA));
        return true;
    }

    boolean witherProc(UUID id, long second) {
        if (second < witherReady.getOrDefault(id, 0L)) return false;
        witherReady.put(id, second + WITHER_COOLDOWN);
        return true;
    }

    boolean hookReady(UUID id, int tick, boolean enemy) {
        Integer ready = hookReady.get(id);
        if (ready != null && tick - ready < 0) return false;
        hookReady.put(id, tick + (enemy ? HOOK_ENTITY_COOLDOWN_TICKS : HOOK_BLOCK_COOLDOWN_TICKS));
        return true;
    }

    int hookRemainingTicks(UUID id, int tick) {
        Integer ready = hookReady.get(id);
        return ready == null ? 0 : Math.max(0, ready - tick);
    }

    static Vector zipVelocity(Vector from, Vector to) {
        Vector delta = to.clone().subtract(from);
        Vector horiz = delta.clone().setY(0);
        double dist = horiz.length();
        Vector out =
                dist > 1.0e-6
                        ? horiz.normalize().multiply(Math.clamp(dist * .13 + .45, .55, 1.45))
                        : new Vector();
        double y = Math.clamp(delta.getY() * .16 + .38, .3, .85);
        return out.setY(y);
    }

    static Vector yankVelocity(Vector victim, Vector grappler) {
        Vector delta = grappler.clone().subtract(victim).setY(0);
        if (delta.lengthSquared() < 1.0e-6) return new Vector(0, .25, 0);
        return delta.normalize().multiply(1.15).setY(.32);
    }

    boolean activateAnchorYank(Player caster, List<Player> opponents) {
        List<Player> pulled = new ArrayList<>();
        for (Player target : opponents) {
            if (PvpClass.visibleTarget(caster, target, ANCHOR_RANGE)) pulled.add(target);
        }
        if (pulled.isEmpty()) {
            caster.sendActionBar(
                    I18n.tr("party.duels.ability.no_nearby_enemy").color(NamedTextColor.YELLOW));
            return false;
        }
        caster.getWorld().playSound(caster.getLocation(), Sound.BLOCK_CHAIN_BREAK, 1.0f, .8f);
        caster.getWorld()
                .spawnParticle(
                        Particle.SWEEP_ATTACK,
                        caster.getLocation().add(0, 1, 0),
                        6,
                        1.5,
                        .3,
                        1.5,
                        0);
        runAbilityDamage(
                caster.getUniqueId(),
                () -> {
                    for (Player target : pulled) {
                        if (!target.isValid() || target.isDead()) continue;
                        target.damage(ANCHOR_DAMAGE, caster);
                        target.setVelocity(
                                yankVelocity(
                                        target.getLocation().toVector(),
                                        caster.getLocation().toVector()));
                        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1));
                    }
                });
        return true;
    }

    static double slamDamage(double distance) {
        if (distance > SLAM_RADIUS) return 0;
        double fraction =
                Math.clamp((distance - SLAM_CORE_RADIUS) / (SLAM_RADIUS - SLAM_CORE_RADIUS), 0, 1);
        return SLAM_DAMAGE + (SLAM_EDGE_DAMAGE - SLAM_DAMAGE) * fraction;
    }

    boolean activateSeismicSlam(
            Player caster,
            Plugin plugin,
            Predicate<Player> fighting,
            Supplier<List<LivingEntity>> targets) {
        Vector facing = caster.getLocation().getDirection().setY(0);
        if (facing.lengthSquared() < 1.0e-6) facing = new Vector(0, 0, 1);
        caster.setVelocity(facing.normalize().multiply(.45).setY(.45));
        caster.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 80, 0));
        caster.getWorld()
                .playSound(caster.getLocation(), Sound.ENTITY_IRON_GOLEM_ATTACK, 1.0f, .7f);
        UUID id = caster.getUniqueId();
        BukkitTask task =
                Bukkit.getScheduler()
                        .runTaskLater(
                                plugin,
                                () -> {
                                    if (!fighting.test(caster)) return;
                                    Location center = caster.getLocation();
                                    center.getWorld()
                                            .playSound(center, Sound.BLOCK_ANVIL_LAND, .9f, .6f);
                                    center.getWorld()
                                            .spawnParticle(
                                                    Particle.EXPLOSION,
                                                    center.clone().add(0, .3, 0),
                                                    4,
                                                    1.2,
                                                    .2,
                                                    1.2,
                                                    0);
                                    for (int i = 0; i < 20; i++) {
                                        double angle = i * Math.PI / 10;
                                        center.getWorld()
                                                .spawnParticle(
                                                        Particle.CLOUD,
                                                        center.getX()
                                                                + Math.cos(angle) * SLAM_RADIUS,
                                                        center.getY() + .2,
                                                        center.getZ()
                                                                + Math.sin(angle) * SLAM_RADIUS,
                                                        1,
                                                        0,
                                                        .05,
                                                        0,
                                                        0);
                                    }
                                    runAbilityDamage(
                                            id,
                                            () -> {
                                                for (LivingEntity target : targets.get()) {
                                                    if (!fighting.test(caster)) break;
                                                    if (target.equals(caster)
                                                            || !target.isValid()
                                                            || target.isDead()
                                                            || !target.getWorld()
                                                                    .equals(center.getWorld()))
                                                        continue;
                                                    double dist =
                                                            target.getLocation().distance(center);
                                                    if (dist > SLAM_RADIUS
                                                            || !PvpThunder.exposed(center, target))
                                                        continue;
                                                    double dmg = slamDamage(dist);
                                                    if (dmg > 0) target.damage(dmg, caster);
                                                    Vector away =
                                                            target.getLocation()
                                                                    .toVector()
                                                                    .subtract(center.toVector())
                                                                    .setY(0);
                                                    if (away.lengthSquared() < 1.0e-6)
                                                        away = new Vector(0, 0, 1);
                                                    target.setVelocity(
                                                            away.normalize()
                                                                    .multiply(.45)
                                                                    .setY(.65));
                                                }
                                            });
                                },
                                SLAM_DELAY_TICKS);
        trackTask(id, task);
        return true;
    }

    boolean vampireLeech(UUID id, int tick) {
        Integer ready = vampireLeechReady.get(id);
        if (ready != null && tick - ready < 0) return false;
        vampireLeechReady.put(id, tick + VAMPIRE_LEECH_TICKS);
        return true;
    }

    boolean vampireExecute(UUID id, long second, double targetHealth) {
        if (targetHealth > VAMPIRE_EXECUTE_THRESHOLD
                || second < vampireExecuteReady.getOrDefault(id, 0L)) return false;
        vampireExecuteReady.put(id, second + VAMPIRE_EXECUTE_COOLDOWN);
        return true;
    }

    boolean activateBatSwarm(Player caster, List<Player> opponents) {
        Location loc = caster.getLocation();
        Vector facing = loc.getDirection().setY(0);
        if (facing.lengthSquared() < 1.0e-6) facing = new Vector(0, 0, 1);
        caster.setVelocity(facing.normalize().multiply(.95).setY(.25));
        caster.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 70, 1));
        caster.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 70, 1));
        caster.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 70, 0));
        loc.getWorld().playSound(loc, Sound.ENTITY_BAT_TAKEOFF, 1.0f, .9f);
        loc.getWorld()
                .spawnParticle(Particle.LARGE_SMOKE, loc.clone().add(0, 1, 0), 16, .5, .5, .5, .05);
        Player victim = PartyTargeting.nearestVisible(caster, opponents, VAMPIRE_BITE_RANGE);
        if (victim != null) {
            runAbilityDamage(
                    caster.getUniqueId(),
                    () -> {
                        victim.damage(VAMPIRE_BITE_DAMAGE, caster);
                    });
            PvpCombat.heal(caster, VAMPIRE_BITE_HEAL);
            victim.getWorld()
                    .spawnParticle(
                            Particle.DAMAGE_INDICATOR,
                            victim.getLocation().add(0, 1, 0),
                            8,
                            .3,
                            .4,
                            .3,
                            0);
            caster.sendActionBar(I18n.tr("party.duels.pvp.vampire_bite").color(NamedTextColor.RED));
        }
        return true;
    }

    boolean spiderVenom(UUID id, long second) {
        if (second < spiderVenomReady.getOrDefault(id, 0L)) return false;
        spiderVenomReady.put(id, second + SPIDER_VENOM_COOLDOWN);
        return true;
    }

    static boolean isWebSnare(Entity entity) {
        return entity instanceof Snowball
                && entity.getPersistentDataContainer().has(WEB_SNARE, PersistentDataType.BYTE);
    }

    boolean activateWebSnare(Player caster, ArenaProjectiles projectiles, long now) {
        Snowball ball = caster.launchProjectile(Snowball.class);
        ball.setVelocity(caster.getEyeLocation().getDirection().normalize().multiply(1.55));
        ball.getPersistentDataContainer().set(WEB_SNARE, PersistentDataType.BYTE, (byte) 1);
        projectiles.track(caster.getUniqueId(), ball, now * 20);
        caster.getWorld().playSound(caster.getLocation(), Sound.ENTITY_SPIDER_AMBIENT, .9f, 1.3f);
        refillItem(caster, Material.COBWEB, 2, SPIDER_WEB_CAP);
        return true;
    }

    void trackTemporaryWeb(Block block, int ticks, Plugin plugin, Consumer<Block> onRemoved) {
        BukkitTask task =
                Bukkit.getScheduler()
                        .runTaskLater(
                                plugin,
                                () -> {
                                    if (block.getType() == Material.COBWEB) {
                                        block.setType(Material.AIR, false);
                                        onRemoved.accept(block);
                                    }
                                },
                                ticks);
        webTasks.add(task);
    }

    void spawnSnareWebs(
            Player caster,
            Location impact,
            DuelArena arena,
            Plugin plugin,
            List<Player> opponents) {
        Block center = impact.getBlock();
        int[][] offsets = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] offset : offsets) {
            Block cell = center.getRelative(offset[0], 0, offset[1]);
            if (arena.canPlace(cell) && cell.getType().isAir()) {
                cell.setType(Material.COBWEB, false);
                arena.track(cell);
                trackTemporaryWeb(cell, SPIDER_SNARE_DURATION_TICKS, plugin, arena::broken);
            }
        }
        impact.getWorld().spawnParticle(Particle.CLOUD, impact, 14, .8, .4, .8, .02);
        impact.getWorld().playSound(impact, Sound.BLOCK_COBWEB_PLACE, 1.0f, .9f);
        for (Player target : opponents) {
            if (target.getWorld().equals(impact.getWorld())
                    && target.getLocation().distanceSquared(impact) <= 2.75 * 2.75) {
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1));
                target.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 60, 0));
            }
        }
    }

    void markPearlTeleport(UUID id, int tick) {
        pearlGraceUntil.put(id, tick + 2);
    }

    boolean hasPearlGrace(UUID id, int tick) {
        Integer until = pearlGraceUntil.get(id);
        return until != null && tick <= until;
    }

    boolean activateSpatialSwap(
            Player caster,
            List<Player> opponents,
            Predicate<Location> arenaContains,
            BiConsumer<Player, Location> teleporter) {
        Player target = PartyTargeting.select(caster, opponents, SWAP_RANGE);
        if (target == null) {
            caster.sendActionBar(
                    I18n.tr("party.duels.ability.swap_target").color(NamedTextColor.YELLOW));
            return false;
        }
        Location casterLoc = caster.getLocation().clone();
        Location targetLoc = target.getLocation().clone();
        if (!arenaContains.test(casterLoc)
                || !arenaContains.test(targetLoc)
                || !caster.getWorld().getWorldBorder().isInside(targetLoc)
                || !target.getWorld().getWorldBorder().isInside(casterLoc)) {
            caster.sendActionBar(
                    I18n.tr("party.duels.ability.swap_target").color(NamedTextColor.YELLOW));
            return false;
        }
        if (caster.isInsideVehicle()) caster.leaveVehicle();
        if (target.isInsideVehicle()) target.leaveVehicle();
        teleporter.accept(caster, targetLoc);
        teleporter.accept(target, casterLoc);
        casterLoc
                .getWorld()
                .spawnParticle(Particle.PORTAL, casterLoc.clone().add(0, 1, 0), 25, .4, .6, .4, .1);
        targetLoc
                .getWorld()
                .spawnParticle(Particle.PORTAL, targetLoc.clone().add(0, 1, 0), 25, .4, .6, .4, .1);
        casterLoc.getWorld().playSound(casterLoc, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.2f);
        targetLoc.getWorld().playSound(targetLoc, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.2f);
        target.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 30, 0));
        target.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 60, 0));
        caster.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 60, 0));
        target.sendActionBar(I18n.tr("party.duels.pvp.swapped").color(NamedTextColor.DARK_PURPLE));
        return true;
    }

    boolean samuraiCombo(UUID id, int tick) {
        Combo combo = samuraiCombos.computeIfAbsent(id, ignored -> new Combo());
        if (combo.hits > 0 && tick - combo.lastTick > SAMURAI_COMBO_WINDOW_TICKS) combo.hits = 0;
        combo.hits++;
        combo.lastTick = tick;
        if (combo.hits >= SAMURAI_COMBO_HITS) {
            combo.hits = 0;
            return true;
        }
        return false;
    }

    void startParry(Player caster, int tick) {
        parryUntil.put(caster.getUniqueId(), tick + SAMURAI_PARRY_TICKS);
        caster.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, SAMURAI_PARRY_TICKS, 1));
        caster.getWorld().playSound(caster.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1.0f, 1.5f);
        caster.getWorld()
                .spawnParticle(
                        Particle.CRIT, caster.getLocation().add(0, 1, 0), 14, .4, .5, .4, .05);
        caster.sendActionBar(I18n.tr("party.duels.pvp.parry_ready").color(NamedTextColor.WHITE));
    }

    boolean consumeParry(UUID id, int tick) {
        Integer until = parryUntil.get(id);
        if (until == null || tick > until) {
            parryUntil.remove(id);
            return false;
        }
        parryUntil.remove(id);
        return true;
    }

    static double railgunDamage(double distance) {
        return distance >= RAILGUN_LONG_RANGE ? RAILGUN_LONG_DAMAGE : RAILGUN_DAMAGE;
    }

    boolean activateRailgun(
            Player caster, List<LivingEntity> targets, Consumer<Player> onHitPlayer) {
        Location eye = caster.getEyeLocation();
        Vector direction = eye.getDirection().normalize();
        RayTraceResult blockHit =
                caster.getWorld()
                        .rayTraceBlocks(
                                eye, direction, RAILGUN_RANGE, FluidCollisionMode.NEVER, true);
        double maxDist =
                blockHit == null
                        ? RAILGUN_RANGE
                        : blockHit.getHitPosition().distance(eye.toVector());
        LivingEntity bestTarget = null;
        double bestDist = maxDist;
        for (LivingEntity target : targets) {
            if (target.equals(caster)
                    || !target.isValid()
                    || target.isDead()
                    || !target.getWorld().equals(eye.getWorld())) continue;
            var hit =
                    target.getBoundingBox()
                            .clone()
                            .expand(.45)
                            .rayTrace(eye.toVector(), direction, bestDist);
            if (hit != null) {
                double dist = hit.getHitPosition().distance(eye.toVector());
                if (dist < bestDist) {
                    bestDist = dist;
                    bestTarget = target;
                }
            }
        }
        for (double d = 1.0; d <= bestDist; d += .85) {
            Location point = eye.clone().add(direction.clone().multiply(d));
            eye.getWorld().spawnParticle(Particle.END_ROD, point, 1, 0, 0, 0, 0, null, true);
        }
        eye.getWorld().playSound(eye, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1.0f, 1.7f);
        Vector recoil = direction.clone().setY(0);
        if (recoil.lengthSquared() > 1.0e-6) {
            caster.setVelocity(
                    caster.getVelocity().add(recoil.normalize().multiply(-.35).setY(.12)));
        }
        if (bestTarget != null) {
            LivingEntity hitTarget = bestTarget;
            double dist = bestDist;
            runAbilityDamage(
                    caster.getUniqueId(),
                    () -> {
                        hitTarget.damage(railgunDamage(dist), caster);
                    });
            hitTarget.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 80, 0));
            hitTarget.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1));
            hitTarget
                    .getWorld()
                    .spawnParticle(
                            Particle.CRIT,
                            hitTarget.getLocation().add(0, 1, 0),
                            14,
                            .3,
                            .5,
                            .3,
                            .1);
            caster.playSound(caster.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, .9f, 1.6f);
            if (hitTarget instanceof Player hitPlayer) onHitPlayer.accept(hitPlayer);
        }
        return true;
    }

    boolean druidBark(UUID id, long second) {
        if (second < druidBarkReady.getOrDefault(id, 0L)) return false;
        druidBarkReady.put(id, second + DRUID_BARK_COOLDOWN);
        return true;
    }

    boolean activateSacredGrove(
            Player caster,
            Plugin plugin,
            Predicate<Player> fighting,
            Supplier<List<Player>> opponents) {
        Location center = caster.getLocation().clone();
        UUID id = caster.getUniqueId();
        center.getWorld().playSound(center, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, .9f, .8f);
        int[] pulses = {0};
        BukkitTask[] holder = {null};
        holder[0] =
                Bukkit.getScheduler()
                        .runTaskTimer(
                                plugin,
                                () -> {
                                    if (!fighting.test(caster)
                                            || !caster.getWorld().equals(center.getWorld())
                                            || pulses[0] >= GROVE_SECONDS * 2) {
                                        if (holder[0] != null) holder[0].cancel();
                                        return;
                                    }
                                    boolean applyEffect = pulses[0] % 2 == 0;
                                    pulses[0]++;
                                    for (int i = 0; i < 20; i++) {
                                        double angle = i * Math.PI / 10;
                                        center.getWorld()
                                                .spawnParticle(
                                                        Particle.HAPPY_VILLAGER,
                                                        center.getX()
                                                                + Math.cos(angle) * GROVE_RADIUS,
                                                        center.getY() + .2,
                                                        center.getZ()
                                                                + Math.sin(angle) * GROVE_RADIUS,
                                                        1,
                                                        0,
                                                        .05,
                                                        0,
                                                        0,
                                                        null,
                                                        true);
                                    }
                                    if (!applyEffect) return;
                                    if (caster.getLocation().distanceSquared(center)
                                            <= GROVE_RADIUS * GROVE_RADIUS) {
                                        PvpCombat.heal(caster, GROVE_HEAL);
                                        caster.addPotionEffect(
                                                new PotionEffect(
                                                        PotionEffectType.RESISTANCE, 30, 0));
                                    }
                                    runAbilityDamage(
                                            id,
                                            () -> {
                                                for (Player enemy : opponents.get()) {
                                                    if (!fighting.test(caster)) break;
                                                    if (enemy.getWorld().equals(center.getWorld())
                                                            && enemy.getLocation()
                                                                            .distanceSquared(center)
                                                                    <= GROVE_RADIUS
                                                                            * GROVE_RADIUS) {
                                                        enemy.damage(GROVE_DAMAGE, caster);
                                                        enemy.addPotionEffect(
                                                                new PotionEffect(
                                                                        PotionEffectType.SLOWNESS,
                                                                        30,
                                                                        1));
                                                    }
                                                }
                                            });
                                },
                                0,
                                10);
        trackTask(id, holder[0]);
        return true;
    }

    static Vector vortexPull(Vector victim, Vector center) {
        Vector toward = center.clone().subtract(victim);
        double dist = toward.length();
        if (dist < .6) return new Vector(0, .04, 0);
        return toward.normalize().multiply(Math.clamp(dist * .09 + .18, .22, .52)).setY(.08);
    }

    boolean activateSingularity(
            Player caster,
            Plugin plugin,
            Predicate<Player> fighting,
            Predicate<Location> arenaContains,
            Supplier<List<Player>> opponents) {
        PvpThunder.Aim aim = PvpThunder.aim(caster);
        Location point;
        if (aim != null && aim.point().distanceSquared(caster.getLocation()) <= 32 * 32) {
            point = aim.point();
        } else {
            point =
                    caster.getEyeLocation()
                            .add(caster.getEyeLocation().getDirection().normalize().multiply(14));
            point.setY(Math.max(PvpArena.FLOOR + 1.2, point.getY()));
        }
        if (!arenaContains.test(point)) {
            caster.sendActionBar(
                    I18n.tr("party.duels.ability.gravity_aim").color(NamedTextColor.YELLOW));
            return false;
        }
        UUID id = caster.getUniqueId();
        point.getWorld().playSound(point, Sound.BLOCK_BEACON_DEACTIVATE, 1.0f, .6f);
        int[] elapsed = {0};
        BukkitTask[] holder = {null};
        holder[0] =
                Bukkit.getScheduler()
                        .runTaskTimer(
                                plugin,
                                () -> {
                                    if (!fighting.test(caster)
                                            || !caster.getWorld().equals(point.getWorld())) {
                                        if (holder[0] != null) holder[0].cancel();
                                        return;
                                    }
                                    elapsed[0] += 4;
                                    for (int i = 0; i < 16; i++) {
                                        double angle = i * Math.PI / 8 + elapsed[0] * .2;
                                        double r =
                                                VORTEX_RADIUS
                                                        * Math.max(.2, 1.0 - elapsed[0] / 75.0);
                                        point.getWorld()
                                                .spawnParticle(
                                                        Particle.PORTAL,
                                                        point.getX() + Math.cos(angle) * r,
                                                        point.getY() + .5,
                                                        point.getZ() + Math.sin(angle) * r,
                                                        1,
                                                        0,
                                                        0,
                                                        0,
                                                        0,
                                                        null,
                                                        true);
                                    }
                                    if (elapsed[0] < VORTEX_TICKS) {
                                        for (Player enemy : opponents.get()) {
                                            if (enemy.getWorld().equals(point.getWorld())
                                                    && enemy.getLocation().distanceSquared(point)
                                                            <= VORTEX_RADIUS * VORTEX_RADIUS
                                                    && PvpThunder.exposed(point, enemy)) {
                                                enemy.setVelocity(
                                                        vortexPull(
                                                                enemy.getLocation().toVector(),
                                                                point.toVector()));
                                            }
                                        }
                                        return;
                                    }
                                    if (holder[0] != null) holder[0].cancel();
                                    point.getWorld()
                                            .playSound(
                                                    point,
                                                    Sound.ENTITY_SHULKER_BULLET_HIT,
                                                    1.0f,
                                                    .5f);
                                    point.getWorld()
                                            .spawnParticle(
                                                    Particle.EXPLOSION, point, 2, .4, .4, .4, 0);
                                    runAbilityDamage(
                                            id,
                                            () -> {
                                                for (Player enemy : opponents.get()) {
                                                    if (!fighting.test(caster)) break;
                                                    if (enemy.getWorld().equals(point.getWorld())
                                                            && enemy.getLocation()
                                                                            .distanceSquared(point)
                                                                    <= VORTEX_RADIUS * VORTEX_RADIUS
                                                            && PvpThunder.exposed(point, enemy)) {
                                                        enemy.damage(VORTEX_EXPLODE_DAMAGE, caster);
                                                        enemy.setVelocity(new Vector(0, .55, 0));
                                                    }
                                                }
                                            });
                                },
                                1,
                                4);
        trackTask(id, holder[0]);
        return true;
    }

    boolean gamblerPassive(UUID id, long second) {
        if (second < gamblerPassiveReady.getOrDefault(id, 0L)) return false;
        gamblerPassiveReady.put(id, second + GAMBLER_PASSIVE_COOLDOWN);
        return true;
    }

    /** Returns the cooldown in seconds to apply (8 on a Bust roll, normal 16 otherwise). */
    int activateChaosDie(Player caster, List<Player> opponents, Random random) {
        int roll = random.nextInt(6) + 1;
        switch (roll) {
            case 6 -> {
                caster.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 100, 0));
                caster.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 100, 1));
                caster.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 100, 1));
                caster.getWorld()
                        .playSound(
                                caster.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, .8f, 1.3f);
                caster.getWorld()
                        .spawnParticle(
                                Particle.TOTEM_OF_UNDYING,
                                caster.getLocation().add(0, 1, 0),
                                20,
                                .5,
                                .6,
                                .5,
                                .1);
            }
            case 5 -> {
                caster.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 100, 1));
                caster.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 1));
                caster.getWorld()
                        .playSound(
                                caster.getLocation(),
                                Sound.BLOCK_ENCHANTMENT_TABLE_USE,
                                1.0f,
                                1.2f);
            }
            case 4 -> {
                caster.getWorld()
                        .playSound(caster.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, .7f, 1.3f);
                caster.getWorld()
                        .spawnParticle(
                                Particle.FLAME,
                                caster.getLocation().add(0, 1, 0),
                                24,
                                1.5,
                                .5,
                                1.5,
                                .05);
                runAbilityDamage(
                        caster.getUniqueId(),
                        () -> {
                            for (Player enemy : opponents) {
                                if (!PvpClass.visibleTarget(caster, enemy, GAMBLER_NOVA_RANGE))
                                    continue;
                                enemy.damage(GAMBLER_NOVA_DAMAGE, caster);
                                enemy.addPotionEffect(
                                        new PotionEffect(PotionEffectType.GLOWING, 80, 0));
                                Vector away =
                                        enemy.getLocation()
                                                .toVector()
                                                .subtract(caster.getLocation().toVector())
                                                .setY(0);
                                if (away.lengthSquared() < 1.0e-6) away = new Vector(0, 0, 1);
                                enemy.setVelocity(away.normalize().multiply(.85).setY(.35));
                            }
                        });
            }
            case 3 -> {
                caster.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 100, 1));
                caster.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 100, 1));
                refillItem(caster, Material.ENDER_PEARL, 2, 2);
                caster.getWorld()
                        .playSound(caster.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, .9f, 1.4f);
            }
            case 2 -> {
                Player victim =
                        PartyTargeting.nearestVisible(caster, opponents, GAMBLER_CURSE_RANGE);
                if (victim != null) {
                    victim.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 80, 0));
                    victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 1));
                    victim.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 80, 0));
                    victim.getWorld()
                            .spawnParticle(
                                    Particle.WITCH,
                                    victim.getLocation().add(0, 1, 0),
                                    16,
                                    .4,
                                    .5,
                                    .4,
                                    .05);
                } else {
                    caster.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 80, 0));
                    caster.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 80, 0));
                }
                caster.getWorld()
                        .playSound(caster.getLocation(), Sound.ENTITY_WITCH_THROW, 1.0f, 1.0f);
            }
            default -> {
                caster.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 40, 0));
                caster.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 80, 0));
                caster.setVelocity(new Vector(0, .72, 0));
                caster.getWorld()
                        .playSound(caster.getLocation(), Sound.ENTITY_VILLAGER_NO, 1.0f, 1.1f);
            }
        }
        caster.sendActionBar(
                I18n.tr("party.duels.pvp.dice." + roll)
                        .color(roll == 1 ? NamedTextColor.RED : NamedTextColor.GOLD));
        return roll == 1 ? PvpClass.GAMBLER.cooldown / 2 : PvpClass.GAMBLER.cooldown;
    }

    void runAbilityDamage(UUID caster, Runnable action) {
        abilityDamage.add(caster);
        try {
            action.run();
        } finally {
            abilityDamage.remove(caster);
        }
    }

    void runCounterDamage(UUID caster, Runnable action) {
        counterDamage.add(caster);
        abilityDamage.add(caster);
        try {
            action.run();
        } finally {
            abilityDamage.remove(caster);
            counterDamage.remove(caster);
        }
    }

    boolean isAbilityDamage(UUID caster) {
        return abilityDamage.contains(caster);
    }

    boolean isCounterDamage(UUID caster) {
        return counterDamage.contains(caster);
    }

    private void trackTask(UUID owner, BukkitTask task) {
        playerTasks.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(task);
    }

    private static void refillItem(Player player, Material material, int amount, int cap) {
        int owned = 0;
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == material) owned += stack.getAmount();
        }
        int added = PvpPotion.refillAmount(owned, amount, cap);
        if (added > 0) player.getInventory().addItem(new ItemStack(material, added));
    }

    void forget(UUID id) {
        specialists.forget(id);
        history.remove(id);
        witherReady.remove(id);
        hookReady.remove(id);
        vampireLeechReady.remove(id);
        vampireExecuteReady.remove(id);
        spiderVenomReady.remove(id);
        pearlGraceUntil.remove(id);
        samuraiCombos.remove(id);
        parryUntil.remove(id);
        druidBarkReady.remove(id);
        gamblerPassiveReady.remove(id);
        List<BukkitTask> tasks = playerTasks.remove(id);
        if (tasks != null) tasks.forEach(BukkitTask::cancel);
    }

    void clear() {
        specialists.clear();
        history.clear();
        witherReady.clear();
        hookReady.clear();
        vampireLeechReady.clear();
        vampireExecuteReady.clear();
        spiderVenomReady.clear();
        pearlGraceUntil.clear();
        samuraiCombos.clear();
        parryUntil.clear();
        druidBarkReady.clear();
        gamblerPassiveReady.clear();
        for (List<BukkitTask> tasks : playerTasks.values()) tasks.forEach(BukkitTask::cancel);
        playerTasks.clear();
        webTasks.forEach(BukkitTask::cancel);
        webTasks.clear();
        abilityDamage.clear();
        counterDamage.clear();
    }
}
