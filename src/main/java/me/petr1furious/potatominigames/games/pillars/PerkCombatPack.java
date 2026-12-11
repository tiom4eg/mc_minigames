package me.petr1furious.potatominigames.games.pillars;

import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Bat;
import org.bukkit.entity.Bee;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Goat;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.Snowman;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/** Match-local combat perks driven by the owning perk ticker. */
final class PerkCombatPack implements Listener, AutoCloseable {
    private static final class Boomerang {
        final UUID owner;
        final ItemDisplay display;
        final Vector dir;
        Location pos;
        double traveled;
        boolean returning;
        final Set<UUID> hit = new HashSet<>();
        final long until;

        Boomerang(UUID owner, ItemDisplay display, Vector dir, Location pos, long until) {
            this.owner = owner;
            this.display = display;
            this.dir = dir;
            this.pos = pos;
            this.until = until;
        }
    }

    private record MagnetZone(UUID owner, Location at, long until) {}

    private record FlashFuse(Location at, long when) {}

    private record RamGoat(
            Goat goat, UUID owner, long born, long until, Map<UUID, Long> cooldowns) {}

    private record TrackedBee(Bee bee, UUID owner, long until) {}

    private record Turret(Snowman snowman, UUID owner, long until) {}

    private record BatSwarm(UUID owner, UUID target, List<Bat> bats, long born, long until) {}

    private final PillarsPerks perks;
    private final Plugin plugin;
    private final World world;
    private final Supplier<List<Player>> players;
    private final PerkTerrain terrain;

    private final Map<UUID, Long> boomerangCooldowns = new HashMap<>();
    private final List<Boomerang> boomerangs = new ArrayList<>();
    private final Map<UUID, Long> mirrorShields = new HashMap<>();
    private final List<MagnetZone> magnets = new ArrayList<>();
    private final Set<UUID> flashBalls = new HashSet<>();
    private final List<FlashFuse> flashFuses = new ArrayList<>();
    private final List<RamGoat> goats = new ArrayList<>();
    private final Map<UUID, UUID> hiveBalls = new HashMap<>();
    private final List<TrackedBee> bees = new ArrayList<>();
    private final List<Turret> turrets = new ArrayList<>();
    private final List<BatSwarm> swarms = new ArrayList<>();
    private final Set<UUID> trackedMobs = new HashSet<>();

    private long tick;
    private boolean closed;

