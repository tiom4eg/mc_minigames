package me.petr1furious.potatominigames.games.rounds;

import org.bukkit.Location;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Per-player, per-round mutable combat state for ROUNDS, reset cleanly before every round. */
final class RoundsFighterState {
    private static final long HISTORY_RETENTION_MS = 6_000L;

    record HistoryPoint(long atMs, Location location, double health) {}

    final UUID playerId;
    final Map<RoundsCard, Long> perkIcdUntil = new HashMap<>();
    private final Set<RoundsCard> protectedCooldowns = EnumSet.noneOf(RoundsCard.class);

    final Map<UUID, Deque<RoundsBalance.TimedAmount>> burstDealtTo = new HashMap<>();
    final Deque<RoundsBalance.TimedAmount> sustainLog = new ArrayDeque<>();

    long controlImmuneUntilMs;
    long darknessImmuneUntilMs;

    boolean cheatDeathUsed;
    double shieldStamina = RoundsBalance.SHIELD_MAX_STAMINA;
    long shieldBrokenUntilMs;

    int airJumpsUsed;
    int hangTicks;
    int skyCharges;
    double groundHeat;
    long lastJumpPadMs;

    long lastSneakPressMs;
    long parryLockoutUntilMs;
    boolean wasSneaking;

    long stillSinceMs;
    Location lastMoveLoc;
    long ambushBuffUntilMs;

    int sprintTicks;
    boolean staticCharged;

    int whiffStacks;
    int resonanceStacks;
    int vampFeastStacks;
    int katanaHits;
    long katanaWindowUntilMs;

    UUID tunnelTarget;
    int tunnelStacks;
    long tunnelLastHitMs;

    UUID flankLastTarget;
    long flankLastHitMs;

    long lastDamagedMs;
    double lastDamageTaken;
    UUID lastAttacker;
    long lastAttackerMs;
    final Map<UUID, Long> recentDamagers = new HashMap<>();

    long kbTagUntilMs;
    UUID kbTagAttacker;
    double kbTagSpeed;

    long dashBuffUntilMs;
    boolean sparkArmed;
    long sparkUntilMs;

    long invisibleUntilMs;
    long lastCombatActivityMs;

    int echoUseCounter;
    int nextChaosRoll;

    String adaptiveType;
    long adaptiveUntilMs;

    RoundsCard mirroredCard;
    RoundsCard plagiarizedCard;

    final Deque<HistoryPoint> history = new ArrayDeque<>();

    long lastMineHitMs;
    long lastPitBounceMs;
    long invulnNoAttackUntilMs;

    RoundsFighterState(UUID playerId) {
        this.playerId = Objects.requireNonNull(playerId, "playerId");
    }

    void reset() {
        perkIcdUntil.clear();
        protectedCooldowns.clear();
        burstDealtTo.clear();
        sustainLog.clear();

        controlImmuneUntilMs = 0L;
        darknessImmuneUntilMs = 0L;

        cheatDeathUsed = false;
        shieldStamina = RoundsBalance.SHIELD_MAX_STAMINA;
        shieldBrokenUntilMs = 0L;

        airJumpsUsed = 0;
        hangTicks = 0;
        skyCharges = 0;
        groundHeat = 0.0;
        lastJumpPadMs = 0L;

        lastSneakPressMs = 0L;
        parryLockoutUntilMs = 0L;
        wasSneaking = false;

        stillSinceMs = 0L;
        lastMoveLoc = null;
        ambushBuffUntilMs = 0L;

        sprintTicks = 0;
        staticCharged = false;

        whiffStacks = 0;
        resonanceStacks = 0;
        vampFeastStacks = 0;
        katanaHits = 0;
        katanaWindowUntilMs = 0L;

        tunnelTarget = null;
        tunnelStacks = 0;
        tunnelLastHitMs = 0L;

        flankLastTarget = null;
        flankLastHitMs = 0L;

        lastDamagedMs = 0L;
        lastDamageTaken = 0.0;
        lastAttacker = null;
        lastAttackerMs = 0L;
        recentDamagers.clear();

        kbTagUntilMs = 0L;
        kbTagAttacker = null;
        kbTagSpeed = 0.0;

        dashBuffUntilMs = 0L;
        sparkArmed = false;
        sparkUntilMs = 0L;

        invisibleUntilMs = 0L;
        lastCombatActivityMs = 0L;

        echoUseCounter = 0;
        nextChaosRoll = 0;

        adaptiveType = null;
        adaptiveUntilMs = 0L;

        mirroredCard = null;
        plagiarizedCard = null;

        history.clear();

        lastMineHitMs = 0L;
        lastPitBounceMs = 0L;
        invulnNoAttackUntilMs = 0L;
    }

