package me.petr1furious.potatominigames.games.rounds;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Pure Java match standings, kill/bounty scoring, and underdog detection for ROUNDS. */
final class RoundsStandings {
    private static final class PlayerStats {
        int matchPoints;
        int roundWins;
        int totalKills;
        int roundKills;
        int roundKillPoints;
        double totalDamageDealt;
        boolean eliminated;
        int eliminationOrder;
    }

    private final RoundsMode mode;
    private final Map<UUID, PlayerStats> stats = new LinkedHashMap<>();
    private final Set<UUID> roundParticipants = new LinkedHashSet<>();
    private int currentRound;
    private int nextEliminationOrder = 1;

    RoundsStandings(Collection<UUID> players, RoundsMode mode) {
        this.mode = Objects.requireNonNull(mode, "mode");
        for (UUID id : players) {
            if (id != null) {
                stats.putIfAbsent(id, new PlayerStats());
                roundParticipants.add(id);
            }
        }
    }

    void startRound(Collection<UUID> activeParticipants) {
        currentRound++;
        roundParticipants.clear();
        nextEliminationOrder = 1;
        for (PlayerStats s : stats.values()) {
            s.roundKills = 0;
            s.roundKillPoints = 0;
            s.eliminated = false;
            s.eliminationOrder = 0;
        }
        if (activeParticipants != null) {
            for (UUID id : activeParticipants) {
                if (id != null) {
                    stats.computeIfAbsent(id, ignored -> new PlayerStats());
                    roundParticipants.add(id);
                }
            }
        }
    }

    void recordDamage(UUID attacker, double amount) {
        if (attacker == null || amount <= 0.0) return;
        PlayerStats s = stats.get(attacker);
        if (s != null) {
            s.totalDamageDealt += amount;
        }
    }

    /**
     * Awards bonus match points (e.g., BLD_MARTYR_BOMB posthumous kill) directly into standings.
     */
    void addBonusPoint(UUID id, int delta) {
        if (id == null || delta <= 0) return;
        PlayerStats s = stats.get(id);
        if (s != null) {
            s.matchPoints += delta;
        }
    }

    /**
     * Records a kill and awards kill/bounty points according to mode rules.
     *
     * @return {@code true} if the victim was the current bounty leader and the bounty was claimed
     */
    boolean recordKill(UUID killer, UUID victim) {
        if (killer == null || killer.equals(victim)) return false;
        PlayerStats killerStats = stats.get(killer);
        if (killerStats == null) return false;

        UUID leaderBeforeKill = bountyLeader();
        killerStats.totalKills++;
        killerStats.roundKills++;

        boolean bountyClaimed = false;
        if (!mode.duel) {
            if (killerStats.roundKills % 2 == 0 && killerStats.roundKillPoints < 2) {
                killerStats.roundKillPoints++;
                killerStats.matchPoints++;
            }
            if (leaderBeforeKill != null && leaderBeforeKill.equals(victim)) {
                killerStats.matchPoints++;
                bountyClaimed = true;
            }
        }
        return bountyClaimed;
    }

    void recordElimination(UUID victim) {
        if (victim == null || !roundParticipants.contains(victim)) return;
        PlayerStats s = stats.get(victim);
        if (s != null && !s.eliminated) {
            s.eliminated = true;
            s.eliminationOrder = nextEliminationOrder++;
        }
    }

    List<UUID> alive() {
        List<UUID> result = new ArrayList<>();
        for (UUID id : roundParticipants) {
            PlayerStats s = stats.get(id);
            if (s != null && !s.eliminated) {
                result.add(id);
            }
        }
        return List.copyOf(result);
    }

    boolean isAlive(UUID id) {
        if (id == null || !roundParticipants.contains(id)) return false;
        PlayerStats s = stats.get(id);
        return s != null && !s.eliminated;
    }

    int aliveCount() {
        int count = 0;
        for (UUID id : roundParticipants) {
            PlayerStats s = stats.get(id);
            if (s != null && !s.eliminated) {
                count++;
            }
        }
        return count;
    }

