package me.petr1furious.potatominigames.games.rounds;

import me.petr1furious.potatominigames.i18n.I18n;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Combat handler for all 12 Elemental cards (EL_*) and 14 Positional/Stance/Stealth/Miss cards
 * (POS_*) in ROUNDS.
 */
final class RoundsElementalStance {
    private static final double FROST_CURSE_RADIUS = 3.5;
    private static final double PERSONAL_SPACE_OUTER_RADIUS = 4.5;
    private static final double PERSONAL_SPACE_CLOSE_RADIUS = 2.5;
    private static final long PERSONAL_SPACE_CLOSE_MS = 2_000L;
    private static final double DECOY_TRIGGER_RADIUS = 1.8;
    private static final long PARRY_WINDOW_MS = 300L;
    private static final long PARRY_LOCKOUT_MS = 1_500L;
    private static final double PARRY_CONE_MIN_DOT = 0.5; // cos(60 deg) -> 120 deg frontal cone
    private static final double BACKSTAB_MAX_DOT = -0.26; // cos(105 deg) -> >105 deg behind
    private static final int FROST_TRAIL_MAX_PER_PATCH = 5;
    private static final int FROST_TRAIL_MAX_OWNED_BLOCKS = 15;

    record Decoy(UUID owner, Location at, long untilMs) {}

    private final RoundsCombatContext ctx;
    private final List<Decoy> decoys = new ArrayList<>();
    private final Map<UUID, Long> closeEnemySinceMs = new HashMap<>();
    private long lastDecoyTickMs = -1L;

    RoundsElementalStance(RoundsCombatContext ctx) {
        this.ctx = Objects.requireNonNull(ctx, "ctx");
    }

    /** Periodic 2-tick (100ms) update for aura, stance, stealth, and decoy cards. */
    void tickPlayer(Player p, long nowMs) {
        if (p == null || !ctx.isFighting(p)) return;
        UUID id = p.getUniqueId();
        RoundsFighterState state = ctx.state(id);
        if (state == null) return;
        double cdr = ctx.playerCdr(id);

        tickStaticCharge(p, id, state);
        tickPyroSkin(p, id);
        tickFrostCurse(p, id, nowMs);
        tickSneakAndParry(p, id, state, nowMs);
        tickAmbushSniper(p, id, state, nowMs);
        tickPersonalSpace(p, id, state, nowMs, cdr);

        if (nowMs != lastDecoyTickMs) {
            lastDecoyTickMs = nowMs;
            tickDecoys(nowMs);
        }
    }

    /** Pre-damage defensive hook for POS_SHIFT_PARRY. */
    boolean onIncomingAttack(Player victim, Player attacker, EntityDamageByEntityEvent event) {
        if (victim == null || attacker == null || event == null) return false;
        if (!ctx.isFighting(victim) || !ctx.isFighting(attacker)) return false;

        UUID victimId = victim.getUniqueId();
        if (!ctx.hasCard(victimId, RoundsCard.POS_SHIFT_PARRY)) return false;

        RoundsFighterState victimState = ctx.state(victimId);
        if (victimState == null) return false;

        long nowMs = ctx.nowMs();
        if (!victimState.isReady(RoundsCard.POS_SHIFT_PARRY, nowMs)) return false;
        if (victimState.lastSneakPressMs <= 0L
                || nowMs - victimState.lastSneakPressMs > PARRY_WINDOW_MS) {
            return false;
        }
        if (!isWithinFrontalCone(victim, attacker)) return false;

        victimState.setCooldown(
                RoundsCard.POS_SHIFT_PARRY, nowMs, 8_500L, ctx.playerCdr(victimId), true);
        victimState.lastSneakPressMs = 0L;

        ctx.dealAbilityDamage(victim, attacker, 3.0, "magic", false);
        if (ctx.isFighting(attacker)) {
            ctx.applyControl(
                    attacker, new PotionEffect(PotionEffectType.SLOWNESS, 40, 1, true, true, true));
        }

        Location vLoc = victim.getLocation();
        victim.getWorld().playSound(vLoc, Sound.ITEM_SHIELD_BLOCK, 1.0f, 1.1f);
        victim.getWorld().playSound(vLoc, Sound.BLOCK_NOTE_BLOCK_CHIME, 1.0f, 1.6f);
        Location sparkLoc =
                victim.getEyeLocation()
                        .toVector()
                        .midpoint(attacker.getEyeLocation().toVector())
                        .toLocation(victim.getWorld());
        spawnParticle(sparkLoc, Particle.ELECTRIC_SPARK, 12, 0.25, 0.25, 0.25, 0.06);

        ctx.sendActionBar(victim, I18n.tr("rounds.proc.parry"));
        ctx.onConditionalProc(victim, RoundsCard.POS_SHIFT_PARRY);
        return true;
    }

    /** Environmental damage hook for EL_PYRO_SKIN fire/fire-tick immunity. */
    boolean onEnvironmentalDamage(Player victim, EntityDamageEvent event) {
        if (victim == null || event == null || !ctx.isFighting(victim)) return false;
        EntityDamageEvent.DamageCause cause = event.getCause();
        if (ctx.hasCard(victim.getUniqueId(), RoundsCard.EL_PYRO_SKIN)
                && (cause == EntityDamageEvent.DamageCause.FIRE
                        || cause == EntityDamageEvent.DamageCause.FIRE_TICK)) {
            event.setCancelled(true);
            return true;
        }
        return false;
    }

