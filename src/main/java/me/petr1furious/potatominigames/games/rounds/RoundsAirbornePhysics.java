package me.petr1furious.potatominigames.games.rounds;

import me.petr1furious.potatominigames.i18n.I18n;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.attribute.AttributeModifier.Operation;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.SpectralArrow;
import org.bukkit.entity.Trident;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Handles all 12 Airborne ({@code AIR_*}) cards, all 12 Physics/Terrain ({@code PHY_*}) cards, and
 * Paper attribute synchronization for ROUNDS.
 */
final class RoundsAirbornePhysics {
    static final NamespacedKey KEY_MULTISHOT_SIDE =
            new NamespacedKey("potatominigames", "multishot_side");
    static final NamespacedKey KEY_RICOCHET_LEFT =
            new NamespacedKey("potatominigames", "ricochet_left");
    static final NamespacedKey KEY_BOUNCES = new NamespacedKey("potatominigames", "bounces");

    private static final NamespacedKey KEY_MAX_HEALTH = attrKey("max_health");
    private static final NamespacedKey KEY_SCALE = attrKey("scale");
    private static final NamespacedKey KEY_SPEED = attrKey("speed");
    private static final NamespacedKey KEY_GRAVITY = attrKey("gravity");
    private static final NamespacedKey KEY_JUMP = attrKey("jump");
    private static final NamespacedKey KEY_SAFE_FALL = attrKey("safe_fall");
    private static final NamespacedKey KEY_REACH = attrKey("reach");
    private static final NamespacedKey KEY_KB_RESIST = attrKey("kb_resist");

    private static final int[][] CARDINALS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final Particle.DustOptions MINE_SPARK =
            new Particle.DustOptions(Color.RED, 0.8f);

    private final RoundsCombatContext ctx;
    private final Map<UUID, Long> lastLavaRegenMs = new HashMap<>();
    private final Map<UUID, Double> peakFall = new HashMap<>();
    private long lastMineParticleMs;

    RoundsAirbornePhysics(RoundsCombatContext ctx) {
        this.ctx = Objects.requireNonNull(ctx, "ctx");
    }

    private static NamespacedKey attrKey(String suffix) {
        return new NamespacedKey("potatominigames", "rounds_attr_" + suffix);
    }

    /** Recomputes and applies all ROUNDS card and mutator attributes on {@code player}. */
    void refreshAttributes(Player player) {
        if (player == null) return;
        clearAttributeModifiers(player);

        UUID id = player.getUniqueId();
        RoundsDraftEngine.PlayerDeck deck = ctx.deck(id);
        RoundsFighterState state = ctx.state(id);
        RoundsMutator mutator = ctx.activeMutator();

        double bonusHp = 0.0;
        if (ctx.hasCard(id, RoundsCard.PHY_GOLIATH)) bonusHp += 4.0;
        if (ctx.hasCard(id, RoundsCard.PHY_TINY_BUG)) bonusHp -= 4.0;
        if (ctx.hasCard(id, RoundsCard.PHY_HEAVY_CURSE)) bonusHp += 4.0;
        if (ctx.hasCard(id, RoundsCard.BLD_MARTYR_BOMB)) bonusHp += 2.0;
        if (ctx.hasPlagiarismFallback(id)) bonusHp += 2.0;
        if (ctx.hasCard(id, RoundsCard.META_CURSE_COLLECTOR) && deck != null) {
            int cursed = deck.cursedCount();
            if (state != null && state.mirroredCard != null && state.mirroredCard.isCursed()) {
                cursed++;
            }
            if (state != null
                    && state.plagiarizedCard != null
                    && state.plagiarizedCard.isCursed()) {
                cursed++;
            }
            bonusHp += cursed * 3.0;
        }
        if (ctx.hasCard(id, RoundsCard.META_PACK_RAT) && deck != null) {
            bonusHp += deck.totalCardCount() / 3;
        }
        if (mutator == RoundsMutator.GIANT_BRAWL) bonusHp += 4.0;

        double effectiveMaxHp =
                RoundsBalance.computeEffectiveMaxHp(
                        bonusHp, ctx.hasCard(id, RoundsCard.BLD_GLASS_CANNON));
        AttributeInstance maxHpAttr = player.getAttribute(Attribute.MAX_HEALTH);
        if (maxHpAttr != null) {
            double delta = effectiveMaxHp - maxHpAttr.getBaseValue();
            if (Math.abs(delta) > 1e-6) {
                addModifier(
                        player, Attribute.MAX_HEALTH, KEY_MAX_HEALTH, delta, Operation.ADD_NUMBER);
            }
            double newMax = maxHpAttr.getValue();
            if (!player.isDead() && player.getHealth() > newMax) {
                player.setHealth(Math.max(1.0, newMax));
            }
        }

        double scale = 1.0;
        if (ctx.hasCard(id, RoundsCard.PHY_TINY_BUG)) scale -= 0.25;
        if (ctx.hasCard(id, RoundsCard.PHY_GOLIATH)) scale += 0.35;
        if (state != null && state.vampFeastStacks > 0) scale += state.vampFeastStacks * 0.10;
        if (mutator == RoundsMutator.GIANT_BRAWL) scale += 0.20;
        scale = RoundsBalance.clampScale(scale);
        AttributeInstance scaleAttr = player.getAttribute(Attribute.SCALE);
        if (scaleAttr != null) {
            double delta = scale - scaleAttr.getBaseValue();
            if (Math.abs(delta) > 1e-6) {
                addModifier(player, Attribute.SCALE, KEY_SCALE, delta, Operation.ADD_NUMBER);
            }
        }

        double speedMod = 0.0;
        if (ctx.hasCard(id, RoundsCard.PHY_TINY_BUG)) speedMod += 0.12;
        if (ctx.hasCard(id, RoundsCard.PHY_GOLIATH)) speedMod -= 0.15;
        if (ctx.hasCard(id, RoundsCard.PHY_HEAVY_CURSE)) speedMod -= 0.20;
        if (ctx.hasCard(id, RoundsCard.EL_FROST_CURSE)) speedMod -= 0.20;
        if (ctx.hasCard(id, RoundsCard.BLD_BLOOD_PACT)) speedMod += 0.15;
        int adrenStacks = ctx.effectiveStacks(id, RoundsCard.BLD_ADRENALINE);
        if (adrenStacks > 0) {
            double maxHpNow = maxHpAttr != null ? maxHpAttr.getValue() : effectiveMaxHp;
            double missingHearts = Math.max(0.0, (maxHpNow - player.getHealth()) / 2.0);
            double perHeart = adrenStacks >= 2 ? 0.07 : 0.05;
            double cap = adrenStacks >= 2 ? 0.35 : 0.30;
            speedMod += Math.min(cap, missingHearts * perHeart);
        }
        speedMod = RoundsBalance.clampSpeedMod(speedMod);
        if (Math.abs(speedMod) > 1e-6) {
            addModifier(
                    player, Attribute.MOVEMENT_SPEED, KEY_SPEED, speedMod, Operation.ADD_SCALAR);
        }

        double gravMod = 0.0;
        if (ctx.hasCard(id, RoundsCard.AIR_LOW_GRAV)) gravMod -= 0.30;
        if (mutator == RoundsMutator.LOW_GRAVITY) gravMod -= 0.25;
        gravMod = Math.max(-0.50, gravMod);
        if (Math.abs(gravMod) > 1e-6) {
            addModifier(player, Attribute.GRAVITY, KEY_GRAVITY, gravMod, Operation.ADD_SCALAR);
        }

        double jumpMod = 0.0;
        if (ctx.hasCard(id, RoundsCard.AIR_LOW_GRAV)) jumpMod += 0.25;
        if (ctx.hasCard(id, RoundsCard.PHY_HEAVY_CURSE)) jumpMod -= 0.18;
        if (Math.abs(jumpMod) > 1e-6) {
            addModifier(player, Attribute.JUMP_STRENGTH, KEY_JUMP, jumpMod, Operation.ADD_SCALAR);
        }

        double safeFall = 0.0;
        if (ctx.hasCard(id, RoundsCard.AIR_LOW_GRAV)) safeFall += 6.0;
        if (Math.abs(safeFall) > 1e-6) {
            addModifier(
                    player,
                    Attribute.SAFE_FALL_DISTANCE,
                    KEY_SAFE_FALL,
                    safeFall,
                    Operation.ADD_NUMBER);
        }

        double reach = 0.0;
        if (ctx.hasCard(id, RoundsCard.PHY_GOLIATH)) reach += 0.30;
        if (Math.abs(reach) > 1e-6) {
            addModifier(
                    player,
                    Attribute.ENTITY_INTERACTION_RANGE,
                    KEY_REACH,
                    reach,
                    Operation.ADD_NUMBER);
        }

        double kbResist = 0.0;
        if (ctx.hasCard(id, RoundsCard.PHY_GOLIATH)) kbResist += 0.25;
        if (ctx.hasCard(id, RoundsCard.PHY_HEAVY_CURSE)) kbResist += 0.60;
        if (ctx.hasCard(id, RoundsCard.POS_CRAB_STANCE) && player.isSneaking()) kbResist += 0.50;
        kbResist = Math.min(0.85, kbResist);
        if (Math.abs(kbResist) > 1e-6) {
            addModifier(
                    player,
                    Attribute.KNOCKBACK_RESISTANCE,
                    KEY_KB_RESIST,
                    kbResist,
                    Operation.ADD_NUMBER);
        }
    }

