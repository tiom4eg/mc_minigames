package me.petr1furious.potatominigames.games.duo;

import java.util.*;

final class MechanicRound {
    private static final List<Integer> STAGE_MINUTES = List.of(1, 2, 3, 2);
    static final int PANELS = 7;
    static final int SECONDS = 60 * STAGE_MINUTES.stream().mapToInt(Integer::intValue).sum();
    static final int UNDO = 9, HELP = 10, SUBMIT = 11;

    enum Action {
        IGNORED,
        EDIT,
        BLOCKED,
        RETRY,
        NEXT,
        SWAP,
        WIN
    }

    private final List<List<MechanicPanel>> deck = new ArrayList<>();
    private final int first;
    private int solved, step, misses;
    private long lockedUntil;

    MechanicRound(Random random) {
        first = random.nextInt(2);
        for (var stage : MechanicPanel.STAGES) {
            var choices = new ArrayList<>(stage);
            Collections.shuffle(choices, random);
            for (int i = 0; i < 2; i++) {
                var kind = choices.get(i);
                var steps = new ArrayList<MechanicPanel>();
                for (int j = 0; j < kind.steps; j++) steps.add(MechanicPanel.create(kind, random));
                deck.add(steps);
            }
        }
        deck.add(List.of(MechanicPanel.create(MechanicPanel.Kind.REACTOR, random)));
    }

    static int[] raceScores(List<MechanicRound> rounds) {
        int maxMisses = rounds.stream().mapToInt(MechanicRound::misses).max().orElse(0);
        return rounds.stream()
                .mapToInt(round -> round.solved * (maxMisses + 1) + maxMisses - round.misses)
                .toArray();
    }

    int solved() {
        return solved;
    }

    int misses() {
        return misses;
    }

    int mechanic() {
        return (first + solved) % 2;
    }

    boolean won() {
        return solved == PANELS;
    }

    int stage() {
        return solved / 2 + 1;
    }

    int suggestedMinutes() {
        return STAGE_MINUTES.get(stage() - 1);
    }

    int step() {
        return step + 1;
    }

    MechanicPanel panel() {
        return deck.get(solved).get(step);
    }

    boolean locked(long tick) {
        return tick < lockedUntil;
    }

    Action press(int side, int key, long tick) {
        if (won() || side < 0 || side > 1 || locked(tick)) return Action.IGNORED;
        var current = panel();
        if (key == UNDO) return current.undo() ? Action.EDIT : Action.IGNORED;
        if (key != SUBMIT) {
            if (key < 0 || key >= 9 || current.key(side == mechanic(), key, tick).isEmpty())
                return Action.IGNORED;
            return current.edit(side == mechanic(), key, tick) ? Action.EDIT : Action.BLOCKED;
        }
        if (!current.correct()) {
            misses++;
            lockedUntil = tick + 20;
            return Action.RETRY;
        }
        lockedUntil = tick + 10;
        if (++step < deck.get(solved).size()) return Action.NEXT;
        step = 0;
        return ++solved == PANELS ? Action.WIN : Action.SWAP;
    }
}