    /** Direct-hit damage, knockback, and shield-break modifiers before burst clamping. */
    void onAttackModifiers(RoundsCombatContext.HitCalculation hit, boolean isCrit, float bowForce) {
        if (hit == null || hit.attacker == null || hit.victim == null) return;
        Player attacker = hit.attacker;
        Player victim = hit.victim;
        UUID attackerId = attacker.getUniqueId();
        RoundsFighterState state = ctx.state(attackerId);
        if (state == null) return;

        long nowMs = ctx.nowMs();
        double cdr = ctx.playerCdr(attackerId);

        if (ctx.hasCard(attackerId, RoundsCard.EL_STATIC_CHARGE)
                && state.staticCharged
                && state.isReady(RoundsCard.EL_STATIC_CHARGE, nowMs)) {
            state.staticCharged = false;
            state.setCooldown(RoundsCard.EL_STATIC_CHARGE, nowMs, 3_500L, cdr, false);
            hit.flatBonus += 2.5;
            victim.addPotionEffect(
                    new PotionEffect(PotionEffectType.GLOWING, 80, 0, true, false, true));
            spawnParticle(
                    victim.getLocation().add(0, 1.0, 0),
                    Particle.ELECTRIC_SPARK,
                    12,
                    0.3,
                    0.5,
                    0.3,
                    0.05);
            ctx.onConditionalProc(attacker, RoundsCard.EL_STATIC_CHARGE);
        }

        if (ctx.hasCard(attackerId, RoundsCard.EL_CRYO_SHATTER)
                && hit.melee
                && victim.hasPotionEffect(PotionEffectType.SLOWNESS)
                && state.isReady(RoundsCard.EL_CRYO_SHATTER, nowMs)) {
            state.setCooldown(RoundsCard.EL_CRYO_SHATTER, nowMs, 3_500L, cdr, false);
            hit.flatBonus += 3.0;
            spawnParticle(
                    victim.getLocation().add(0, 1.0, 0),
                    Particle.SNOWFLAKE,
                    14,
                    0.35,
                    0.5,
                    0.35,
                    0.04);
            victim.getWorld().playSound(victim.getLocation(), Sound.BLOCK_GLASS_BREAK, 0.8f, 1.4f);
            ctx.onConditionalProc(attacker, RoundsCard.EL_CRYO_SHATTER);
        }

        if (ctx.hasCard(attackerId, RoundsCard.EL_FROST_CURSE)
                && hit.distance <= FROST_CURSE_RADIUS) {
            hit.multiplier += 0.15;
        }

        if (ctx.hasCard(attackerId, RoundsCard.POS_CRAB_STANCE)
                && attacker.isSneaking()
                && !attacker.isBlocking()) {
            hit.multiplier -= 0.15;
            if (hit.melee && state.isReady(RoundsCard.POS_CRAB_STANCE, nowMs)) {
                state.setCooldown(RoundsCard.POS_CRAB_STANCE, nowMs, 3_500L, cdr, false);
                ctx.grantHeal(attacker, 1.0);
            }
        }

        if (ctx.hasCard(attackerId, RoundsCard.POS_AMBUSH_SNIPER)
                && nowMs <= state.ambushBuffUntilMs) {
            state.ambushBuffUntilMs = 0L;
            state.stillSinceMs = nowMs;
            hit.multiplier += 0.35;
            hit.shieldBreak = true;
            spawnParticle(
                    victim.getLocation().add(0, 1.1, 0), Particle.END_ROD, 12, 0.3, 0.4, 0.3, 0.05);
            ctx.onConditionalProc(attacker, RoundsCard.POS_AMBUSH_SNIPER);
        }

        int backstabStacks = ctx.effectiveStacks(attackerId, RoundsCard.POS_BACKSTAB);
        if (backstabStacks > 0
                && isBehindTarget(attacker, victim)
                && state.isReady(RoundsCard.POS_BACKSTAB, nowMs)) {
            state.setCooldown(RoundsCard.POS_BACKSTAB, nowMs, 3_000L, cdr, false);
            hit.flatBonus += (backstabStacks == 1 ? 3.5 : 5.0);
            state.reduceNonProtectedCooldowns(3_000L);
            spawnParticle(
                    victim.getLocation().add(0, 1.0, 0), Particle.CRIT, 12, 0.3, 0.4, 0.3, 0.1);
            ctx.onConditionalProc(attacker, RoundsCard.POS_BACKSTAB);
        }

        if (ctx.hasCard(attackerId, RoundsCard.POS_WHIFF_REWARD) && state.whiffStacks > 0) {
            int stacks = Math.min(2, state.whiffStacks);
            hit.multiplier += stacks * 0.15;
            state.whiffStacks = 0;
            ctx.onConditionalProc(attacker, RoundsCard.POS_WHIFF_REWARD);
        }

        if (ctx.hasCard(attackerId, RoundsCard.POS_EDGE_LORD)) {
            double edge = ctx.arena().distanceToEdge(victim.getLocation());
            if (edge < 8.0) {
                hit.knockbackMultiplier *= 1.0 + 0.5 * (1.0 - edge / 8.0);
            }
        }

        int longshotStacks = ctx.effectiveStacks(attackerId, RoundsCard.POS_LONGSHOT);
        if (longshotStacks > 0 && hit.distance >= 12.0) {
            hit.multiplier += (longshotStacks == 1 ? 0.25 : 0.40);
            attacker.addPotionEffect(
                    new PotionEffect(PotionEffectType.SPEED, 30, 0, true, false, true));
            ctx.onConditionalProc(attacker, RoundsCard.POS_LONGSHOT);
        }

        int pointBlankStacks = ctx.effectiveStacks(attackerId, RoundsCard.POS_POINT_BLANK);
        if (pointBlankStacks > 0 && hit.distance <= 3.5) {
            hit.multiplier += (pointBlankStacks == 1 ? 0.20 : 0.32);
            hit.shieldBreak = true;
            ctx.onConditionalProc(attacker, RoundsCard.POS_POINT_BLANK);
        }

        int highGroundStacks = ctx.effectiveStacks(attackerId, RoundsCard.POS_HIGH_GROUND);
        if (highGroundStacks > 0
                && attacker.getLocation().getY() - victim.getLocation().getY() >= 1.5
                && state.isReady(RoundsCard.POS_HIGH_GROUND, nowMs)) {
            state.setCooldown(RoundsCard.POS_HIGH_GROUND, nowMs, 1_500L, cdr, false);
            hit.flatBonus += (highGroundStacks == 1 ? 1.5 : 2.5);
            hit.knockbackMultiplier *= 1.15;
            ctx.onConditionalProc(attacker, RoundsCard.POS_HIGH_GROUND);
        }

        if (ctx.hasCard(attackerId, RoundsCard.POS_SHADOW_STEP)
                && (nowMs <= state.invisibleUntilMs || nowMs <= state.dashBuffUntilMs)
                && state.isReady(RoundsCard.POS_SHADOW_STEP, nowMs)) {
            state.setCooldown(RoundsCard.POS_SHADOW_STEP, nowMs, 4_000L, cdr, false);
            hit.flatBonus += 4.0;
            ctx.applyDarkness(victim, 12);
            spawnParticle(
                    victim.getLocation().add(0, 1.0, 0), Particle.SMOKE, 10, 0.3, 0.4, 0.3, 0.05);
            ctx.onConditionalProc(attacker, RoundsCard.POS_SHADOW_STEP);
        }

        if (ctx.hasCard(attackerId, RoundsCard.POS_TUNNEL_VISION)) {
            UUID victimId = victim.getUniqueId();
            if (state.tunnelTarget != null
                    && state.tunnelTarget.equals(victimId)
                    && nowMs - state.tunnelLastHitMs <= 3_500L) {
                state.tunnelStacks = Math.min(3, state.tunnelStacks + 1);
                hit.multiplier += state.tunnelStacks * 0.15;
            } else {
                if (state.tunnelTarget != null) {
                    attacker.addPotionEffect(
                            new PotionEffect(PotionEffectType.SLOWNESS, 30, 0, true, false, true));
                }
                state.tunnelStacks = 1;
            }
            state.tunnelTarget = victimId;
            state.tunnelLastHitMs = nowMs;
        }
    }