    /** Removes all ROUNDS attribute modifiers and resets air-jump flight permission. */
    void clearAttributes(Player player) {
        if (player == null) return;
        clearAttributeModifiers(player);
        AttributeInstance maxHpAttr = player.getAttribute(Attribute.MAX_HEALTH);
        if (maxHpAttr != null && !player.isDead()) {
            double maxHp = maxHpAttr.getValue();
            if (player.getHealth() > maxHp) {
                player.setHealth(Math.max(1.0, maxHp));
            }
        }
        if (player.getGameMode() != GameMode.CREATIVE
                && player.getGameMode() != GameMode.SPECTATOR) {
            if (player.isFlying()) player.setFlying(false);
            if (player.getAllowFlight()) player.setAllowFlight(false);
        }
        lastLavaRegenMs.remove(player.getUniqueId());
        peakFall.remove(player.getUniqueId());
    }

    /** Clears per-round airborne and physics state. */
    void clearRound() {
        lastLavaRegenMs.clear();
        peakFall.clear();
        lastMineParticleMs = 0L;
    }

    /**
     * Runs every 2 ticks (100ms) per active fighter for airborne, lava, wall slam, mines, and
     * breaker.
     */
    void tickPlayer(Player p, long nowMs) {
        if (p == null || !ctx.isFighting(p)) return;
        UUID id = p.getUniqueId();
        RoundsFighterState state = ctx.state(id);
        if (state == null) return;

        RoundsArena arena = ctx.arena();
        double height = arena.heightAboveGround(p.getLocation());
        boolean grounded = height < 0.25;
        boolean airborne = ctx.isAirborne(p);

        if (height >= 0.4) {
            double peak = peakFall.getOrDefault(id, 0.0);
            peakFall.put(id, Math.max(peak, p.getFallDistance()));
        } else if (grounded) {
            Double peak = peakFall.remove(id);
            if (peak != null && peak >= 3.5 && ctx.hasCard(id, RoundsCard.AIR_METEOR)) {
                triggerMeteorSlam(p, peak, nowMs);
            }
            state.airJumpsUsed = 0;
            state.hangTicks = 0;
        }

        if (p.getGameMode() != GameMode.CREATIVE && p.getGameMode() != GameMode.SPECTATOR) {
            int jumpStacks = ctx.effectiveStacks(id, RoundsCard.AIR_DOUBLE_JUMP);
            boolean canAirJump =
                    !grounded
                            && jumpStacks > 0
                            && !ctx.hasCard(id, RoundsCard.PHY_HEAVY_CURSE)
                            && state.airJumpsUsed < jumpStacks;
            if (p.getAllowFlight() != canAirJump) {
                p.setAllowFlight(canAirJump);
            }
            if (!canAirJump && p.isFlying()) {
                p.setFlying(false);
            }
        }

        if (ctx.hasCard(id, RoundsCard.POS_CRAB_STANCE) && p.isSneaking() != state.wasSneaking) {
            refreshAttributes(p);
        }

        if (airborne && ctx.hasCard(id, RoundsCard.AIR_HANG_TIME)) {
            state.hangTicks += 2;
            if (state.hangTicks >= 24) {
                state.hangTicks -= 24;
                if (state.skyCharges < 3) {
                    state.skyCharges++;
                    Location fx = p.getLocation().add(0.0, 1.0, 0.0);
                    p.getWorld()
                            .spawnParticle(
                                    Particle.ITEM,
                                    fx,
                                    5,
                                    0.25,
                                    0.2,
                                    0.25,
                                    0.04,
                                    new ItemStack(Material.FEATHER));
                    p.getWorld().playSound(fx, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.4f);
                }
            }
        }

        tickFloorIsLava(p, id, state, airborne, nowMs);
        tickGlideDash(p, id, state, airborne, nowMs);
        tickWallSlam(p, state, nowMs);
        tickMineWool(p, id, state, arena, nowMs);
        tickCoverBreaker(p, id, state, arena, nowMs);
    }