    boolean isReady(RoundsCard card, long nowMs) {
        return nowMs >= perkIcdUntil.getOrDefault(card, 0L);
    }

    void setCooldown(RoundsCard card, long nowMs, long baseMs, double cdr, boolean protectedCd) {
        if (card == null) return;
        long cd = RoundsBalance.applyCooldown(baseMs, cdr, protectedCd);
        perkIcdUntil.put(card, nowMs + cd);
        if (protectedCd) {
            protectedCooldowns.add(card);
        } else {
            protectedCooldowns.remove(card);
        }
    }

    long remainingMs(RoundsCard card, long nowMs) {
        return Math.max(0L, perkIcdUntil.getOrDefault(card, 0L) - nowMs);
    }

    void reduceNonProtectedCooldowns(long amountMs) {
        if (amountMs <= 0L) return;
        for (var entry : perkIcdUntil.entrySet()) {
            if (!protectedCooldowns.contains(entry.getKey())) {
                entry.setValue(Math.max(0L, entry.getValue() - amountMs));
            }
        }
    }

    double applyBurstCap(UUID victim, long nowMs, double dmg) {
        if (dmg <= 0.0) return 0.0;
        if (victim == null) return dmg;
        Deque<RoundsBalance.TimedAmount> window =
                burstDealtTo.computeIfAbsent(victim, unused -> new ArrayDeque<>());
        return RoundsBalance.applyBurstBudget(window, nowMs, dmg);
    }

    double applySustainCap(long nowMs, double amount) {
        return RoundsBalance.applySustainBudget(sustainLog, nowMs, amount);
    }

    boolean canControl(long nowMs) {
        return nowMs >= controlImmuneUntilMs;
    }

    void markControlled(long nowMs) {
        controlImmuneUntilMs = nowMs + RoundsBalance.CONTROL_IMMUNITY_MS;
    }

    boolean canDarken(long nowMs) {
        return nowMs >= darknessImmuneUntilMs;
    }

    void markDarkened(long nowMs) {
        darknessImmuneUntilMs = nowMs + RoundsBalance.DARKNESS_IMMUNITY_MS;
    }

    boolean isShieldBroken(long nowMs) {
        return nowMs < shieldBrokenUntilMs;
    }

    void recordDamager(UUID attacker, long nowMs) {
        if (attacker == null || attacker.equals(playerId)) return;
        lastAttacker = attacker;
        lastAttackerMs = nowMs;
        recentDamagers.put(attacker, nowMs);
    }

    List<UUID> recentAssisters(UUID killer, long nowMs, long windowMs) {
        List<UUID> assisters = new ArrayList<>();
        Iterator<Map.Entry<UUID, Long>> it = recentDamagers.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Long> entry = it.next();
            if (nowMs - entry.getValue() > windowMs) {
                it.remove();
                continue;
            }
            if (killer == null || !killer.equals(entry.getKey())) {
                assisters.add(entry.getKey());
            }
        }
        return assisters;
    }

    void recordHistory(long nowMs, Location location, double health) {
        if (location == null) return;
        while (!history.isEmpty() && nowMs - history.peekFirst().atMs() > HISTORY_RETENTION_MS) {
            history.removeFirst();
        }
        history.addLast(new HistoryPoint(nowMs, location.clone(), health));
    }

    HistoryPoint historyAtOrBefore(long targetMs) {
        HistoryPoint best = null;
        for (HistoryPoint point : history) {
            if (point.atMs() <= targetMs) {
                best = point;
            } else {
                break;
            }
        }
        return best != null ? best : history.peekFirst();
    }

    double healthLostInLast(long nowMs, long windowMs, double currentHp) {
        if (history.isEmpty() || windowMs <= 0L) return 0.0;
        long cutoff = nowMs - windowMs;
        double maxHp = -1.0;
        for (HistoryPoint point : history) {
            if (point.atMs() >= cutoff && point.atMs() <= nowMs && point.health() > maxHp) {
                maxHp = point.health();
            }
        }
        if (maxHp < 0.0) return 0.0;
        return Math.max(0.0, maxHp - currentHp);
    }

    boolean invulnerableNoAttack(long nowMs) {
        return nowMs < invulnNoAttackUntilMs;
    }
}