    /** Post-hit status application, elemental reaction chains, and target-swap mobility. */
    void onPostHit(
            Player attacker,
            Player victim,
            boolean melee,
            boolean projectile,
            boolean isCrit,
            boolean isCryoOrb,
            boolean isFlameBow,
            float bowForce) {
        if (attacker == null || victim == null) return;
        if (!ctx.isFighting(attacker) || !ctx.isFighting(victim)) return;

        UUID attackerId = attacker.getUniqueId();
        RoundsFighterState state = ctx.state(attackerId);
        if (state == null) return;

        long nowMs = ctx.nowMs();
        double cdr = ctx.playerCdr(attackerId);

        // 1. Elemental status applications (bow shots require >= MIN_BOW_FORCE).
        if (ctx.hasCard(attackerId, RoundsCard.EL_PYRO_SKIN)
                && melee
                && attacker.getFireTicks() > 0) {
            victim.setFireTicks(Math.max(victim.getFireTicks(), 60));
        }

        int igniteStacks = ctx.effectiveStacks(attackerId, RoundsCard.EL_IGNITE_CRIT);
        boolean ignitedByCrit = false;
        if (igniteStacks > 0
                && isCrit
                && (!projectile || bowForce >= RoundsBalance.MIN_BOW_FORCE)
                && state.isReady(RoundsCard.EL_IGNITE_CRIT, nowMs)) {
            state.setCooldown(RoundsCard.EL_IGNITE_CRIT, nowMs, 3_000L, cdr, false);
            victim.setFireTicks(Math.max(victim.getFireTicks(), 60));
            ignitedByCrit = true;
            if (igniteStacks >= 2) {
                ctx.dealAbilityDamage(attacker, victim, 1.5, "fire", false);
            }
            spawnParticle(
                    victim.getLocation().add(0, 1.0, 0), Particle.FLAME, 10, 0.3, 0.4, 0.3, 0.04);
            ctx.onConditionalProc(attacker, RoundsCard.EL_IGNITE_CRIT);
        }

        int venomStacks = ctx.effectiveStacks(attackerId, RoundsCard.EL_VENOM_TIPS);
        if (ctx.isFighting(victim)
                && venomStacks > 0
                && projectile
                && bowForce >= RoundsBalance.MIN_BOW_FORCE
                && state.isReady(RoundsCard.EL_VENOM_TIPS, nowMs)) {
            state.setCooldown(RoundsCard.EL_VENOM_TIPS, nowMs, 3_500L, cdr, false);
            PotionEffectType dot =
                    venomStacks >= 2 ? PotionEffectType.WITHER : PotionEffectType.POISON;
            victim.addPotionEffect(new PotionEffect(dot, 50, 0, true, true, true));
            spawnParticle(
                    victim.getLocation().add(0, 1.0, 0), Particle.WITCH, 8, 0.25, 0.4, 0.25, 0.02);
            ctx.onConditionalProc(attacker, RoundsCard.EL_VENOM_TIPS);
        }

        // 2. Elemental reactions.
        boolean validFlameBow = isFlameBow && bowForce >= RoundsBalance.MIN_BOW_FORCE;
        boolean ignitedThisHit =
                validFlameBow
                        || (melee
                                && attacker.getFireTicks() > 0
                                && ctx.hasCard(attackerId, RoundsCard.EL_PYRO_SKIN))
                        || ignitedByCrit;

        if (ctx.isFighting(victim)
                && ctx.hasCard(attackerId, RoundsCard.EL_THERMAL_SHOCK)
                && state.isReady(RoundsCard.EL_THERMAL_SHOCK, nowMs)
                && ((isCryoOrb && victim.getFireTicks() > 0)
                        || (ignitedThisHit && victim.hasPotionEffect(PotionEffectType.SLOWNESS)))) {
            state.setCooldown(RoundsCard.EL_THERMAL_SHOCK, nowMs, 3_500L, cdr, false);
            victim.setFireTicks(0);
            victim.removePotionEffect(PotionEffectType.SLOWNESS);
            ctx.dealAbilityDamage(attacker, victim, 4.0, "magic", false);
            if (ctx.isFighting(victim)) {
                applyKnockbackPulse(attacker, victim, 0.65, 0.28);
            }

            Location vLoc = victim.getLocation().add(0, 1.0, 0);
            spawnParticle(vLoc, Particle.FLAME, 12, 0.35, 0.4, 0.35, 0.05);
            spawnParticle(vLoc, Particle.SNOWFLAKE, 12, 0.35, 0.4, 0.35, 0.05);
            victim.getWorld()
                    .playSound(victim.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.5f);

            ctx.sendActionBar(attacker, I18n.tr("rounds.proc.thermal_shock"));
            ctx.onElementalReaction(attacker, victim, "thermal");
            ctx.onConditionalProc(attacker, RoundsCard.EL_THERMAL_SHOCK);
        }

        if (ctx.isFighting(victim)
                && ctx.hasCard(attackerId, RoundsCard.EL_TOXIC_IGNITE)
                && state.isReady(RoundsCard.EL_TOXIC_IGNITE, nowMs)
                && (victim.hasPotionEffect(PotionEffectType.POISON)
                        || victim.hasPotionEffect(PotionEffectType.WITHER))
                && (validFlameBow || victim.getFireTicks() > 0)) {
            state.setCooldown(RoundsCard.EL_TOXIC_IGNITE, nowMs, 4_000L, cdr, false);
            victim.removePotionEffect(PotionEffectType.POISON);
            victim.removePotionEffect(PotionEffectType.WITHER);
            ctx.dealAbilityDamage(attacker, victim, 4.5, "magic", false);

            Location cloudLoc = victim.getLocation();
            spawnParticle(cloudLoc.clone().add(0, 0.8, 0), Particle.WITCH, 20, 1.2, 0.5, 1.2, 0.04);
            spawnParticle(cloudLoc.clone().add(0, 0.8, 0), Particle.FLAME, 12, 1.0, 0.4, 1.0, 0.04);
            cloudLoc.getWorld().playSound(cloudLoc, Sound.ENTITY_SPLASH_POTION_BREAK, 0.9f, 0.8f);
            for (Player foe : ctx.aliveFighters()) {
                if (foe.equals(attacker) || foe.equals(victim)) continue;
                if (!foe.getWorld().equals(cloudLoc.getWorld())) continue;
                if (foe.getLocation().distanceSquared(cloudLoc) <= 2.5 * 2.5) {
                    ctx.dealAbilityDamage(attacker, foe, 1.0, "magic", false);
                }
            }

            ctx.onElementalReaction(attacker, victim, "toxic");
            ctx.onConditionalProc(attacker, RoundsCard.EL_TOXIC_IGNITE);
        }

        if (ctx.isFighting(victim)
                && ctx.hasCard(attackerId, RoundsCard.EL_CONDUCTOR)
                && state.isReady(RoundsCard.EL_CONDUCTOR, nowMs)
                && (victim.hasPotionEffect(PotionEffectType.GLOWING)
                        || victim.hasPotionEffect(PotionEffectType.SLOWNESS))) {
            state.setCooldown(RoundsCard.EL_CONDUCTOR, nowMs, 3_500L, cdr, false);
            triggerConductor(attacker, victim);
            ctx.onElementalReaction(attacker, victim, "lightning");
            ctx.onConditionalProc(attacker, RoundsCard.EL_CONDUCTOR);
        }

        // 3. Flank Speed target-swap reward.
        if (ctx.hasCard(attackerId, RoundsCard.POS_FLANK_SPEED)) {
            UUID victimId = victim.getUniqueId();
            if (state.flankLastTarget != null
                    && !state.flankLastTarget.equals(victimId)
                    && nowMs - state.flankLastHitMs <= 4_000L
                    && state.isReady(RoundsCard.POS_FLANK_SPEED, nowMs)) {
                state.setCooldown(RoundsCard.POS_FLANK_SPEED, nowMs, 4_000L, cdr, false);
                attacker.addPotionEffect(
                        new PotionEffect(PotionEffectType.SPEED, 60, 1, true, false, true));
                ctx.grantAbsorption(attacker, 2.0, 60);
                ctx.onConditionalProc(attacker, RoundsCard.POS_FLANK_SPEED);
            }
            state.flankLastTarget = victimId;
            state.flankLastHitMs = nowMs;
        }
    }

