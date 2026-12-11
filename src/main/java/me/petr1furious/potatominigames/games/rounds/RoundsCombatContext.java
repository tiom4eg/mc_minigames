package me.petr1furious.potatominigames.games.rounds;

import net.kyori.adventure.text.Component;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;

import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Shared runtime contract connecting the four card packs (weapons, airborne/physics,
 * elemental/stance, blood/meta) to the active ROUNDS match session.
 */
interface RoundsCombatContext {
    org.bukkit.plugin.Plugin plugin();

    World world();

    RoundsArena arena();

    RoundsMode mode();

    RoundsMutator activeMutator();

    Random random();

    long nowMs();

    long roundElapsedMs();

    boolean isFighting(Player player);

    List<Player> aliveFighters();

    Player player(UUID id);

    RoundsDraftEngine.PlayerDeck deck(UUID id);

    RoundsFighterState state(UUID id);

    RoundsStandings standings();

    /** Owned stacks plus any temporary Mirror or Plagiarism card for the round. */
    int effectiveStacks(UUID id, RoundsCard card);

    default boolean hasCard(UUID id, RoundsCard card) {
        return effectiveStacks(id, card) > 0;
    }

    double playerCdr(UUID id);

    boolean isAirborne(Player player);

    boolean inProcDamage();

    /**
     * Applies guarded proc/ability damage: enforces re-entrancy protection, adaptive armor, and the
     * 500ms burst cap. Returns actual damage dealt.
     */
    double dealAbilityDamage(
            Player attacker, Player victim, double amount, String damageType, boolean ignoreArmor);

    /** Applies healing under the 5s sustain cap, Blood Pact limit, and Sanguine Shield overflow. */
    double grantHeal(Player player, double amount);

    /** Applies temporary absorption under the 5s sustain cap. */
    double grantAbsorption(Player player, double amount, int durationTicks);

    /** Applies Slowness/Web/Freeze-class control respecting 4s diminishing immunity. */
    boolean applyControl(Player victim, PotionEffect effect);

    /** Applies Darkness respecting 6s diminishing immunity. */
    boolean applyDarkness(Player victim, int durationTicks);

    /** Tags victim for Wall Slam collision detection over the next 800ms. */
    void tagKnockback(Player victim, Player attacker, double horizontalSpeed);

    /** Notifies META_RESONANCE when any conditional card triggers. */
    void onConditionalProc(Player player, RoundsCard card);

    /** Notifies EL_STORM_CALLER and EL_PLAGUE_SPREAD on elemental reactions. */
    void onElementalReaction(Player attacker, Player victim, String statusTag);

    /** Notifies META_SYNERGY_SPARK and POS_SHADOW_STEP on non-ground mobility triggers. */
    void onMobilityTrigger(Player player);

    /** Notifies deterministic META_ECHO on active weapon/gadget usage (every 3rd use). */
    void onActiveGadgetUsed(Player player, RoundsCard card, long baseCooldownMs);

    /** Hides armor/held items from opponents for brief stealth (W_BLINK_DAGGER). */
    void maskEquipment(Player player, int durationTicks);

    /** Immediately restores masked equipment (e.g., when stripped by META_DISPELLER). */
    void unmaskEquipment(Player player);

    /** True when META_PLAGIARISM found no eligible target perk and uses its +2 HP fallback. */
    boolean hasPlagiarismFallback(UUID id);

    /** Notifies non-DoT self-damage (e.g., Blood Axe) for BLD_BERSERK_TEMPO. */
    void notifySelfNonDotHit(Player player, double amount);

    /** Notifies explosion center for PHY_MAGNET_PULL. */
    void notifyExplosionPull(Player attacker, Location center);

    /** Recomputes player attributes (HP, scale, speed, gravity, jump, reach, KB resist). */
    void refreshAttributes(Player player);

    /** Safely teleports player inside arena and active world border. */
    void safeTeleport(Player player, Location target);

    void sendActionBar(Player player, Component message);

    void trackTask(BukkitTask task);

    void trackEntity(Entity entity);

    /** Mutable damage calculation accumulator shared across packs on each direct hit. */
    final class HitCalculation {
        final Player attacker;
        final Player victim;
        double baseDamage;
        final String damageType;
        final boolean melee;
        final boolean projectile;
        final double distance;
        double multiplier = 1.0;
        double flatBonus = 0.0;
        double armorIgnoreFraction = 0.0;
        double knockbackMultiplier = 1.0;
        boolean shieldBreak = false;

        HitCalculation(
                Player attacker,
                Player victim,
                double baseDamage,
                String damageType,
                boolean melee,
                boolean projectile,
                double distance) {
            this.attacker = attacker;
            this.victim = victim;
            this.baseDamage = baseDamage;
            this.damageType = damageType;
            this.melee = melee;
            this.projectile = projectile;
            this.distance = distance;
        }
    }
}