    PerkCombatPack(
            PillarsPerks perks,
            Plugin plugin,
            World world,
            Supplier<List<Player>> players,
            PerkTerrain terrain) {
        this.perks = perks;
        this.plugin = plugin;
        this.world = world;
        this.players = players;
        this.terrain = terrain;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    boolean use(Player p, PerkType type, PlayerInteractEvent e) {
        if (closed) return false;
        return switch (type) {
            case WIND_FAN -> windFan(p);
            case BOOMERANG -> boomerang(p);
            case MIRROR_SHIELD -> mirrorShield(p);
            case MAGNET -> magnet(p);
            case FLASHBANG -> flashbang(p);
            case WATER_JET -> waterJet(p);
            case RAM_GOAT -> ramGoat(p);
            case BEEHIVE -> beehive(p);
            case SNOW_TURRET -> snowTurret(p);
            case BAT_SWARM -> batSwarm(p);
            default -> false;
        };
    }

    private boolean windFan(Player p) {
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        for (Player other : players.get()) {
            if (other.equals(p) || !perks.active(other) || perks.invulnerable(other)) continue;
            Vector toTarget =
                    other.getLocation().add(0, 1.0, 0).toVector().subtract(eye.toVector());
            double lenSq = toTarget.lengthSquared();
            if (lenSq > 49.0 || (lenSq > 1e-6 && dir.dot(toTarget.normalize()) <= 0.45)) continue;
            other.damage(1.0, p);
            other.leaveVehicle();
            other.setVelocity(dir.clone().multiply(1.25).setY(0.45));
        }
        for (Entity entity : world.getNearbyEntities(eye, 7.0, 7.0, 7.0)) {
            if (!(entity instanceof Projectile proj) || !proj.isValid()) continue;
            Vector toProj = proj.getLocation().toVector().subtract(eye.toVector());
            double lenSq = toProj.lengthSquared();
            if (lenSq > 49.0 || (lenSq > 1e-6 && dir.dot(toProj.normalize()) <= 0.45)) continue;
            double speed = Math.max(1.0, proj.getVelocity().length());
            proj.setVelocity(dir.clone().multiply(speed));
            proj.setShooter(p);
        }
        for (double d = 1.0; d <= 7.0; d += 1.0) {
            double spread = 0.35 * (d / 7.0);
            world.spawnParticle(
                    Particle.CLOUD,
                    eye.clone().add(dir.clone().multiply(d)),
                    3,
                    spread,
                    spread,
                    spread,
                    0.03);
        }
        world.playSound(eye, Sound.ENTITY_BREEZE_WIND_BURST, 1.0f, 1.0f);
        return true;
    }

    private boolean boomerang(Player p) {
        long cdUntil = boomerangCooldowns.getOrDefault(p.getUniqueId(), 0L);
        if (tick < cdUntil) {
            PillarsPerks.message(p, "perk_cooldown", Math.max(1L, (cdUntil - tick + 19) / 20));
            return false;
        }
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        ItemDisplay display =
                world.spawn(
                        eye,
                        ItemDisplay.class,
                        d -> {
                            d.setItemStack(new ItemStack(Material.BONE));
                            d.setPersistent(false);
                        });
        if (!display.isValid()) return false;
        boomerangCooldowns.put(p.getUniqueId(), tick + 120);
        boomerangs.add(new Boomerang(p.getUniqueId(), display, dir, eye.clone(), tick + 100));
        world.playSound(eye, Sound.ENTITY_ARROW_SHOOT, 1.0f, 1.2f);
        return true;
    }

    private boolean mirrorShield(Player p) {
        mirrorShields.put(p.getUniqueId(), tick + 60);
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1, false, true));
        world.playSound(p.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1.0f, 1.1f);
        return true;
    }

    private boolean magnet(Player p) {
        RayTraceResult ray = p.rayTraceBlocks(16, FluidCollisionMode.NEVER);
        Location at =
                ray != null
                        ? ray.getHitPosition().toLocation(world)
                        : p.getEyeLocation()
                                .add(p.getEyeLocation().getDirection().normalize().multiply(8.0));
        magnets.add(new MagnetZone(p.getUniqueId(), at, tick + 120));
        world.playSound(at, Sound.BLOCK_BEACON_AMBIENT, 1.0f, 1.2f);
        return true;
    }

    private boolean flashbang(Player p) {
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        Snowball ball =
                world.spawn(
                        eye.clone().add(dir.clone().multiply(0.8)),
                        Snowball.class,
                        b -> {
                            b.setShooter(p);
                            b.setItem(new ItemStack(Material.GLOWSTONE_DUST));
                            b.setVelocity(dir.clone().multiply(1.3));
                        });
        if (!ball.isValid()) return false;
        flashBalls.add(ball.getUniqueId());
        perks.track(ball, p, 120);
        world.playSound(eye, Sound.ENTITY_SNOWBALL_THROW, 1.0f, 1.0f);
        return true;
    }

    private boolean waterJet(Player p) {
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        Set<UUID> hitPlayers = new HashSet<>();
        for (double d = 0.6; d <= 12.0; d += 0.6) {
            Location point = eye.clone().add(dir.clone().multiply(d));
            world.spawnParticle(Particle.SPLASH, point, 4, 0.15, 0.15, 0.15, 0.05);
            for (Player other : players.get()) {
                if (other.equals(p)
                        || !perks.active(other)
                        || hitPlayers.contains(other.getUniqueId())) continue;
                if (other.getLocation().add(0, 1.0, 0).distanceSquared(point) <= 1.2 * 1.2) {
                    hitPlayers.add(other.getUniqueId());
                    other.setFireTicks(0);
                    if (!perks.invulnerable(other)) {
                        other.leaveVehicle();
                        other.setVelocity(dir.clone().multiply(0.65).setY(0.25));
                    }
                    world.playSound(point, Sound.ENTITY_GENERIC_SPLASH, 1.0f, 1.1f);
                }
            }
            Block b = point.getBlock();
            if (isFragile(b.getType())) {
                if (!terrain.locked(b, tick)) {
                    b.setType(Material.AIR, false);
                    terrain.changed(b);
                }
            } else if (!b.isPassable()) {
                break;
            }
        }
        world.playSound(eye, Sound.ENTITY_GENERIC_SPLASH, 0.9f, 1.2f);
        return true;
    }

    private static boolean isFragile(Material m) {
        return m == Material.TORCH
                || m == Material.WALL_TORCH
                || m == Material.SCAFFOLDING
                || m == Material.COBWEB
                || m == Material.SNOW
                || m.name().endsWith("_CARPET")
                || m.name().endsWith("FLOWER");
    }

    private boolean ramGoat(Player p) {
        Goat goat =
                world.spawn(
                        p.getLocation(),
                        Goat.class,
                        g -> {
                            g.setScreaming(true);
                            g.setPersistent(false);
                            g.setRemoveWhenFarAway(false);
                            AttributeInstance maxHp = g.getAttribute(Attribute.MAX_HEALTH);
                            if (maxHp != null) maxHp.setBaseValue(10.0);
                            g.setHealth(10.0);
                        });
        if (!goat.isValid()) return false;
        trackedMobs.add(goat.getUniqueId());
        goats.add(new RamGoat(goat, p.getUniqueId(), tick, tick + 360, new HashMap<>()));
        perks.track(goat, p, 360);
        return true;
    }

    private boolean beehive(Player p) {
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        Snowball ball =
                world.spawn(
                        eye.clone().add(dir.clone().multiply(0.8)),
                        Snowball.class,
                        b -> {
                            b.setShooter(p);
                            b.setItem(new ItemStack(Material.BEE_NEST));
                            b.setVelocity(dir.clone().multiply(1.25));
                        });
        if (!ball.isValid()) return false;
        hiveBalls.put(ball.getUniqueId(), p.getUniqueId());
        perks.track(ball, p, 120);
        world.playSound(eye, Sound.ENTITY_SNOWBALL_THROW, 1.0f, 0.9f);
        return true;
    }

    private boolean snowTurret(Player p) {
        Snowman turret =
                world.spawn(
                        p.getLocation(),
                        Snowman.class,
                        s -> {
                            s.setAI(false);
                            s.setSilent(true);
                            s.setPersistent(false);
                            s.setRemoveWhenFarAway(false);
                            AttributeInstance maxHp = s.getAttribute(Attribute.MAX_HEALTH);
                            if (maxHp != null) maxHp.setBaseValue(12.0);
                            s.setHealth(12.0);
                        });
        if (!turret.isValid()) return false;
        trackedMobs.add(turret.getUniqueId());
        turrets.add(new Turret(turret, p.getUniqueId(), tick + 400));
        perks.track(turret, p, 400);
        return true;
    }

    private boolean batSwarm(Player p) {
        Player target = perks.rayTarget(p, 28);
        if (target == null) {
            PillarsPerks.message(p, "opponent_target");
            return false;
        }
        Location center = target.getEyeLocation();
        List<Bat> bats = new ArrayList<>(10);
        for (int i = 0; i < 10; i++) {
            double angle = i * (2.0 * Math.PI / 10.0);
            Location at = center.clone().add(Math.cos(angle) * 1.1, 0, Math.sin(angle) * 1.1);
            Bat bat =
                    world.spawn(
                            at,
                            Bat.class,
                            b -> {
                                b.setInvulnerable(true);
                                b.setSilent(false);
                                b.setAwake(true);
                                b.setPersistent(false);
                                b.setRemoveWhenFarAway(false);
                            });
            if (bat.isValid()) {
                trackedMobs.add(bat.getUniqueId());
                bats.add(bat);
            }
        }
        swarms.add(new BatSwarm(p.getUniqueId(), target.getUniqueId(), bats, tick, tick + 100));
        return true;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamageByEntity(EntityDamageByEntityEvent e) {
        if (closed || !(e.getEntity() instanceof Player p) || !perks.active(p)) return;
        if (mirrorShields.getOrDefault(p.getUniqueId(), 0L) <= tick) return;
        Entity damager = e.getDamager();
        Vector toSource =
                damager instanceof Projectile proj && proj.getVelocity().lengthSquared() > 1e-6
                        ? proj.getVelocity().clone().multiply(-1)
                        : damager.getLocation().toVector().subtract(p.getEyeLocation().toVector());
        Vector facing = p.getEyeLocation().getDirection().setY(0);
        Vector horizSource = toSource.clone().setY(0);
        if (facing.lengthSquared() < 1e-6 || horizSource.lengthSquared() < 1e-6) return;
        if (facing.normalize().dot(horizSource.normalize()) <= 0.1) return;
        if (damager instanceof Projectile proj) {
            e.setCancelled(true);
            proj.setVelocity(proj.getVelocity().multiply(-1.2));
            proj.setShooter(p);
            world.playSound(p.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1.0f, 1.0f);
        } else if (damager instanceof Player attacker && !attacker.equals(p)) {
            e.setCancelled(true);
            attacker.leaveVehicle();
            attacker.setVelocity(horizSource.normalize().multiply(0.9).setY(0.35));
            world.playSound(p.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1.0f, 1.0f);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onProjectileHit(ProjectileHitEvent e) {
        if (closed) return;
        UUID id = e.getEntity().getUniqueId();
        if (flashBalls.remove(id)) {
            flashFuses.add(new FlashFuse(e.getEntity().getLocation().clone(), tick + 24));
        }
        UUID hiveOwnerId = hiveBalls.remove(id);
        if (hiveOwnerId != null) {
            Player owner = Bukkit.getPlayer(hiveOwnerId);
            if (owner == null || !perks.alive(owner)) return;
            Location impact = e.getEntity().getLocation();
            Player initialTarget = nearestEnemy(impact, hiveOwnerId, 24.0);
            for (int i = 0; i < 4; i++) {
                Bee bee =
                        world.spawn(
                                impact,
                                Bee.class,
                                b -> {
                                    b.setAnger(300);
                                    b.setPersistent(false);
                                    b.setRemoveWhenFarAway(false);
                                });
                if (bee.isValid()) {
                    trackedMobs.add(bee.getUniqueId());
                    if (initialTarget != null) bee.setTarget(initialTarget);
                    bees.add(new TrackedBee(bee, hiveOwnerId, tick + 300));
                    perks.track(bee, owner, 300);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onEntityTarget(EntityTargetLivingEntityEvent e) {
        if (closed) return;
        UUID beeId = e.getEntity().getUniqueId();
        for (TrackedBee tracked : bees) {
            if (!tracked.bee().getUniqueId().equals(beeId)) continue;
            if (!(e.getTarget() instanceof Player target)
                    || target.getUniqueId().equals(tracked.owner())
                    || !perks.active(target)) {
                e.setCancelled(true);
            }
            return;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onEntityDeath(EntityDeathEvent e) {
        if (trackedMobs.remove(e.getEntity().getUniqueId())) {
            e.getDrops().clear();
            e.setDroppedExp(0);
        }
    }

    void tick(long now) {
        if (closed) return;
        tick = now;
        if (perks.paused()) return;
        tickBoomerangs();
        tickMirrorShields();
        tickMagnets();
        tickFlashes();
        tickGoats();
        tickBees();
        tickTurrets();
        tickSwarms();
    }

    private void tickBoomerangs() {
        for (Iterator<Boomerang> it = boomerangs.iterator(); it.hasNext(); ) {
            Boomerang b = it.next();
            Player owner = Bukkit.getPlayer(b.owner);
            if (!b.display.isValid() || owner == null || !perks.alive(owner) || tick >= b.until) {
                b.display.remove();
                it.remove();
                continue;
            }
            if (!b.returning) {
                Location next = b.pos.clone().add(b.dir.clone().multiply(1.1));
                b.traveled += 1.1;
                if (b.traveled >= 16.0 || next.getBlock().getType().isSolid()) {
                    b.returning = true;
                } else {
                    b.pos = next;
                }
            }
            if (b.returning) {
                Vector toOwner = owner.getEyeLocation().toVector().subtract(b.pos.toVector());
                if (toOwner.lengthSquared() <= 1.5 * 1.5) {
                    b.display.remove();
                    it.remove();
                    continue;
                }
                b.pos.add(toOwner.normalize().multiply(1.1));
            }
            Location visual = b.pos.clone();
            visual.setYaw((visual.getYaw() + 45.0f) % 360.0f);
            b.display.teleport(visual);
            world.spawnParticle(Particle.CRIT, b.pos, 1, 0, 0, 0, 0);
            for (Player other : players.get()) {
                if (other.getUniqueId().equals(b.owner)
                        || !perks.active(other)
                        || b.hit.contains(other.getUniqueId())) continue;
                double distSq =
                        Math.min(
                                other.getLocation().distanceSquared(b.pos),
                                other.getEyeLocation().distanceSquared(b.pos));
                if (distSq <= 1.2 * 1.2) {
                    b.hit.add(other.getUniqueId());
                    if (!perks.invulnerable(other)) {
                        other.damage(5.0, owner);
                        Vector kb =
                                (b.returning
                                                ? owner.getEyeLocation()
                                                        .toVector()
                                                        .subtract(b.pos.toVector())
                                                : b.dir.clone())
                                        .setY(0);
                        if (kb.lengthSquared() > 1e-6) kb.normalize().multiply(0.45);
                        other.setVelocity(kb.setY(0.25));
                    }
                }
            }
            for (Entity entity : world.getNearbyEntities(b.pos, 2.0, 2.0, 2.0)) {
                if (entity instanceof Item item && item.isValid()) {
                    item.teleport(b.pos);
                    item.setVelocity(new Vector());
                }
            }
        }
    }

    private void tickMirrorShields() {
        for (Iterator<Map.Entry<UUID, Long>> it = mirrorShields.entrySet().iterator();
                it.hasNext(); ) {
            Map.Entry<UUID, Long> entry = it.next();
            Player p = Bukkit.getPlayer(entry.getKey());
            if (p == null || !perks.active(p) || tick >= entry.getValue()) {
                it.remove();
                continue;
            }
            if (tick % 4 == 0) {
                Vector forward = p.getEyeLocation().getDirection().setY(0);
                if (forward.lengthSquared() < 1e-6) forward = new Vector(0, 0, 1);
                double baseAngle = Math.atan2(forward.getZ(), forward.getX());
                Location base = p.getLocation().add(0, 1.1, 0);
                for (int i = -3; i <= 3; i++) {
                    double angle = baseAngle + i * (Math.PI / 12.0);
                    world.spawnParticle(
                            Particle.END_ROD,
                            base.clone().add(Math.cos(angle) * 1.1, 0, Math.sin(angle) * 1.1),
                            1,
                            0,
                            0,
                            0,
                            0);
                }
            }
        }
    }

    private void tickMagnets() {
        for (Iterator<MagnetZone> it = magnets.iterator(); it.hasNext(); ) {
            MagnetZone zone = it.next();
            if (tick >= zone.until()) {
                it.remove();
                continue;
            }
            if (tick % 2 != 0) continue;
            Location at = zone.at();
            for (int i = 0; i < 16; i++) {
                double angle = i * (Math.PI / 8.0);
                world.spawnParticle(
                        Particle.ELECTRIC_SPARK,
                        at.clone().add(Math.cos(angle) * 2.2, 0.2, Math.sin(angle) * 2.2),
                        1,
                        0,
                        0,
                        0,
                        0);
            }
            for (Player other : players.get()) {
                if (other.getUniqueId().equals(zone.owner())
                        || !perks.active(other)
                        || perks.invulnerable(other)) continue;
                Vector delta = at.toVector().subtract(other.getLocation().toVector());
                double lenSq = delta.lengthSquared();
                if (lenSq > 0.25 && lenSq <= 100.0) {
                    Vector next = other.getVelocity().add(delta.normalize().multiply(0.14));
                    if (next.lengthSquared() > 0.65 * 0.65) next.normalize().multiply(0.65);
                    other.setVelocity(next);
                }
            }
            for (Entity entity : world.getNearbyEntities(at, 10.0, 10.0, 10.0)) {
                if (!(entity instanceof Item item) || !item.isValid()) continue;
                Vector delta = at.toVector().subtract(item.getLocation().toVector());
                double lenSq = delta.lengthSquared();
                if (lenSq > 0.25 && lenSq <= 100.0) {
                    Vector next = item.getVelocity().add(delta.normalize().multiply(0.14));
                    if (next.lengthSquared() > 0.65 * 0.65) next.normalize().multiply(0.65);
                    item.setVelocity(next);
                }
            }
        }
    }

    private void tickFlashes() {
        for (Iterator<FlashFuse> it = flashFuses.iterator(); it.hasNext(); ) {
            FlashFuse fuse = it.next();
            if (tick < fuse.when()) {
                world.spawnParticle(Particle.END_ROD, fuse.at(), 1, 0.1, 0.1, 0.1, 0);
                if (tick % 6 == 0) {
                    world.playSound(fuse.at(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, 1.8f);
                }
                continue;
            }
            it.remove();
            world.spawnParticle(Particle.FIREWORK, fuse.at(), 30, 0.3, 0.3, 0.3, 0.12);
            world.playSound(fuse.at(), Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1.2f, 1.2f);
            for (Player other : players.get()) {
                if (!perks.active(other)) continue;
                Location eye = other.getEyeLocation();
                if (eye.distanceSquared(fuse.at()) > 100.0) continue;
                Vector toFlash = fuse.at().toVector().subtract(eye.toVector());
                if (toFlash.lengthSquared() < 1e-6
                        || eye.getDirection().normalize().dot(toFlash.normalize()) > 0.25) {
                    other.addPotionEffect(
                            new PotionEffect(PotionEffectType.BLINDNESS, 50, 0, false, true));
                    other.playSound(
                            other.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1.0f, 1.4f);
                }
            }
        }
    }

    private void tickGoats() {
        for (Iterator<RamGoat> it = goats.iterator(); it.hasNext(); ) {
            RamGoat ram = it.next();
            Goat goat = ram.goat();
            if (!goat.isValid() || tick >= ram.until()) {
                trackedMobs.remove(goat.getUniqueId());
                goat.remove();
                it.remove();
                continue;
            }
            if ((tick - ram.born()) % 80 == 0) {
                Player target = nearestEnemy(goat.getLocation(), ram.owner(), 18.0);
                if (target != null) {
                    Vector to =
                            target.getLocation().toVector().subtract(goat.getLocation().toVector());
                    if (to.lengthSquared() > 1e-6) {
                        goat.setVelocity(to.normalize().multiply(0.95).setY(0.35));
                        world.playSound(
                                goat.getLocation(),
                                Sound.ENTITY_GOAT_SCREAMING_RAM_IMPACT,
                                1.0f,
                                1.0f);
                    }
                }
            }
            if (tick % 4 == 0) {
                Player owner = Bukkit.getPlayer(ram.owner());
                Location loc = goat.getLocation();
                for (Player other : players.get()) {
                    if (other.getUniqueId().equals(ram.owner()) || !perks.active(other)) continue;
                    if (other.getLocation().distanceSquared(loc) > 1.5 * 1.5) continue;
                    if (ram.cooldowns().getOrDefault(other.getUniqueId(), 0L) > tick) continue;
                    ram.cooldowns().put(other.getUniqueId(), tick + 30);
                    if (perks.invulnerable(other)) continue;
                    Vector push = other.getLocation().toVector().subtract(loc.toVector()).setY(0);
                    if (push.lengthSquared() < 1e-6) push = loc.getDirection().setY(0);
                    if (push.lengthSquared() < 1e-6) push = new Vector(1, 0, 0);
                    other.leaveVehicle();
                    other.setVelocity(push.normalize().multiply(1.1).setY(0.4));
                    if (owner != null) other.damage(2.0, owner);
                    else other.damage(2.0);
                }
            }
        }
    }

    private void tickBees() {
        for (Iterator<TrackedBee> it = bees.iterator(); it.hasNext(); ) {
            TrackedBee tracked = it.next();
            Bee bee = tracked.bee();
            if (!bee.isValid() || tick >= tracked.until()) {
                trackedMobs.remove(bee.getUniqueId());
                bee.remove();
                it.remove();
                continue;
            }
            if (tick % 15 == 0) {
                bee.setAnger(300);
                bee.setTarget(nearestEnemy(bee.getLocation(), tracked.owner(), 32.0));
            }
        }
    }

    private void tickTurrets() {
        for (Iterator<Turret> it = turrets.iterator(); it.hasNext(); ) {
            Turret turret = it.next();
            Snowman snowman = turret.snowman();
            if (!snowman.isValid() || tick >= turret.until()) {
                trackedMobs.remove(snowman.getUniqueId());
                snowman.remove();
                it.remove();
                continue;
            }
            if (tick % 12 != 0) continue;
            Player target =
                    players.get().stream()
                            .filter(
                                    other ->
                                            !other.getUniqueId().equals(turret.owner())
                                                    && perks.active(other)
                                                    && other.getLocation()
                                                                    .distanceSquared(
                                                                            snowman.getLocation())
                                                            <= 18.0 * 18.0
                                                    && snowman.hasLineOfSight(other))
                            .min(
                                    Comparator.comparingDouble(
                                            other ->
                                                    other.getLocation()
                                                            .distanceSquared(
                                                                    snowman.getLocation())))
                            .orElse(null);
            if (target == null) continue;
            Location from = snowman.getEyeLocation();
            Vector to = target.getEyeLocation().toVector().subtract(from.toVector());
            if (to.lengthSquared() < 1e-6) continue;
            Vector dir = to.normalize();
            Player owner = Bukkit.getPlayer(turret.owner());
            Snowball ball =
                    world.spawn(
                            from.clone().add(dir.clone().multiply(0.6)),
                            Snowball.class,
                            b -> {
                                b.setShooter(owner != null ? owner : snowman);
                                b.setVelocity(dir.multiply(1.35));
                            });
            if (ball.isValid() && owner != null) perks.track(ball, owner, 60);
        }
    }

    private void tickSwarms() {
        for (Iterator<BatSwarm> it = swarms.iterator(); it.hasNext(); ) {
            BatSwarm swarm = it.next();
            Player target = Bukkit.getPlayer(swarm.target());
            if (target == null || !perks.active(target) || tick >= swarm.until()) {
                removeBats(swarm.bats());
                it.remove();
                continue;
            }
            Location eye = target.getEyeLocation();
            long elapsed = tick - swarm.born();
            int count = swarm.bats().size();
            for (int i = 0; i < count; i++) {
                Bat bat = swarm.bats().get(i);
                if (!bat.isValid()) continue;
                double angle = elapsed * 0.35 + i * (2.0 * Math.PI / count);
                double height = Math.sin(elapsed * 0.25 + i * 1.1) * 0.45;
                Location orbit =
                        eye.clone().add(Math.cos(angle) * 1.1, height, Math.sin(angle) * 1.1);
                orbit.setYaw((float) Math.toDegrees(Math.atan2(-Math.sin(angle), Math.cos(angle))));
                bat.teleport(orbit);
            }
        }
    }

    private Player nearestEnemy(Location from, UUID owner, double range) {
        double maxSq = range * range;
        return players.get().stream()
                .filter(
                        other ->
                                !other.getUniqueId().equals(owner)
                                        && perks.active(other)
                                        && other.getLocation().distanceSquared(from) <= maxSq)
                .min(Comparator.comparingDouble(other -> other.getLocation().distanceSquared(from)))
                .orElse(null);
    }

    private void removeBats(List<Bat> bats) {
        for (Bat bat : bats) {
            trackedMobs.remove(bat.getUniqueId());
            bat.remove();
        }
    }

    void playerGone(Player p) {
        UUID id = p.getUniqueId();
        boomerangCooldowns.remove(id);
        mirrorShields.remove(id);
        for (Iterator<Boomerang> it = boomerangs.iterator(); it.hasNext(); ) {
            Boomerang b = it.next();
            if (b.owner.equals(id)) {
                b.display.remove();
                it.remove();
            }
        }
        magnets.removeIf(m -> m.owner().equals(id));
        hiveBalls.values().removeIf(owner -> owner.equals(id));
        for (Iterator<RamGoat> it = goats.iterator(); it.hasNext(); ) {
            RamGoat ram = it.next();
            if (ram.owner().equals(id)) {
                trackedMobs.remove(ram.goat().getUniqueId());
                ram.goat().remove();
                it.remove();
            }
        }
        for (Iterator<TrackedBee> it = bees.iterator(); it.hasNext(); ) {
            TrackedBee tracked = it.next();
            if (tracked.owner().equals(id)) {
                trackedMobs.remove(tracked.bee().getUniqueId());
                tracked.bee().remove();
                it.remove();
            }
        }
        for (Iterator<Turret> it = turrets.iterator(); it.hasNext(); ) {
            Turret turret = it.next();
            if (turret.owner().equals(id)) {
                trackedMobs.remove(turret.snowman().getUniqueId());
                turret.snowman().remove();
                it.remove();
            }
        }
        for (Iterator<BatSwarm> it = swarms.iterator(); it.hasNext(); ) {
            BatSwarm swarm = it.next();
            if (swarm.owner().equals(id) || swarm.target().equals(id)) {
                removeBats(swarm.bats());
                it.remove();
            }
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        HandlerList.unregisterAll(this);
        for (Boomerang b : boomerangs) b.display.remove();
        for (RamGoat ram : goats) ram.goat().remove();
        for (TrackedBee tracked : bees) tracked.bee().remove();
        for (Turret turret : turrets) turret.snowman().remove();
        for (BatSwarm swarm : swarms) removeBats(swarm.bats());
        boomerangs.clear();
        boomerangCooldowns.clear();
        mirrorShields.clear();
        magnets.clear();
        flashBalls.clear();
        flashFuses.clear();
        goats.clear();
        hiveBalls.clear();
        bees.clear();
        turrets.clear();
        swarms.clear();
        trackedMobs.clear();
    }
}
