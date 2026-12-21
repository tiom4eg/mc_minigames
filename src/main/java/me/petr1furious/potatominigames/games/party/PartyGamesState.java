package me.petr1furious.potatominigames.games.party;

import me.petr1furious.potatominigames.i18n.I18n;

import java.util.*;
import java.util.stream.Stream;

final class PartyGamesState {
    private static final List<String> PREVIOUS_DEFAULT =
            List.of(
                    "sumo",
                    "arms_race",
                    "one_shot",
                    "tnt_run",
                    "mob_count",
                    "rhino",
                    "miners",
                    "color_floor",
                    "anvils",
                    "build_memory",
                    "tool_race",
                    "hole_in_the_wall",
                    "parkour_race");
    static final List<String> QUICK_MODES =
            List.of(
                    "hot_potato",
                    "jump_rope",
                    "drop_tower",
                    "chicken_shooter",
                    "less_is_better",
                    "wait_for_it");
    private static final List<String> QUICK_GAMES_DEFAULT =
            Stream.concat(PREVIOUS_DEFAULT.stream(), QUICK_MODES.stream()).toList();
    private static final List<String> FURRY_QUEST_DEFAULT =
            Stream.concat(QUICK_GAMES_DEFAULT.stream(), Stream.of(FurryQuestSession.ID)).toList();
    static final List<String> MODES =
            Stream.concat(FURRY_QUEST_DEFAULT.stream(), Stream.of(DubkiSession.ID)).toList();
    // Saved sequences may repeat rounds, including old 21-round presets.
    static final int MAX_CUSTOM_ROUNDS = 21;
    private final List<String> schedule;
    private final Set<UUID> roster,
            connected,
            withdrawn = new HashSet<>(),
            disqualified = new HashSet<>();
    private final PartyMatchScore score;
    private int generation = -1;
    private boolean closed = true;

    PartyGamesState(List<UUID> roster, List<String> modes, Random random) {
        this(roster, shuffledSchedule(modes, random));
    }

    static PartyGamesState sequenced(List<UUID> roster, List<String> rounds) {
        return new PartyGamesState(roster, checkedSequence(rounds));
    }

    private PartyGamesState(List<UUID> roster, List<String> schedule) {
        if (roster.isEmpty() || roster.size() > 12 || new HashSet<>(roster).size() != roster.size())
            throw I18n.exception("party.rounds.party_games.error.roster");
        this.schedule = schedule;
        this.roster = new LinkedHashSet<>(roster);
        connected = new LinkedHashSet<>(roster);
        score = new PartyMatchScore(roster);
    }

    static List<String> savedRounds(List<?> rounds) {
        if (rounds == null || rounds.isEmpty() || rounds.size() > MAX_CUSTOM_ROUNDS)
            return checkedSequence(rounds);
        var eligible = rounds.stream().filter(mode -> !"pvp".equals(mode)).toList();
        return eligible.isEmpty() ? List.of() : checkedSequence(eligible);
    }

    static List<String> checkedSequence(List<?> rounds) {
        if (rounds == null || rounds.isEmpty() || rounds.size() > MAX_CUSTOM_ROUNDS)
            throw I18n.exception("party.rounds.preset.error.length", MAX_CUSTOM_ROUNDS);
        for (Object round : rounds) {
            if (!(round instanceof String mode) || !MODES.contains(mode))
                throw I18n.exception("party.rounds.preset.error.round", String.valueOf(round));
        }
        @SuppressWarnings("unchecked")
        List<String> checked = (List<String>) rounds;
        return List.copyOf(checked);
    }

    private static List<String> shuffledSchedule(List<String> modes, Random random) {
        List<String> shuffled = new ArrayList<>(modes);
        // Standalone queues may still be present in an older tournament configuration.
        shuffled.removeIf(mode -> "magic_battle".equals(mode) || "pvp".equals(mode));
        if (shuffled.isEmpty()
                || !MODES.containsAll(shuffled)
                || new HashSet<>(shuffled).size() != shuffled.size())
            throw I18n.exception("party.rounds.party_games.error.modes");
        if (shuffled.equals(PREVIOUS_DEFAULT)
                || shuffled.equals(QUICK_GAMES_DEFAULT)
                || shuffled.equals(FURRY_QUEST_DEFAULT)) {
            shuffled.clear();
            shuffled.addAll(MODES);
        }
        Collections.shuffle(shuffled, random);
        return List.copyOf(shuffled);
    }

    List<String> schedule() {
        return schedule;
    }

    PartyMatchScore score() {
        return score;
    }

    void beginRound(int generation) {
        if (!closed || generation != this.generation + 1 || generation >= schedule.size())
            throw new IllegalStateException("Invalid round transition");
        this.generation = generation;
        closed = false;
        disqualified.clear();
        for (UUID id : roster) if (!connected.contains(id)) disqualified.add(id);
    }

    boolean acceptResult(int generation, PartyRoundResult result) {
        if (closed || this.generation != generation) return false;
        Set<UUID> eligible = new LinkedHashSet<>(nextRoster());
        eligible.removeAll(disqualified);
        closed = true;
        return score.record(generation, result.eligible(eligible));
    }

    void disconnect(UUID id) {
        connected.remove(id);
        if (!closed) disqualified.add(id);
    }

    void reconnect(UUID id) {
        if (roster.contains(id) && !withdrawn.contains(id)) connected.add(id);
    }

    void withdraw(UUID id) {
        withdrawn.add(id);
        disconnect(id);
    }

    Set<UUID> nextRoster() {
        Set<UUID> result = new LinkedHashSet<>(connected);
        result.removeAll(withdrawn);
        return Collections.unmodifiableSet(result);
    }
}