    /** Callback fired on elemental reactions for EL_STORM_CALLER and EL_PLAGUE_SPREAD. */
    void onElementalReactionTrigger(Player attacker, Player victim, String statusTag) {
        if (attacker == null || victim == null || !ctx.isFighting(attacker)) return;
        UUID attackerId = attacker.getUniqueId();
        RoundsFighterState state = ctx.state(attackerId);
        if (state == null) return;

        long nowMs = ctx.nowMs();
        double cdr = ctx.playerCdr(attackerId);

        if (ctx.hasCard(attackerId, RoundsCard.EL_STORM_CALLER)
                && state.isReady(RoundsCard.EL_STORM_CALLER, nowMs)) {
            state.setCooldown(RoundsCard.EL_STORM_CALLER, nowMs, 6_000L, cdr, false);
            Location strikeLoc = victim.getLocation().clone();
            spawnParticle(
                    strikeLoc.clone().add(0, 0.25, 0),
                    Particle.ELECTRIC_SPARK,
                    16,
                    0.8,
                    0.15,
                    0.8,
                    0.04);
            BukkitTask task =
                    Bukkit.getScheduler()
                            .runTaskLater(
                                    ctx.plugin(),
                                    () -> {
                                        if (!ctx.isFighting(attacker)) return;
                                        World w = strikeLoc.getWorld();
                                        if (w == null) return;
                                        w.strikeLightningEffect(strikeLoc);
                                        for (Player enemy : ctx.aliveFighters()) {
                                            if (enemy.equals(attacker)) continue;
                                            if (!enemy.getWorld().equals(w)) continue;
                                            if (enemy.getLocation().distanceSquared(strikeLoc)
                                                    <= 3.0 * 3.0) {
                                                ctx.dealAbilityDamage(
                                                        attacker, enemy, 3.0, "magic", false);
                                                if (ctx.isFighting(enemy)) {
                                                    Vector vel = enemy.getVelocity();
                                                    enemy.setVelocity(
                                                            new Vector(
                                                                    vel.getX(),
                                                                    Math.max(vel.getY(), 0.0)
                                                                            + 0.32,
                                                                    vel.getZ()));
                                                }
                                            }
                                        }
                                    },
                                    10L);
            ctx.trackTask(task);
            ctx.onConditionalProc(attacker, RoundsCard.EL_STORM_CALLER);
        }

        if (ctx.hasCard(attackerId, RoundsCard.EL_PLAGUE_SPREAD)
                && state.isReady(RoundsCard.EL_PLAGUE_SPREAD, nowMs)) {
            boolean spreadSlow =
                    victim.hasPotionEffect(PotionEffectType.SLOWNESS)
                            || "thermal".equals(statusTag);
            boolean spreadPoison =
                    victim.hasPotionEffect(PotionEffectType.POISON)
                            || victim.hasPotionEffect(PotionEffectType.WITHER)
                            || "toxic".equals(statusTag);
            boolean spreadFire =
                    victim.getFireTicks() > 0
                            || "thermal".equals(statusTag)
                            || "toxic".equals(statusTag);
            triggerPlagueSpread(
                    attacker,
                    state,
                    victim,
                    victim.getLocation(),
                    spreadSlow,
                    spreadPoison,
                    spreadFire,
                    false,
                    nowMs,
                    cdr);
        }
    }

