package me.petr1furious.potatominigames.games.rounds;

import java.util.Deque;

/**
 * Engine-level balance guardrails and pure combat math audited to prevent snowball one-shots,
 * immortality loops, and exploit chains.
 */
final class RoundsBalance {
    static final double MAX_DAMAGE_MULTIPLIER = 2.0;
    static final double MIN_DAMAGE_MULTIPLIER = 0.4;
    static final double MAX_FLAT_BONUS = 6.5;

    static final long BURST_WINDOW_MS = 500L;
    static final double MAX_BURST_DAMAGE = 14.0;

    static final double BASE_MAX_HP = 20.0;
    static final double MIN_MAX_HP = 10.0;
    static final double MAX_MAX_HP = 34.0;
    static final double GLASS_CANNON_CAP = 12.0;

    static final double MIN_SCALE = 0.75;
    static final double MAX_SCALE = 1.40;
    static final double MIN_SPEED_MOD = -0.25;
    static final double MAX_SPEED_MOD = 0.45;

    static final long SUSTAIN_WINDOW_MS = 5_000L;
    static final double MAX_SUSTAIN_PER_WINDOW = 6.0;

    static final double MAX_PASSIVE_DR = 0.35;
    static final double MAX_KB_MULT = 1.80;
    static final double MAX_CDR = 0.35;

    static final long CONTROL_IMMUNITY_MS = 4_000L;
    static final long DARKNESS_IMMUNITY_MS = 6_000L;
    static final double AIRBORNE_MIN_HEIGHT = 1.2;
    static final float MIN_BOW_FORCE = 0.50f;
    static final double SHIELD_MAX_STAMINA = 12.0;
    static final long SHIELD_BREAK_MS = 4_000L;
    static final double BASE_KILL_HEAL = 2.0;
    static final double BOUNTY_KILL_HEAL = 4.0;
    static final int ANTI_CAMP_SECONDS = 15;
    static final int MAX_WEAPONS = 3;
    static final int STARTING_WOOL = 12;
    static final int WOOL_DECAY_SECONDS = 12;
    static final double AFFINITY_BIAS = 1.15;

    private RoundsBalance() {}

    record TimedAmount(long atMs, double amount) {}

    /** Clamps combined multiplier and flat bonus before applying to a hit. */
    static double computeHitDamage(double baseDamage, double rawMultiplier, double rawFlatBonus) {
        double mult = Math.clamp(rawMultiplier, MIN_DAMAGE_MULTIPLIER, MAX_DAMAGE_MULTIPLIER);
        double flat = Math.clamp(rawFlatBonus, -baseDamage, MAX_FLAT_BONUS);
        return Math.max(0.0, baseDamage * mult + flat);
    }

    /** Caps damage dealt by one attacker to one victim within the 500ms burst window. */
    static double applyBurstBudget(Deque<TimedAmount> window, long nowMs, double incoming) {
        if (incoming <= 0.0) return 0.0;
        prune(window, nowMs, BURST_WINDOW_MS);
        double spent = sum(window);
        double allowed = Math.max(0.0, MAX_BURST_DAMAGE - spent);
        double granted = Math.min(incoming, allowed);
        if (granted > 0.0) window.addLast(new TimedAmount(nowMs, granted));
        return granted;
    }

    /** Caps combined healing and card-granted absorption within the 5s rolling sustain window. */
    static double applySustainBudget(Deque<TimedAmount> window, long nowMs, double requested) {
        if (requested <= 0.0) return 0.0;
        prune(window, nowMs, SUSTAIN_WINDOW_MS);
        double spent = sum(window);
        double allowed = Math.max(0.0, MAX_SUSTAIN_PER_WINDOW - spent);
        double granted = Math.min(requested, allowed);
        if (granted > 0.0) window.addLast(new TimedAmount(nowMs, granted));
        return granted;
    }

    static double computeEffectiveMaxHp(double bonusHp, boolean glassCannon) {
        double raw = Math.clamp(BASE_MAX_HP + bonusHp, MIN_MAX_HP, MAX_MAX_HP);
        return glassCannon ? Math.min(raw, GLASS_CANNON_CAP) : raw;
    }

    static double clampScale(double scale) {
        return Math.clamp(scale, MIN_SCALE, MAX_SCALE);
    }

    static double clampSpeedMod(double mod) {
        return Math.clamp(mod, MIN_SPEED_MOD, MAX_SPEED_MOD);
    }

    static double clampPassiveDr(double dr) {
        return Math.clamp(dr, 0.0, MAX_PASSIVE_DR);
    }

    static double clampKnockback(double mult) {
        return Math.clamp(mult, 0.25, MAX_KB_MULT);
    }

    /** Applies CDR up to MAX_CDR, excluding protected high-impact cooldowns. */
    static long applyCooldown(long baseMs, double rawCdr, boolean protectedCooldown) {
        if (protectedCooldown || rawCdr <= 0.0) return baseMs;
        double cdr = Math.clamp(rawCdr, 0.0, MAX_CDR);
        return Math.max(250L, Math.round(baseMs * (1.0 - cdr)));
    }

    /** Audited Mace smash bonus: +1.5 dmg/block fallen, capped at +6.0 HP. */
    static double maceSmashBonus(double fallDistance) {
        if (fallDistance < 1.5) return 0.0;
        return Math.min(6.0, (fallDistance - 1.0) * 1.5);
    }

    /** Audited Meteor Slam damage: 3.0 to 6.0 based on fall height (>=3.5 blocks). */
    static double meteorDamage(double fallDistance) {
        if (fallDistance < 3.5) return 0.0;
        return Math.clamp(3.0 + (fallDistance - 3.5) * 0.6, 3.0, 6.0);
    }

    private static void prune(Deque<TimedAmount> window, long nowMs, long spanMs) {
        while (!window.isEmpty() && nowMs - window.peekFirst().atMs() > spanMs) {
            window.removeFirst();
        }
    }

    private static double sum(Deque<TimedAmount> window) {
        double total = 0.0;
        for (TimedAmount entry : window) total += entry.amount();
        return total;
    }
}