    /** Handles {@code AIR_DOUBLE_JUMP} flight toggle; returns {@code true} if jump was consumed. */
    boolean onToggleFlight(Player p) {
        if (p == null || !ctx.isFighting(p)) return false;
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        UUID id = p.getUniqueId();
        int stacks = ctx.effectiveStacks(id, RoundsCard.AIR_DOUBLE_JUMP);
        RoundsFighterState state = ctx.state(id);
        if (stacks <= 0
                || ctx.hasCard(id, RoundsCard.PHY_HEAVY_CURSE)
                || state == null
                || state.airJumpsUsed >= stacks) {
            p.setFlying(false);
            p.setAllowFlight(false);
            return false;
        }

        p.setFlying(false);
        state.airJumpsUsed++;
        if (state.airJumpsUsed >= stacks) {
            p.setAllowFlight(false);
        }
        Vector vel = p.getVelocity();
        p.setVelocity(new Vector(vel.getX(), 0.62, vel.getZ()));
        p.setFallDistance(0.0f);
        peakFall.remove(id);

        Location fx = p.getLocation().add(0.0, 0.1, 0.0);
        p.getWorld().spawnParticle(Particle.CLOUD, fx, 10, 0.25, 0.1, 0.25, 0.04);
        p.getWorld().playSound(fx, Sound.ENTITY_PHANTOM_FLAP, 0.8f, 1.3f);

        ctx.onMobilityTrigger(p);
        ctx.onConditionalProc(p, RoundsCard.AIR_DOUBLE_JUMP);
        return true;
    }

    /** Handles {@code AIR_METEOR} slam and {@code AIR_RECOIL_FLIGHT} fall damage reduction. */
    void onFallDamage(Player p, EntityDamageEvent event) {
        if (p == null || event == null || !ctx.isFighting(p)) return;
        UUID id = p.getUniqueId();

        if (ctx.hasCard(id, RoundsCard.AIR_METEOR)) {
            event.setCancelled(true);
            double fall = Math.max(p.getFallDistance(), peakFall.getOrDefault(id, 0.0));
            peakFall.remove(id);
            if (fall >= 3.5) {
                triggerMeteorSlam(p, fall, ctx.nowMs());
            }
            return;
        }

        if (ctx.hasCard(id, RoundsCard.AIR_RECOIL_FLIGHT)) {
            event.setDamage(event.getDamage() * 0.40);
        }
    }

    private void triggerMeteorSlam(Player p, double fallDistance, long nowMs) {
        UUID id = p.getUniqueId();
        RoundsFighterState state = ctx.state(id);
        if (fallDistance < 3.5 || state == null || !state.isReady(RoundsCard.AIR_METEOR, nowMs)) {
            return;
        }
        state.setCooldown(RoundsCard.AIR_METEOR, nowMs, 4_000L, ctx.playerCdr(id), false);
        double dmg = RoundsBalance.meteorDamage(fallDistance);
        Location center = p.getLocation();
        World world = p.getWorld();
        world.spawnParticle(Particle.EXPLOSION, center, 3, 1.0, 0.3, 1.0, 0.0);
        world.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 1.0f, 0.8f);