    /** Projectile miss hook for EL_FROST_TRAIL and POS_WHIFF_REWARD. */
    void onProjectileMiss(
            Player shooter,
            Location hitLoc,
            Projectile proj,
            boolean isSideShot,
            boolean isCryoOrb,
            float bowForce) {
        if (shooter == null || hitLoc == null || !ctx.isFighting(shooter)) return;
        if (isSideShot || isCryoOrb || bowForce < RoundsBalance.MIN_BOW_FORCE) return;

        UUID shooterId = shooter.getUniqueId();
        RoundsFighterState state = ctx.state(shooterId);
        if (state == null) return;

        long nowMs = ctx.nowMs();
        double cdr = ctx.playerCdr(shooterId);

        if (ctx.hasCard(shooterId, RoundsCard.EL_FROST_TRAIL)) {
            applyFrostTrail(shooterId, hitLoc, nowMs);
        }

        if (ctx.hasCard(shooterId, RoundsCard.POS_WHIFF_REWARD)
                && hitLoc.getWorld() != null
                && hitLoc.getWorld().equals(shooter.getWorld())
                && hitLoc.distanceSquared(shooter.getLocation()) >= 6.0 * 6.0
                && state.isReady(RoundsCard.POS_WHIFF_REWARD, nowMs)) {
            state.setCooldown(RoundsCard.POS_WHIFF_REWARD, nowMs, 2_500L, cdr, false);
            spawnParticle(hitLoc, Particle.ELECTRIC_SPARK, 18, 0.9, 0.5, 0.9, 0.08);
            spawnParticle(hitLoc, Particle.END_ROD, 10, 0.6, 0.4, 0.6, 0.04);
            hitLoc.getWorld().playSound(hitLoc, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.7f, 1.6f);
            for (Player enemy : ctx.aliveFighters()) {
                if (enemy.equals(shooter)) continue;
                if (!enemy.getWorld().equals(hitLoc.getWorld())) continue;
                if (enemy.getLocation().distanceSquared(hitLoc) <= 2.5 * 2.5) {
                    ctx.dealAbilityDamage(shooter, enemy, 2.5, "magic", false);
                }
            }
            state.whiffStacks = Math.min(2, state.whiffStacks + 1);
            ctx.onConditionalProc(shooter, RoundsCard.POS_WHIFF_REWARD);
        }
    }

    /** Mobility or heavy hit hook spawning a POS_CLONE_DODGE decoy. */
    void onMobilityOrBigHit(Player player) {
        if (player == null || !ctx.isFighting(player)) return;
        UUID id = player.getUniqueId();
        if (!ctx.hasCard(id, RoundsCard.POS_CLONE_DODGE)) return;
        RoundsFighterState state = ctx.state(id);
        if (state == null) return;

        long nowMs = ctx.nowMs();
        if (!state.isReady(RoundsCard.POS_CLONE_DODGE, nowMs)) return;

        state.setCooldown(RoundsCard.POS_CLONE_DODGE, nowMs, 7_000L, ctx.playerCdr(id), false);
        Location at = player.getLocation().clone();
        decoys.add(new Decoy(id, at, nowMs + 5_000L));
        spawnParticle(at.clone().add(0, 1.0, 0), Particle.PORTAL, 16, 0.35, 0.5, 0.35, 0.4);
        player.getWorld().playSound(at, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 0.8f, 1.2f);
        ctx.onConditionalProc(player, RoundsCard.POS_CLONE_DODGE);
    }

    /** Death-nearby hook triggering EL_PLAGUE_SPREAD for owners within 7 blocks. */
    void onDeathNearby(
            Player dead,
            Location deathLoc,
            boolean wasBurning,
            boolean wasPoisoned,
            boolean wasSlowed,
            Player killer) {
        if (dead == null || deathLoc == null) return;
        World w = deathLoc.getWorld();
        if (w == null) return;

        long nowMs = ctx.nowMs();
        for (Player owner : ctx.aliveFighters()) {
            if (owner.equals(dead)) continue;
            UUID ownerId = owner.getUniqueId();
            if (!ctx.hasCard(ownerId, RoundsCard.EL_PLAGUE_SPREAD)) continue;
            RoundsFighterState ownerState = ctx.state(ownerId);
            if (ownerState == null || !ownerState.isReady(RoundsCard.EL_PLAGUE_SPREAD, nowMs)) {
                continue;
            }
            if (!owner.getWorld().equals(w)) continue;
            if (owner.getLocation().distanceSquared(deathLoc) > 49.0) continue;

            triggerPlagueSpread(
                    owner,
                    ownerState,
                    dead,
                    deathLoc,
                    wasSlowed,
                    wasPoisoned,
                    wasBurning,
                    true,
                    nowMs,
                    ctx.playerCdr(ownerId));
        }
    }

    void clearRound() {
        decoys.clear();
        closeEnemySinceMs.clear();
        lastDecoyTickMs = -1L;
    }

    // ── Tick Helpers ──────────────────────────────────────────────────────────