    Map<UUID, Integer> finishRound(List<UUID> survivors) {
        Set<UUID> topTied = new LinkedHashSet<>();
        if (survivors != null) {
            for (UUID id : survivors) {
                if (id != null && stats.containsKey(id)) {
                    topTied.add(id);
                }
            }
        }

        List<UUID> eliminated = new ArrayList<>();
        for (UUID id : roundParticipants) {
            if (!topTied.contains(id)) {
                eliminated.add(id);
            }
        }
        eliminated.sort(
                Comparator.comparingInt((UUID id) -> stats.get(id).eliminationOrder).reversed());

        Map<UUID, Integer> awarded = new LinkedHashMap<>();
        for (UUID id : topTied) {
            PlayerStats s = stats.get(id);
            s.matchPoints += 3;
            s.roundWins++;
            awarded.put(id, 3);
        }

        int offset = topTied.size();
        for (int i = 0; i < eliminated.size(); i++) {
            UUID id = eliminated.get(i);
            int placeIndex = offset + i;
            int pts = placementPoints(placeIndex);
            PlayerStats s = stats.get(id);
            if (pts > 0) {
                s.matchPoints += pts;
                if (placeIndex == 0) {
                    s.roundWins++;
                }
            }
            awarded.put(id, pts);
        }
        return awarded;
    }

    private int placementPoints(int placeIndex) {
        if (mode.duel) {
            return placeIndex == 0 ? 3 : 0;
        }
        return switch (placeIndex) {
            case 0 -> 3;
            case 1 -> 2;
            case 2 -> 1;
            default -> 0;
        };
    }

    UUID bountyLeader() {
        if (mode.duel || currentRound < 2) return null;
        List<UUID> order = ranked();
        if (order.isEmpty()) return null;
        UUID top = order.getFirst();
        return points(top) > 0 ? top : null;
    }

    boolean isUnderdog(UUID id) {
        PlayerStats target = stats.get(id);
        if (target == null || stats.size() < 2) return false;
        List<Integer> pts = new ArrayList<>(stats.size());
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (PlayerStats s : stats.values()) {
            pts.add(s.matchPoints);
            if (s.matchPoints < min) min = s.matchPoints;
            if (s.matchPoints > max) max = s.matchPoints;
        }
        if (max <= 0 || min == max) return false;
        Collections.sort(pts);
        int n = pts.size();
        double median = (n % 2 == 1) ? pts.get(n / 2) : (pts.get(n / 2 - 1) + pts.get(n / 2)) / 2.0;
        return target.matchPoints < median
                || (target.matchPoints == min && target.matchPoints < max);
    }

    boolean isTopHalf(UUID id) {
        if (!stats.containsKey(id)) return false;
        boolean anyPoints = false;
        for (PlayerStats s : stats.values()) {
            if (s.matchPoints > 0) {
                anyPoints = true;
                break;
            }
        }
        return anyPoints && !isUnderdog(id);
    }

    List<UUID> ranked() {
        List<UUID> order = new ArrayList<>(stats.keySet());
        order.sort(
                Comparator.comparingInt((UUID id) -> stats.get(id).matchPoints)
                        .reversed()
                        .thenComparing(
                                Comparator.comparingInt((UUID id) -> stats.get(id).roundWins)
                                        .reversed())
                        .thenComparing(
                                Comparator.comparingInt((UUID id) -> stats.get(id).totalKills)
                                        .reversed())
                        .thenComparing(
                                Comparator.comparingDouble(
                                                (UUID id) -> stats.get(id).totalDamageDealt)
                                        .reversed()));
        return List.copyOf(order);
    }

    int points(UUID id) {
        PlayerStats s = stats.get(id);
        return s == null ? 0 : s.matchPoints;
    }

    int wins(UUID id) {
        PlayerStats s = stats.get(id);
        return s == null ? 0 : s.roundWins;
    }

    int kills(UUID id) {
        PlayerStats s = stats.get(id);
        return s == null ? 0 : s.totalKills;
    }

    double damage(UUID id) {
        PlayerStats s = stats.get(id);
        return s == null ? 0.0 : s.totalDamageDealt;
    }

    boolean hasDuelWinner(int roundNumber) {
        if (!mode.duel) return false;
        List<UUID> order = ranked();
        int topWins = order.isEmpty() ? 0 : wins(order.getFirst());
        return topWins >= 2 || roundNumber >= mode.totalRounds;
    }
}