        for (Player enemy : ctx.aliveFighters()) {
            if (enemy.equals(p) || !enemy.getWorld().equals(world)) continue;
            if (enemy.getLocation().distanceSquared(center) > 4.5 * 4.5) continue;
            ctx.dealAbilityDamage(p, enemy, dmg, "explosion", false);
            if (ctx.isFighting(enemy)) {
                Vector push = enemy.getLocation().toVector().subtract(center.toVector()).setY(0.0);
                if (push.lengthSquared() > 1e-6) {
                    push.normalize().multiply(0.45);
                }
                push.setY(0.55);
                enemy.setVelocity(push);
                ctx.tagKnockback(enemy, p, 0.45);
            }
        }
        ctx.onConditionalProc(p, RoundsCard.AIR_METEOR);
    }

    /**
     * Applies {@code AIR_ACE}, {@code AIR_RECOIL_FLIGHT}, {@code PHY_MULTISHOT}, and {@code
     * PHY_RICOCHET}.
     */
    void onProjectileShoot(Player shooter, Projectile proj, float bowForce, boolean isSideShot) {
        if (shooter == null || proj == null || !ctx.isFighting(shooter)) return;
        UUID id = shooter.getUniqueId();
        RoundsFighterState state = ctx.state(id);
        if (state == null) return;

        boolean sideShot =
                isSideShot
                        || proj.getPersistentDataContainer()
                                .has(KEY_MULTISHOT_SIDE, PersistentDataType.BYTE);
        long nowMs = ctx.nowMs();
        double cdr = ctx.playerCdr(id);

        if (ctx.hasCard(id, RoundsCard.AIR_ACE) && ctx.isAirborne(shooter)) {
            proj.setVelocity(proj.getVelocity().multiply(1.20));
        }

        if (!sideShot
                && bowForce >= RoundsBalance.MIN_BOW_FORCE
                && ctx.hasCard(id, RoundsCard.PHY_MULTISHOT)
                && state.isReady(RoundsCard.PHY_MULTISHOT, nowMs)
                && isMultishotSupported(proj)) {
            state.setCooldown(RoundsCard.PHY_MULTISHOT, nowMs, 1_500L, cdr, false);
            spawnSideShot(shooter, proj, Math.toRadians(10.0));
            spawnSideShot(shooter, proj, Math.toRadians(-10.0));
            ctx.onConditionalProc(shooter, RoundsCard.PHY_MULTISHOT);
        }

        if (!sideShot
                && bowForce >= RoundsBalance.MIN_BOW_FORCE
                && (proj instanceof Arrow
                        || proj instanceof SpectralArrow
                        || proj instanceof Snowball)
                && ctx.hasCard(id, RoundsCard.PHY_RICOCHET)) {
            proj.getPersistentDataContainer().set(KEY_RICOCHET_LEFT, PersistentDataType.INTEGER, 2);
        }

        if (!sideShot
                && !shooter.isSneaking()
                && bowForce >= RoundsBalance.MIN_BOW_FORCE
                && ctx.hasCard(id, RoundsCard.AIR_RECOIL_FLIGHT)
                && !ctx.hasCard(id, RoundsCard.PHY_HEAVY_CURSE)) {
            Vector recoil = shooter.getLocation().getDirection().normalize().multiply(-0.75);
            if (!ctx.isAirborne(shooter) && recoil.getY() < 0.14) {
                recoil.setY(0.14);
            }
            shooter.setVelocity(recoil);
            shooter.getWorld()
                    .spawnParticle(
                            Particle.CLOUD,
                            shooter.getLocation().add(0.0, 0.5, 0.0),
                            6,
                            0.2,
                            0.2,
                            0.2,
                            0.03);
            if (ctx.isAirborne(shooter)) {
                ctx.onMobilityTrigger(shooter);
            }
            ctx.onConditionalProc(shooter, RoundsCard.AIR_RECOIL_FLIGHT);
        }
    }

    /**
     * Handles {@code PHY_RICOCHET} wall bounces; returns {@code true} if the projectile bounced.
     */
    boolean onProjectileBounce(ProjectileHitEvent event) {
        if (event == null || event.getHitBlock() == null || event.getHitBlockFace() == null) {
            return false;
        }
        Projectile proj = event.getEntity();
        if (proj.getPersistentDataContainer().has(KEY_MULTISHOT_SIDE, PersistentDataType.BYTE)) {
            return false;
        }
        Integer left =
                proj.getPersistentDataContainer()
                        .get(KEY_RICOCHET_LEFT, PersistentDataType.INTEGER);
        if (left == null || left <= 0) return false;
        if (!(proj.getShooter() instanceof Player shooter) || !ctx.isFighting(shooter)) {
            return false;
        }

        Vector v = proj.getVelocity();
        if (v.lengthSquared() < 1e-6) return false;

        BlockFace face = event.getHitBlockFace();
        Vector normal = new Vector(face.getModX(), face.getModY(), face.getModZ());
        if (normal.lengthSquared() < 1e-6) return false;
        normal.normalize();

        double dot = v.dot(normal);
        Vector reflected = v.clone().subtract(normal.clone().multiply(2.0 * dot));
        Location spawnLoc = proj.getLocation().clone().add(normal.clone().multiply(0.15));

        Projectile bounced = cloneProjectile(proj, spawnLoc, reflected, shooter);
        if (bounced == null) return false;

        proj.getPersistentDataContainer().copyTo(bounced.getPersistentDataContainer(), true);
        int prevBounces =
                proj.getPersistentDataContainer()
                        .getOrDefault(KEY_BOUNCES, PersistentDataType.INTEGER, 0);
        bounced.getPersistentDataContainer()
                .set(KEY_RICOCHET_LEFT, PersistentDataType.INTEGER, left - 1);
        bounced.getPersistentDataContainer()
                .set(KEY_BOUNCES, PersistentDataType.INTEGER, prevBounces + 1);
        ctx.trackEntity(bounced);

        spawnLoc.getWorld().spawnParticle(Particle.CRIT, spawnLoc, 6, 0.1, 0.1, 0.1, 0.05);
        spawnLoc.getWorld().playSound(spawnLoc, Sound.BLOCK_SLIME_BLOCK_HIT, 0.7f, 1.4f);
        proj.remove();
        ctx.onConditionalProc(shooter, RoundsCard.PHY_RICOCHET);
        return true;
    }

    /** Applies airborne and physics hit modifiers to {@code hit}. */
    void onAttackModifiers(RoundsCombatContext.HitCalculation hit, Projectile projectile) {
        if (hit == null || hit.attacker == null || hit.victim == null) return;
        UUID attackerId = hit.attacker.getUniqueId();
        UUID victimId = hit.victim.getUniqueId();
        RoundsFighterState attackerState = ctx.state(attackerId);
        long nowMs = ctx.nowMs();
        double cdr = ctx.playerCdr(attackerId);

        int aceStacks = ctx.effectiveStacks(attackerId, RoundsCard.AIR_ACE);
        if (aceStacks > 0 && ctx.isAirborne(hit.attacker)) {
            hit.multiplier += (aceStacks == 1 ? 0.15 : 0.25);
            ctx.onConditionalProc(hit.attacker, RoundsCard.AIR_ACE);
        }

        if (ctx.hasCard(attackerId, RoundsCard.AIR_FLOOR_IS_LAVA) && ctx.isAirborne(hit.attacker)) {
            hit.multiplier += 0.20;
            ctx.onConditionalProc(hit.attacker, RoundsCard.AIR_FLOOR_IS_LAVA);
        }

        if (ctx.hasCard(attackerId, RoundsCard.AIR_RECOIL_FLIGHT)
                && hit.projectile
                && ctx.isAirborne(hit.attacker)) {
            hit.multiplier += 0.15;
        }

        if (ctx.hasCard(attackerId, RoundsCard.AIR_FLAK)
                && ctx.isAirborne(hit.victim)
                && attackerState != null
                && attackerState.isReady(RoundsCard.AIR_FLAK, nowMs)) {
            hit.flatBonus += 3.5;
            attackerState.setCooldown(RoundsCard.AIR_FLAK, nowMs, 3_000L, cdr, false);
            Player victim = hit.victim;
            if (ctx.plugin() != null) {
                BukkitTask task =
                        Bukkit.getScheduler()
                                .runTask(
                                        ctx.plugin(),
                                        () -> {
                                            if (ctx.isFighting(victim) && !victim.isDead()) {
                                                Vector vel = victim.getVelocity();
                                                victim.setVelocity(
                                                        new Vector(
                                                                vel.getX(),
                                                                Math.max(vel.getY(), 0.38),
                                                                vel.getZ()));
                                            }
                                        });
                ctx.trackTask(task);
            }
            victim.getWorld()
                    .spawnParticle(
                            Particle.ELECTRIC_SPARK,
                            victim.getLocation().add(0.0, 1.0, 0.0),
                            14,
                            0.35,
                            0.5,
                            0.35,
                            0.08);
            victim.getWorld()
                    .playSound(
                            victim.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.5f, 1.5f);
            ctx.onConditionalProc(hit.attacker, RoundsCard.AIR_FLAK);
        }

        if (ctx.hasCard(attackerId, RoundsCard.AIR_DIVE_BOMB)
                && hit.melee
                && hit.attacker.getVelocity().getY() < -0.25
                && attackerState != null
                && attackerState.isReady(RoundsCard.AIR_DIVE_BOMB, nowMs)) {
            hit.flatBonus += 3.5;
            hit.knockbackMultiplier += 0.35;
            attackerState.setCooldown(RoundsCard.AIR_DIVE_BOMB, nowMs, 3_000L, cdr, false);
            hit.victim
                    .getWorld()
                    .spawnParticle(
                            Particle.CLOUD,
                            hit.victim.getLocation().add(0.0, 0.3, 0.0),
                            10,
                            0.4,
                            0.1,
                            0.4,
                            0.05);
            hit.victim
                    .getWorld()
                    .playSound(
                            hit.victim.getLocation(),
                            Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK,
                            0.9f,
                            0.8f);
            ctx.onConditionalProc(hit.attacker, RoundsCard.AIR_DIVE_BOMB);
        }

        if (ctx.hasCard(attackerId, RoundsCard.AIR_HANG_TIME)
                && attackerState != null
                && attackerState.skyCharges > 0) {
            hit.flatBonus += attackerState.skyCharges * 2.0;
            hit.victim.addPotionEffect(
                    new PotionEffect(PotionEffectType.GLOWING, 60, 0, false, true));
            attackerState.skyCharges = 0;
            hit.victim
                    .getWorld()
                    .spawnParticle(
                            Particle.END_ROD,
                            hit.victim.getLocation().add(0.0, 1.0, 0.0),
                            10,
                            0.3,
                            0.4,
                            0.3,
                            0.05);
            ctx.onConditionalProc(hit.attacker, RoundsCard.AIR_HANG_TIME);
        }

        if (ctx.hasCard(attackerId, RoundsCard.PHY_PIERCE_SHOT)) {
            hit.armorIgnoreFraction += 0.35;
            hit.shieldBreak = true;
        }

        if (ctx.hasCard(attackerId, RoundsCard.PHY_BREAKER) && hit.victim.isBlocking()) {
            hit.multiplier += 0.15;
        }

        if (hit.melee && ctx.hasCard(attackerId, RoundsCard.PHY_HEAVY_CURSE)) {
            hit.knockbackMultiplier *= 1.35;
        }

        if (ctx.hasCard(victimId, RoundsCard.PHY_TINY_BUG)) {
            hit.knockbackMultiplier *= 1.15;
        }

        if (projectile != null) {
            int bounces =
                    projectile
                            .getPersistentDataContainer()
                            .getOrDefault(KEY_BOUNCES, PersistentDataType.INTEGER, 0);
            if (bounces > 0) {
                hit.multiplier += bounces * 0.20;
            }
            if (projectile
                    .getPersistentDataContainer()
                    .has(KEY_MULTISHOT_SIDE, PersistentDataType.BYTE)) {
                hit.multiplier *= 0.55;
            }
        }
    }

    /** Handles {@code AIR_UPPERCUT} and {@code PHY_MAGNET_PULL} after a hit lands. */
    void onPostHit(
            Player attacker, Player victim, boolean melee, boolean isCrit, boolean isExplosion) {
        if (attacker == null
                || victim == null
                || !ctx.isFighting(attacker)
                || !ctx.isFighting(victim)) {
            return;
        }
        UUID attackerId = attacker.getUniqueId();
        RoundsFighterState attackerState = ctx.state(attackerId);
        if (attackerState == null) return;

        long nowMs = ctx.nowMs();
        double cdr = ctx.playerCdr(attackerId);

        int uppercutStacks = ctx.effectiveStacks(attackerId, RoundsCard.AIR_UPPERCUT);
        if (melee && uppercutStacks > 0 && attackerState.isReady(RoundsCard.AIR_UPPERCUT, nowMs)) {
            long icd = uppercutStacks >= 2 ? 2_000L : 2_500L;
            attackerState.setCooldown(RoundsCard.AIR_UPPERCUT, nowMs, icd, cdr, false);
            double up = uppercutStacks >= 2 ? 0.42 : 0.32;
            if (ctx.isAirborne(attacker)) {
                up *= 1.5;
            }
            victim.setVelocity(victim.getVelocity().add(new Vector(0.0, up, 0.0)));
            victim.getWorld()
                    .spawnParticle(
                            Particle.CLOUD,
                            victim.getLocation().add(0.0, 0.5, 0.0),
                            6,
                            0.2,
                            0.1,
                            0.2,
                            0.04);
            ctx.onConditionalProc(attacker, RoundsCard.AIR_UPPERCUT);
        }

        if ((isCrit || isExplosion)
                && ctx.hasCard(attackerId, RoundsCard.PHY_MAGNET_PULL)
                && attackerState.isReady(RoundsCard.PHY_MAGNET_PULL, nowMs)) {
            Location center = victim.getLocation();
            World world = center.getWorld();
            boolean pulled = pullEnemiesToward(attacker, victim, center, world);
            if (!pulled && world != null && victim.getWorld().equals(attacker.getWorld())) {
                Vector pull =
                        attacker.getLocation()
                                .toVector()
                                .subtract(victim.getLocation().toVector())
                                .setY(0.0);
                if (pull.lengthSquared() > 1e-6) {
                    pull.normalize().multiply(0.55);
                }
                pull.setY(0.15);
                victim.setVelocity(pull);
                pulled = true;
            }
            if (pulled) {
                finishMagnetPull(attacker, attackerState, center, world, nowMs, cdr);
            }
        }
    }

    /** Handles {@code PHY_MAGNET_PULL} around explosion centers (e.g., TNT Satchel / Swap TNT). */
    void onExplosionPull(Player attacker, Location center) {
        if (attacker == null
                || center == null
                || center.getWorld() == null
                || !ctx.isFighting(attacker)) {
            return;
        }
        UUID attackerId = attacker.getUniqueId();
        RoundsFighterState attackerState = ctx.state(attackerId);
        if (attackerState == null || !ctx.hasCard(attackerId, RoundsCard.PHY_MAGNET_PULL)) {
            return;
        }
        long nowMs = ctx.nowMs();
        if (!attackerState.isReady(RoundsCard.PHY_MAGNET_PULL, nowMs)) {
            return;
        }
        World world = center.getWorld();
        if (pullEnemiesToward(attacker, null, center, world)) {
            finishMagnetPull(
                    attacker, attackerState, center, world, nowMs, ctx.playerCdr(attackerId));
        }
    }

    private boolean pullEnemiesToward(
            Player attacker, Player exclude, Location center, World world) {
        if (world == null) return false;
        boolean pulled = false;
        for (Player other : ctx.aliveFighters()) {
            if (other.equals(attacker) || other.equals(exclude)) continue;
            if (!other.getWorld().equals(world)) continue;
            double distSq = other.getLocation().distanceSquared(center);
            if (distSq > 36.0 || distSq < 0.25) continue;

            Vector pull = center.toVector().subtract(other.getLocation().toVector()).setY(0.0);
            if (pull.lengthSquared() > 1e-6) {
                pull.normalize().multiply(0.65);
            }
            pull.setY(0.25);
            other.setVelocity(pull);
            pulled = true;
        }
        return pulled;
    }

    private void finishMagnetPull(
            Player attacker,
            RoundsFighterState attackerState,
            Location center,
            World world,
            long nowMs,
            double cdr) {
        attackerState.setCooldown(RoundsCard.PHY_MAGNET_PULL, nowMs, 3_000L, cdr, false);
        world.spawnParticle(
                Particle.PORTAL, center.clone().add(0.0, 1.0, 0.0), 16, 0.8, 0.5, 0.8, 0.1);
        world.playSound(center, Sound.BLOCK_BEACON_DEACTIVATE, 0.8f, 1.5f);
        ctx.onConditionalProc(attacker, RoundsCard.PHY_MAGNET_PULL);
    }

    /** Handles {@code AIR_UPDRAFT} when an airborne victim takes damage. */
    void onDamaged(Player victim, Player attacker) {
        if (victim == null || !ctx.isFighting(victim)) return;
        UUID victimId = victim.getUniqueId();
        RoundsFighterState state = ctx.state(victimId);
        if (state == null) return;

        long nowMs = ctx.nowMs();
        if (ctx.hasCard(victimId, RoundsCard.AIR_UPDRAFT)
                && !ctx.hasCard(victimId, RoundsCard.PHY_HEAVY_CURSE)
                && ctx.isAirborne(victim)
                && state.isReady(RoundsCard.AIR_UPDRAFT, nowMs)) {
            state.setCooldown(
                    RoundsCard.AIR_UPDRAFT, nowMs, 5_000L, ctx.playerCdr(victimId), false);
            Vector vel = victim.getVelocity();
            victim.setVelocity(new Vector(vel.getX(), Math.max(vel.getY(), 0.55), vel.getZ()));
            victim.setFallDistance(0.0f);
            peakFall.remove(victimId);
            victim.addPotionEffect(
                    new PotionEffect(PotionEffectType.SLOW_FALLING, 30, 0, false, true));
            ctx.grantAbsorption(victim, 2.0, 60);

            Location loc = victim.getLocation();
            victim.getWorld().spawnParticle(Particle.CLOUD, loc, 10, 0.3, 0.2, 0.3, 0.05);
            victim.getWorld().playSound(loc, Sound.ENTITY_BREEZE_JUMP, 0.9f, 1.2f);
            ctx.onConditionalProc(victim, RoundsCard.AIR_UPDRAFT);
        }
    }

    private void tickFloorIsLava(
            Player p, UUID id, RoundsFighterState state, boolean airborne, long nowMs) {
        if (!ctx.hasCard(id, RoundsCard.AIR_FLOOR_IS_LAVA)) return;

        if (!airborne) {
            state.groundHeat += 0.1;
            if (state.groundHeat >= 2.5 && state.isReady(RoundsCard.AIR_FLOOR_IS_LAVA, nowMs)) {
                state.setCooldown(RoundsCard.AIR_FLOOR_IS_LAVA, nowMs, 1_000L, 0.0, true);
                ctx.dealAbilityDamage(null, p, 1.0, "magic", true);
                Location loc = p.getLocation();
                World world = p.getWorld();
                world.spawnParticle(
                        Particle.FLAME, loc.clone().add(0.0, 0.25, 0.0), 6, 0.25, 0.15, 0.25, 0.02);
                world.spawnParticle(
                        Particle.LAVA, loc.clone().add(0.0, 0.2, 0.0), 2, 0.2, 0.1, 0.2, 0.0);
            }
        } else {
            state.groundHeat = Math.max(0.0, state.groundHeat - 0.18);
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 30, 0, false, false, true));
            long lastRegen = lastLavaRegenMs.getOrDefault(id, 0L);
            if (nowMs - lastRegen >= 1_000L || nowMs < lastRegen) {
                lastLavaRegenMs.put(id, nowMs);
                ctx.grantHeal(p, 0.5);
            }
        }
    }

    private void tickGlideDash(
            Player p, UUID id, RoundsFighterState state, boolean airborne, long nowMs) {
        if (!airborne
                || !p.isSneaking()
                || state.wasSneaking
                || !ctx.hasCard(id, RoundsCard.AIR_GLIDE_DASH)
                || ctx.hasCard(id, RoundsCard.PHY_HEAVY_CURSE)
                || !state.isReady(RoundsCard.AIR_GLIDE_DASH, nowMs)) {
            return;
        }
        state.setCooldown(RoundsCard.AIR_GLIDE_DASH, nowMs, 4_500L, ctx.playerCdr(id), false);
        Vector dash = p.getLocation().getDirection().normalize().multiply(1.15).setY(0.22);
        p.setVelocity(dash);
        p.setFallDistance(0.0f);
        peakFall.remove(id);

        Location fx = p.getLocation().add(0.0, 0.8, 0.0);
        p.getWorld().spawnParticle(Particle.CLOUD, fx, 10, 0.3, 0.3, 0.3, 0.05);
        p.getWorld().playSound(fx, Sound.ENTITY_BREEZE_WIND_BURST, 0.8f, 1.2f);
        ctx.onMobilityTrigger(p);
        ctx.onConditionalProc(p, RoundsCard.AIR_GLIDE_DASH);
    }

    private void tickWallSlam(Player victim, RoundsFighterState victimState, long nowMs) {
        if (nowMs > victimState.kbTagUntilMs || victimState.kbTagAttacker == null) return;
        if (victim.getVelocity().setY(0.0).length() >= 0.12) return;
        if (!isTouchingSolidWall(victim.getLocation())) return;

        Player attacker = ctx.player(victimState.kbTagAttacker);
        if (attacker == null
                || attacker.equals(victim)
                || !ctx.isFighting(attacker)
                || !ctx.hasCard(attacker.getUniqueId(), RoundsCard.PHY_WALL_SLAM)) {
            return;
        }
        RoundsFighterState attackerState = ctx.state(attacker.getUniqueId());
        if (attackerState == null || !attackerState.isReady(RoundsCard.PHY_WALL_SLAM, nowMs)) {
            return;
        }

        victimState.kbTagUntilMs = 0L;
        victimState.kbTagAttacker = null;
        attackerState.setCooldown(
                RoundsCard.PHY_WALL_SLAM,
                nowMs,
                3_500L,
                ctx.playerCdr(attacker.getUniqueId()),
                false);

        ctx.dealAbilityDamage(attacker, victim, 4.5, "physical", false);
        if (ctx.isFighting(victim)) {
            ctx.applyControl(
                    victim, new PotionEffect(PotionEffectType.SLOWNESS, 24, 2, false, true));
        }
        Location loc = victim.getLocation();
        victim.getWorld().playSound(loc, Sound.BLOCK_ANVIL_LAND, 0.9f, 1.0f);
        victim.getWorld()
                .spawnParticle(
                        Particle.CRIT, loc.clone().add(0.0, 1.0, 0.0), 12, 0.3, 0.4, 0.3, 0.1);
        ctx.onConditionalProc(attacker, RoundsCard.PHY_WALL_SLAM);
        ctx.sendActionBar(attacker, I18n.tr("rounds.proc.wall_slam"));
    }

    private void tickMineWool(
            Player p, UUID id, RoundsFighterState state, RoundsArena arena, long nowMs) {
        boolean emitSpark = nowMs - lastMineParticleMs >= 400L || nowMs < lastMineParticleMs;
        if (emitSpark) {
            lastMineParticleMs = nowMs;
        }

        World world = p.getWorld();
        Location feet = p.getLocation();
        Location waist = feet.clone().add(0.0, 0.5, 0.0);

        for (RoundsArena.PlacedWool wool : arena.allPlacedWool()) {
            if (!wool.armedMine() || nowMs - wool.placedAtMs() < 2_000L) continue;
            Location center =
                    new Location(
                            world,
                            wool.pos().x() + 0.5,
                            wool.pos().y() + 0.5,
                            wool.pos().z() + 0.5);

            if (emitSpark) {
                world.spawnParticle(
                        Particle.DUST,
                        center.clone().add(0.0, 0.65, 0.0),
                        2,
                        0.15,
                        0.05,
                        0.15,
                        0.0,
                        MINE_SPARK);
            }

            if (wool.owner() == null || wool.owner().equals(id)) continue;
            if (nowMs - state.lastMineHitMs < 1_000L) continue;
            double minDistSq =
                    Math.min(feet.distanceSquared(center), waist.distanceSquared(center));
            if (minDistSq > 1.8 * 1.8) continue;

            arena.removeWool(wool.pos());
            world.spawnParticle(Particle.EXPLOSION, center, 1, 0.1, 0.1, 0.1, 0.0);
            world.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.2f);

            Player owner = ctx.player(wool.owner());
            Player validAttacker = owner != null && ctx.isFighting(owner) ? owner : null;
            ctx.dealAbilityDamage(validAttacker, p, 3.5, "explosion", false);
            state.lastMineHitMs = nowMs;

            if (ctx.isFighting(p)) {
                Vector vel = p.getVelocity();
                p.setVelocity(new Vector(vel.getX(), Math.max(vel.getY(), 0.42), vel.getZ()));
                if (validAttacker != null) {
                    ctx.tagKnockback(p, validAttacker, 0.5);
                }
            }
        }
    }

    private void tickCoverBreaker(
            Player p, UUID id, RoundsFighterState state, RoundsArena arena, long nowMs) {
        if (!p.isSprinting() || !ctx.hasCard(id, RoundsCard.PHY_BREAKER)) return;

        Vector flatDir = p.getLocation().getDirection().setY(0.0);
        if (flatDir.lengthSquared() < 1e-6) return;
        flatDir.normalize();

        boolean broke = false;
        Location base = p.getLocation();
        double[] forwardSteps = {0.75, 1.2};
        double[] heights = {0.2, 1.2};

        for (double step : forwardSteps) {
            for (double dy : heights) {
                Block block =
                        base.clone()
                                .add(flatDir.getX() * step, dy, flatDir.getZ() * step)
                                .getBlock();
                RoundsArena.PlacedWool wool = arena.placedWool(block);
                boolean enemyWool =
                        wool != null && wool.owner() != null && !wool.owner().equals(id);
                if (enemyWool) {
                    arena.removeWool(wool.pos());
                    block.getWorld()
                            .playSound(
                                    block.getLocation().add(0.5, 0.5, 0.5),
                                    Sound.BLOCK_WOOL_BREAK,
                                    0.8f,
                                    1.1f);
                    broke = true;
                } else if (block.getType() == Material.COBWEB) {
                    block.setType(Material.AIR, false);
                    block.getWorld()
                            .playSound(
                                    block.getLocation().add(0.5, 0.5, 0.5),
                                    Sound.BLOCK_WOOL_BREAK,
                                    0.8f,
                                    0.9f);
                    broke = true;
                }
            }
        }

        if (broke && state.isReady(RoundsCard.PHY_BREAKER, nowMs)) {
            state.setCooldown(RoundsCard.PHY_BREAKER, nowMs, 3_000L, ctx.playerCdr(id), false);
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 30, 1, false, true));
            ctx.grantAbsorption(p, 1.5, 60);
            ctx.onConditionalProc(p, RoundsCard.PHY_BREAKER);
        }
    }

    private static boolean isTouchingSolidWall(Location loc) {
        for (int[] dir : CARDINALS) {
            double ox = dir[0] * 0.48;
            double oz = dir[1] * 0.48;
            if (loc.clone().add(ox, 0.4, oz).getBlock().isSolid()
                    || loc.clone().add(ox, 1.3, oz).getBlock().isSolid()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMultishotSupported(Projectile proj) {
        return proj instanceof AbstractArrow || proj instanceof Snowball;
    }

    private void spawnSideShot(Player shooter, Projectile original, double yawRadians) {
        Vector rotated = original.getVelocity().clone().rotateAroundY(yawRadians);
        Projectile side = cloneProjectile(original, original.getLocation(), rotated, shooter);
        if (side == null) return;
        original.getPersistentDataContainer().copyTo(side.getPersistentDataContainer(), true);
        side.getPersistentDataContainer().remove(KEY_RICOCHET_LEFT);
        side.getPersistentDataContainer().remove(KEY_BOUNCES);
        side.getPersistentDataContainer()
                .set(KEY_MULTISHOT_SIDE, PersistentDataType.BYTE, (byte) 1);
        ctx.trackEntity(side);
    }

    private static Projectile cloneProjectile(
            Projectile source, Location loc, Vector velocity, Player shooter) {
        World world = loc.getWorld();
        if (world == null) return null;

        Projectile spawned;
        if (source instanceof SpectralArrow srcArrow) {
            spawned =
                    world.spawn(
                            loc,
                            SpectralArrow.class,
                            a -> copyArrowProps(srcArrow, a, velocity, shooter));
        } else if (source instanceof Trident srcTrident) {
            spawned =
                    world.spawn(
                            loc,
                            Trident.class,
                            a -> copyArrowProps(srcTrident, a, velocity, shooter));
        } else if (source instanceof Arrow srcArrow) {
            spawned =
                    world.spawn(
                            loc, Arrow.class, a -> copyArrowProps(srcArrow, a, velocity, shooter));
        } else if (source instanceof Snowball srcSnowball) {
            spawned =
                    world.spawn(
                            loc,
                            Snowball.class,
                            s -> {
                                s.setShooter(shooter);
                                s.setVelocity(velocity);
                                s.setFireTicks(srcSnowball.getFireTicks());
                                s.setItem(srcSnowball.getItem());
                                s.setPersistent(false);
                            });
        } else {
            return null;
        }
        return spawned.isValid() ? spawned : null;
    }

    private static void copyArrowProps(
            AbstractArrow src, AbstractArrow dst, Vector velocity, Player shooter) {
        dst.setShooter(shooter);
        dst.setVelocity(velocity);
        dst.setDamage(src.getDamage());
        dst.setCritical(src.isCritical());
        dst.setFireTicks(src.getFireTicks());
        dst.setGravity(src.hasGravity());
        dst.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        dst.setPersistent(false);
    }

    private static void addModifier(
            Player player,
            Attribute attribute,
            NamespacedKey key,
            double amount,
            Operation operation) {
        AttributeInstance attr = player.getAttribute(attribute);
        if (attr == null) return;
        if (attr.getModifier(key) != null) {
            attr.removeModifier(key);
        }
        attr.addTransientModifier(new AttributeModifier(key, amount, operation));
    }

    private static void removeModifier(Player player, Attribute attribute, NamespacedKey key) {
        AttributeInstance attr = player.getAttribute(attribute);
        if (attr != null && attr.getModifier(key) != null) {
            attr.removeModifier(key);
        }
    }

    private static void clearAttributeModifiers(Player player) {
        removeModifier(player, Attribute.MAX_HEALTH, KEY_MAX_HEALTH);
        removeModifier(player, Attribute.SCALE, KEY_SCALE);
        removeModifier(player, Attribute.MOVEMENT_SPEED, KEY_SPEED);
        removeModifier(player, Attribute.GRAVITY, KEY_GRAVITY);
        removeModifier(player, Attribute.JUMP_STRENGTH, KEY_JUMP);
        removeModifier(player, Attribute.SAFE_FALL_DISTANCE, KEY_SAFE_FALL);
        removeModifier(player, Attribute.ENTITY_INTERACTION_RANGE, KEY_REACH);
        removeModifier(player, Attribute.KNOCKBACK_RESISTANCE, KEY_KB_RESIST);
    }
}