    private void tickStaticCharge(Player p, UUID id, RoundsFighterState state) {
        if (!ctx.hasCard(id, RoundsCard.EL_STATIC_CHARGE)) return;
        if (state.staticCharged) {
            spawnParticle(
                    p.getLocation().add(0, 1.0, 0),
                    Particle.ELECTRIC_SPARK,
                    3,
                    0.3,
                    0.4,
                    0.3,
                    0.02);
        } else if (p.isSprinting()) {
            state.sprintTicks += 2;
            if (state.sprintTicks >= 40) {
                state.staticCharged = true;
                state.sprintTicks = 0;
                spawnParticle(
                        p.getLocation().add(0, 1.0, 0),
                        Particle.ELECTRIC_SPARK,
                        12,
                        0.4,
                        0.5,
                        0.4,
                        0.05);
                p.getWorld()
                        .playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.8f);
            }
        } else {
            state.sprintTicks = 0;
        }
    }

    private void tickPyroSkin(Player p, UUID id) {
        if (ctx.hasCard(id, RoundsCard.EL_PYRO_SKIN) && p.getFireTicks() > 0) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 25, 1, true, false, true));
            spawnParticle(
                    p.getLocation().add(0, 0.9, 0), Particle.FLAME, 4, 0.35, 0.45, 0.35, 0.02);
        }
    }

    private void tickFrostCurse(Player p, UUID id, long nowMs) {
        if (!ctx.hasCard(id, RoundsCard.EL_FROST_CURSE)) return;
        Location center = p.getLocation();
        World w = center.getWorld();
        if (w == null) return;

        double baseAngle = (nowMs / 120.0) % (Math.PI * 2.0);
        for (int i = 0; i < 6; i++) {
            double angle = baseAngle + (Math.PI * 2.0 * i) / 6.0;
            double x = center.getX() + Math.cos(angle) * FROST_CURSE_RADIUS;
            double z = center.getZ() + Math.sin(angle) * FROST_CURSE_RADIUS;
            w.spawnParticle(Particle.SNOWFLAKE, x, center.getY() + 0.25, z, 1, 0, 0, 0, 0.0);
        }

        double maxDistSq = FROST_CURSE_RADIUS * FROST_CURSE_RADIUS;
        for (Player enemy : ctx.aliveFighters()) {
            if (enemy.equals(p) || !enemy.getWorld().equals(w)) continue;
            if (enemy.getLocation().distanceSquared(center) <= maxDistSq) {
                PotionEffect current = enemy.getPotionEffect(PotionEffectType.SLOWNESS);
                if (current == null
                        || (current.getAmplifier() == 0 && current.getDuration() <= 15)) {
                    enemy.addPotionEffect(
                            new PotionEffect(PotionEffectType.SLOWNESS, 25, 0, true, false, true));
                }
            }
        }
    }

    private void tickSneakAndParry(Player p, UUID id, RoundsFighterState state, long nowMs) {
        boolean sneaking = p.isSneaking();
        boolean hasParry = ctx.hasCard(id, RoundsCard.POS_SHIFT_PARRY);

        if (ctx.hasCard(id, RoundsCard.POS_CRAB_STANCE) && sneaking && !p.isBlocking()) {
            p.addPotionEffect(
                    new PotionEffect(PotionEffectType.RESISTANCE, 25, 0, true, false, true));
        }

        if (sneaking && !state.wasSneaking) {
            if (nowMs >= state.parryLockoutUntilMs) {
                state.lastSneakPressMs = nowMs;
                if (hasParry && state.isReady(RoundsCard.POS_SHIFT_PARRY, nowMs)) {
                    spawnParticle(
                            p.getLocation().add(0, 1.15, 0),
                            Particle.END_ROD,
                            3,
                            0.2,
                            0.2,
                            0.2,
                            0.01);
                }
            }
        } else if (!sneaking && state.wasSneaking) {
            if (hasParry && state.lastSneakPressMs > 0L) {
                state.parryLockoutUntilMs =
                        Math.max(state.parryLockoutUntilMs, nowMs + PARRY_LOCKOUT_MS);
            }
            state.lastSneakPressMs = 0L;
        }

        state.wasSneaking = sneaking;
    }

    private void tickAmbushSniper(Player p, UUID id, RoundsFighterState state, long nowMs) {
        if (!ctx.hasCard(id, RoundsCard.POS_AMBUSH_SNIPER)) return;
        Location loc = p.getLocation();
        if (state.lastMoveLoc == null || !loc.getWorld().equals(state.lastMoveLoc.getWorld())) {
            state.lastMoveLoc = loc.clone();
            state.stillSinceMs = nowMs;
            return;
        }
        double dx = loc.getX() - state.lastMoveLoc.getX();
        double dz = loc.getZ() - state.lastMoveLoc.getZ();
        if (dx * dx + dz * dz < 0.08 * 0.08) {
            if (state.stillSinceMs == 0L) {
                state.stillSinceMs = nowMs;
            }
            if (nowMs - state.stillSinceMs >= 1_500L) {
                state.ambushBuffUntilMs = nowMs + 2_500L;
                spawnParticle(
                        loc.clone().add(0, 1.0, 0), Particle.END_ROD, 2, 0.25, 0.35, 0.25, 0.01);
            }
        } else {
            state.lastMoveLoc = loc.clone();
            state.stillSinceMs = nowMs;
        }
    }

    private void tickPersonalSpace(
            Player p, UUID id, RoundsFighterState state, long nowMs, double cdr) {
        if (!ctx.hasCard(id, RoundsCard.POS_PERSONAL_SPACE)) {
            closeEnemySinceMs.remove(id);
            return;
        }

        Location pLoc = p.getLocation();
        World w = pLoc.getWorld();
        if (w == null) return;

        List<Player> inOuter = new ArrayList<>();
        boolean anyClose = false;
        double outerSq = PERSONAL_SPACE_OUTER_RADIUS * PERSONAL_SPACE_OUTER_RADIUS;
        double closeSq = PERSONAL_SPACE_CLOSE_RADIUS * PERSONAL_SPACE_CLOSE_RADIUS;

        for (Player enemy : ctx.aliveFighters()) {
            if (enemy.equals(p) || !enemy.getWorld().equals(w)) continue;
            double distSq = enemy.getLocation().distanceSquared(pLoc);
            if (distSq <= outerSq) {
                inOuter.add(enemy);
                if (distSq <= closeSq) {
                    anyClose = true;
                }
            }
        }

        if (anyClose) {
            closeEnemySinceMs.putIfAbsent(id, nowMs);
        } else {
            closeEnemySinceMs.remove(id);
        }

        if (!state.isReady(RoundsCard.POS_PERSONAL_SPACE, nowMs)) return;

        long closeDuration = anyClose ? nowMs - closeEnemySinceMs.getOrDefault(id, nowMs) : 0L;
        if (inOuter.size() >= 2 || (anyClose && closeDuration >= PERSONAL_SPACE_CLOSE_MS)) {
            state.setCooldown(RoundsCard.POS_PERSONAL_SPACE, nowMs, 5_500L, cdr, false);
            closeEnemySinceMs.remove(id);

            for (Player enemy : inOuter) {
                Vector push = enemy.getLocation().toVector().subtract(pLoc.toVector()).setY(0.0);
                if (push.lengthSquared() < 1e-6) {
                    push = new Vector(1.0, 0.0, 0.0);
                } else {
                    push.normalize();
                }
                push.multiply(0.85).setY(0.25);
                ctx.dealAbilityDamage(p, enemy, 2.5, "magic", false);
                if (ctx.isFighting(enemy)) {
                    enemy.setVelocity(push);
                    ctx.tagKnockback(enemy, p, 0.85);
                }
            }

            spawnParticle(pLoc.clone().add(0, 1.0, 0), Particle.CLOUD, 18, 1.2, 0.3, 1.2, 0.08);
            w.playSound(pLoc, Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 1.4f);
            ctx.onConditionalProc(p, RoundsCard.POS_PERSONAL_SPACE);
        }
    }

    private void tickDecoys(long nowMs) {
        double triggerDistSq = DECOY_TRIGGER_RADIUS * DECOY_TRIGGER_RADIUS;
        Iterator<Decoy> it = decoys.iterator();
        while (it.hasNext()) {
            Decoy decoy = it.next();
            if (nowMs >= decoy.untilMs()) {
                it.remove();
                continue;
            }
            Player owner = ctx.player(decoy.owner());
            if (owner == null || !ctx.isFighting(owner)) {
                it.remove();
                continue;
            }
            Location at = decoy.at();
            World w = at.getWorld();
            if (w == null) {
                it.remove();
                continue;
            }

            spawnParticle(at.clone().add(0, 1.0, 0), Particle.SMOKE, 4, 0.25, 0.5, 0.25, 0.01);
            spawnParticle(at.clone().add(0, 1.0, 0), Particle.PORTAL, 6, 0.3, 0.5, 0.3, 0.2);

            for (Player enemy : ctx.aliveFighters()) {
                if (enemy.getUniqueId().equals(decoy.owner()) || !enemy.getWorld().equals(w)) {
                    continue;
                }
                if (enemy.getLocation().distanceSquared(at) <= triggerDistSq) {
                    it.remove();
                    ctx.dealAbilityDamage(owner, enemy, 3.0, "magic", false);
                    if (ctx.isFighting(enemy)) {
                        ctx.applyDarkness(enemy, 14);
                    }
                    spawnParticle(
                            at.clone().add(0, 1.0, 0), Particle.CLOUD, 12, 0.4, 0.4, 0.4, 0.06);
                    w.playSound(at, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.4f);
                    ctx.onConditionalProc(owner, RoundsCard.POS_CLONE_DODGE);
                    break;
                }
            }
        }
    }

    // ── Combat & Reaction Helpers ─────────────────────────────────────────────

    private void triggerConductor(Player attacker, Player victim) {
        Location origin = victim.getLocation();
        World w = origin.getWorld();
        if (w == null) return;

        List<Player> candidates = new ArrayList<>();
        for (Player other : ctx.aliveFighters()) {
            if (other.equals(attacker) || other.equals(victim)) continue;
            if (!other.getWorld().equals(w)) continue;
            if (other.getLocation().distanceSquared(origin) <= 49.0) {
                candidates.add(other);
            }
        }
        candidates.sort(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(origin)));

        if (!candidates.isEmpty()) {
            Location from = victim.getEyeLocation();
            int limit = Math.min(2, candidates.size());
            for (int i = 0; i < limit; i++) {
                Player target = candidates.get(i);
                spawnArcParticles(from, target.getEyeLocation(), Particle.ELECTRIC_SPARK);
                ctx.dealAbilityDamage(attacker, target, 3.0, "lightning", false);
            }
        } else {
            spawnParticle(
                    victim.getLocation().add(0, 1.0, 0),
                    Particle.ELECTRIC_SPARK,
                    14,
                    0.35,
                    0.5,
                    0.35,
                    0.06);
            ctx.dealAbilityDamage(attacker, victim, 2.0, "lightning", false);
        }
        w.playSound(origin, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.5f, 1.6f);
    }

    private void triggerPlagueSpread(
            Player owner,
            RoundsFighterState ownerState,
            Player sourcePlayer,
            Location center,
            boolean spreadSlow,
            boolean spreadPoison,
            boolean spreadFire,
            boolean healWithoutSpreadTarget,
            long nowMs,
            double cdr) {
        World w = center.getWorld();
        if (w == null) return;

        Player nearest = null;
        double bestDistSq = 49.0;
        for (Player other : ctx.aliveFighters()) {
            if (other.equals(owner) || other.equals(sourcePlayer)) continue;
            if (!other.getWorld().equals(w)) continue;
            double distSq = other.getLocation().distanceSquared(center);
            if (distSq <= bestDistSq) {
                bestDistSq = distSq;
                nearest = other;
            }
        }

        if (nearest == null && !healWithoutSpreadTarget) return;

        ownerState.setCooldown(RoundsCard.EL_PLAGUE_SPREAD, nowMs, 4_000L, cdr, false);
        if (nearest != null) {
            boolean spreadAny = false;
            if (spreadSlow) {
                nearest.addPotionEffect(
                        new PotionEffect(PotionEffectType.SLOWNESS, 40, 0, true, true, true));
                spreadAny = true;
            }
            if (spreadPoison) {
                nearest.addPotionEffect(
                        new PotionEffect(PotionEffectType.POISON, 50, 0, true, true, true));
                spreadAny = true;
            }
            if (spreadFire) {
                nearest.setFireTicks(Math.max(nearest.getFireTicks(), 60));
                spreadAny = true;
            }
            if (!spreadAny) {
                nearest.addPotionEffect(
                        new PotionEffect(PotionEffectType.POISON, 50, 0, true, true, true));
                nearest.addPotionEffect(
                        new PotionEffect(PotionEffectType.SLOWNESS, 40, 0, true, true, true));
            }
            spawnArcParticles(
                    center.clone().add(0, 1.0, 0), nearest.getEyeLocation(), Particle.WITCH);
        }

        ctx.grantHeal(owner, 2.0);
        ctx.onConditionalProc(owner, RoundsCard.EL_PLAGUE_SPREAD);
    }

    private void applyFrostTrail(UUID shooterId, Location hitLoc, long nowMs) {
        RoundsArena arena = ctx.arena();
        World w = hitLoc.getWorld();
        if (w == null) return;

        int cx = hitLoc.getBlockX();
        int cz = hitLoc.getBlockZ();
        int surfaceY = findSurfaceY(w, cx, hitLoc.getBlockY(), cz);
        if (surfaceY == Integer.MIN_VALUE) return;

        record Offset(int dx, int dz, int distSq) {}
        List<Offset> offsets = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int distSq = dx * dx + dz * dz;
                if (distSq <= 4) {
                    offsets.add(new Offset(dx, dz, distSq));
                }
            }
        }
        offsets.sort(Comparator.comparingInt(Offset::distSq));

        int placed = 0;
        for (Offset off : offsets) {
            if (placed >= FROST_TRAIL_MAX_PER_PATCH) break;
            Block block = w.getBlockAt(cx + off.dx(), surfaceY, cz + off.dz());
            if (!arena.contains(block.getLocation())) continue;
            if (!block.isSolid() || !block.getRelative(0, 1, 0).isPassable()) continue;
            Material type = block.getType();
            if (type == Material.BARRIER
                    || type == Material.SLIME_BLOCK
                    || arena.isJumpPad(block)) {
                continue;
            }
            BlockData data = block.getBlockData();
            if (data instanceof Slab || data instanceof Stairs) continue;
            RoundsArena.PlacedWool wool = arena.placedWool(block);
            if (wool != null && wool.armedMine()) continue;

            arena.addTempBlock(
                    shooterId,
                    block,
                    Material.PACKED_ICE,
                    nowMs + 4_000L,
                    FROST_TRAIL_MAX_OWNED_BLOCKS);
            placed++;
        }

        if (placed > 0) {
            spawnParticle(
                    hitLoc.clone().add(0, 0.3, 0), Particle.SNOWFLAKE, 12, 0.8, 0.2, 0.8, 0.02);
        }
    }

    private static int findSurfaceY(World w, int x, int startY, int z) {
        for (int y = startY + 1; y >= startY - 2; y--) {
            Block floor = w.getBlockAt(x, y, z);
            if (floor.isSolid() && floor.getRelative(0, 1, 0).isPassable()) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static boolean isWithinFrontalCone(Player victim, Player attacker) {
        Vector look = victim.getEyeLocation().getDirection();
        Vector toAttacker =
                attacker.getEyeLocation().toVector().subtract(victim.getEyeLocation().toVector());
        if (look.lengthSquared() < 1e-6 || toAttacker.lengthSquared() < 1e-6) {
            return true;
        }
        return look.normalize().dot(toAttacker.normalize()) >= PARRY_CONE_MIN_DOT;
    }

    private static boolean isBehindTarget(Player attacker, Player victim) {
        Vector victimLook = victim.getLocation().getDirection().setY(0.0);
        Vector victimToAttacker =
                attacker.getLocation()
                        .toVector()
                        .subtract(victim.getLocation().toVector())
                        .setY(0.0);
        if (victimLook.lengthSquared() < 1e-6 || victimToAttacker.lengthSquared() < 1e-6) {
            return false;
        }
        return victimLook.normalize().dot(victimToAttacker.normalize()) < BACKSTAB_MAX_DOT;
    }

    private void applyKnockbackPulse(
            Player attacker, Player victim, double horizontalSpeed, double verticalSpeed) {
        Vector pulse =
                victim.getLocation()
                        .toVector()
                        .subtract(attacker.getLocation().toVector())
                        .setY(0.0);
        if (pulse.lengthSquared() < 1e-6) {
            pulse = attacker.getLocation().getDirection().setY(0.0);
        }
        if (pulse.lengthSquared() > 1e-6) {
            pulse.normalize().multiply(horizontalSpeed).setY(verticalSpeed);
            victim.setVelocity(victim.getVelocity().add(pulse));
            ctx.tagKnockback(victim, attacker, horizontalSpeed);
        }
    }

    private static void spawnParticle(
            Location loc,
            Particle particle,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra) {
        if (loc == null || loc.getWorld() == null) return;
        loc.getWorld().spawnParticle(particle, loc, count, offsetX, offsetY, offsetZ, extra);
    }

    private static void spawnArcParticles(Location from, Location to, Particle particle) {
        if (from == null
                || to == null
                || from.getWorld() == null
                || !from.getWorld().equals(to.getWorld())) {
            return;
        }
        Vector delta = to.toVector().subtract(from.toVector());
        int steps = Math.max(4, Math.min(16, (int) Math.ceil(delta.length() * 2.5)));
        Vector step = delta.multiply(1.0 / steps);
        Location cursor = from.clone();
        World w = from.getWorld();
        for (int i = 0; i <= steps; i++) {
            w.spawnParticle(particle, cursor, 1, 0.05, 0.05, 0.05, 0.0);
            cursor.add(step);
        }
    }
}
