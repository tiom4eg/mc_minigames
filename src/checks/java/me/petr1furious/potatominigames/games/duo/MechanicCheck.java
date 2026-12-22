package me.petr1furious.potatominigames.games.duo;

import static me.petr1furious.potatominigames.games.duo.MechanicRound.*;
import static me.petr1furious.potatominigames.games.duo.MechanicRound.Action.*;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;

import java.util.*;

/** Play both roles from the two visible readouts, button labels and lights. */
public final class MechanicCheck {
    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    private final MechanicRound game, rival;
    private long tick;
    private boolean usedMechanic, usedDispatcher;

    private MechanicCheck(int seed) {
        game = new MechanicRound(new Random(seed));
        rival = new MechanicRound(new Random(seed));
    }

    private String value(boolean m, String label) {
        return game.panel().view(m).stream()
                .filter(r -> r.label().equals(label))
                .findFirst()
                .orElseThrow()
                .value();
    }

    private List<String> rows(boolean m) {
        return game.panel().view(m).stream()
                .filter(r -> r.label().equals("grid"))
                .map(r -> r.value().replace(" ", ""))
                .toList();
    }

    private int[] values(boolean m, String label) {
        return Arrays.stream(value(m, label).split(" ")).mapToInt(Integer::parseInt).toArray();
    }

    private String button(boolean m, int k) {
        return game.panel().key(m, k, tick);
    }

    private int seat(boolean m) {
        return m ? game.mechanic() : 1 - game.mechanic();
    }

    private void move(boolean m, int k) {
        check(!button(m, k).isEmpty(), "unlabeled button");
        int side = seat(m);
        check(game.press(side, k, tick) == EDIT, "edit " + game.panel().kind + " " + k + " " + m);
        check(rival.press(side, k, tick) == EDIT, "rival edit");
        tick += 5;
        usedMechanic |= m;
        usedDispatcher |= !m;
    }

    private int lights(boolean m) {
        int bits = 0;
        for (int i = 0; i < 9; i++) if (game.panel().lit(m, i)) bits |= 1 << i;
        return bits;
    }

    private void solve() {
        switch (game.panel().kind) {
            case PRIORITY -> {
                int request = value(false, "request").charAt(0) - 'A';
                move(true, 3 + request);
                move(false, 2 + rows(true).get(request).charAt(2) - '0');
            }
            case MIRROR -> {
                for (boolean m : List.of(false, true)) {
                    int s = Integer.parseInt(value(!m, "signal")) - 1;
                    int row = s / 3, col = s % 3;
                    move(
                            m,
                            value(m, "axis").contains("←")
                                    ? row * 3 + 2 - col
                                    : (2 - row) * 3 + col);
                }
            }
            case TUNER -> {
                for (boolean m : List.of(false, true)) {
                    int[] targets = values(!m, "partnerGoal"), v = values(m, "mine");
                    for (int i = 0; i < 2; i++) {
                        int delta = Math.floorMod(targets[i] - v[i], 10);
                        for (int j = 0; j < delta / 3; j++) move(m, i + 3);
                        for (int j = 0; j < delta % 3; j++) move(m, i);
                    }
                }
            }
            case MASK -> {
                String a = String.join("", rows(true)), b = String.join("", rows(false));
                int goal = 0;
                for (int i = 0; i < 9; i++)
                    if (a.charAt(i) == '●' || b.charAt(i) == '●') goal |= 1 << i;
                for (int r = 1; r < 7; r++)
                    for (int c = 1; c < 7; c++) {
                        int bits = 0;
                        for (int i = 0; i < 9; i++)
                            if ((((r >> (i / 3)) ^ (c >> (i % 3))) & 1) == 1) bits |= 1 << i;
                        if (bits != goal) continue;
                        for (int i = 0; i < 3; i++) {
                            if ((r & 1 << i) != 0) move(true, 3 * i);
                            if ((c & 1 << i) != 0) move(false, i);
                        }
                        check(lights(true) == goal && lights(false) == goal, "shared mask");
                        return;
                    }
                throw new AssertionError("unreachable mask");
            }
            case SOCKETS -> {
                int target = Integer.parseInt(value(false, "wantedLamp"));
                for (int k : List.of(0, 1, 3, 4)) {
                    move(false, k);
                    if (Integer.parseInt(value(true, "lamp")) == target) break;
                }
                int index = rows(true).get(target - 1).charAt(2) - 'A';
                move(true, index + index / 2);
            }
            case MATRIX -> {
                var a = rows(true);
                var b = rows(false);
                int found = 0;
                for (int r = 1; r <= 3; r++)
                    for (int c = 1; c <= 3; c++)
                        if (a.get(r).charAt(c) == '●' && b.get(r).charAt(c) == '●') {
                            move(true, 3 * (r - 1));
                            move(false, c - 1);
                            found++;
                        }
                check(found == 1, "unique shared cell");
            }
            case MAZE -> maze();
            case CLOCK -> {
                for (boolean m : List.of(false, true)) {
                    long start = tick;
                    while (!button(m, 4).equals(value(!m, "partnerGoal"))) {
                        tick++;
                        check(tick - start <= 240, "clock cycles");
                    }
                    move(m, 4);
                }
            }
            case POWER -> {
                int[] weights = new int[6], targets = new int[3];
                for (int i = 0; i < 6; i++) weights[i] = Integer.parseInt(button(true, i));
                for (int i = 0; i < 3; i++)
                    targets[i] = Integer.parseInt(rows(false).get(i).split("[/×]")[1]);
                check(game.press(seat(true), 0, tick) == BLOCKED, "select a line first");
                check(assign(weights, targets, 0, 0, new int[6]), "power solution");
            }
            case SORT -> {
                var a = rows(true);
                var b = rows(false);
                for (int pos = 0; pos < 6; pos++) {
                    String target = (pos % 2 == 0 ? a : b).get(2);
                    int from = rows(true).get(1).indexOf(target.charAt(pos));
                    for (int j = from - 1; j >= pos; j--) move(j % 2 == 0, 3 + j / 2);
                }
            }
            case RELAYS -> {
                for (boolean m : List.of(false, true)) {
                    int off = 511 ^ lights(!m);
                    for (int i = 0; i < 9; i++)
                        for (int j = i + 1; j < 9; j++)
                            if ((cross(i) ^ cross(j)) == off) {
                                move(m, i);
                                move(m, j);
                                check(lights(!m) == 511, "partner grid");
                            }
                }
            }
            case GEARS -> {
                for (int k = 3; k <= 5; k++) move(false, k);
                for (int i = 3; i >= 0; i--) {
                    int diff = values(false, "goal")[i] - values(true, "mine")[i];
                    int turns = Math.floorMod(i % 2 == 0 ? diff : -diff, 6);
                    for (int j = 0; j < turns; j++) move(true, 3);
                    if (i > 0) move(false, i + 2);
                }
            }
            case REACTOR -> {
                for (int i = 0; i < 3; i++) {
                    int power = Integer.parseInt(rows(true).get(i).split("/")[1].replace("✓", ""));
                    int cooling =
                            Integer.parseInt(rows(false).get(i).split("/")[1].replace("✓", ""));
                    for (int j = 0; j < (2 * power + cooling) / 3; j++) move(true, i);
                    for (int j = 0; j < (2 * cooling + power) / 3; j++) move(false, i);
                    check(
                            rows(true).get(i).endsWith("✓") && rows(false).get(i).endsWith("✓"),
                            "stable line");
                }
            }
        }
    }

    private static int cross(int center) {
        int result = 0;
        for (int i = 0; i < 9; i++)
            if (Math.abs(i / 3 - center / 3) + Math.abs(i % 3 - center % 3) <= 1) result |= 1 << i;
        return result;
    }

    private boolean assign(int[] weights, int[] targets, int line, int used, int[] solution) {
        if (line == 3) {
            for (int i = 0; i < 3; i++) {
                move(false, 3 + i);
                move(true, solution[2 * i]);
                move(true, solution[2 * i + 1]);
            }
            return true;
        }
        for (int i = 0; i < 6; i++)
            for (int j = i + 1; j < 6; j++) {
                int mask = (1 << i) | (1 << j);
                if ((used & mask) != 0 || weights[i] + weights[j] != targets[line]) continue;
                solution[2 * line] = i;
                solution[2 * line + 1] = j;
                if (assign(weights, targets, line + 1, used | mask, solution)) return true;
            }
        return false;
    }

    private void maze() {
        String map = String.join("", rows(false));
        int start = map.indexOf('●'), goal = map.indexOf('X');
        String[] routes = new String[25];
        routes[start] = "";
        var queue = new ArrayDeque<Integer>();
        queue.add(start);
        while (!queue.isEmpty()) {
            int p = queue.remove();
            for (int k : List.of(1, 3, 5, 7)) {
                int x = p % 5 + k % 3 - 1, y = p / 5 + k / 3 - 1;
                if (x < 0 || x >= 5 || y < 0 || y >= 5) continue;
                int next = y * 5 + x;
                if (routes[next] != null || map.charAt(next) == '■') continue;
                routes[next] = routes[p] + k;
                queue.add(next);
            }
        }
        check(routes[goal] != null, "maze path");
        for (char c : routes[goal].toCharArray()) {
            int k = c - '0';
            String label = button(true, k);
            if (label.length() > 1 && label.charAt(1) != 'X') {
                check(game.press(seat(true), k, tick) == BLOCKED, "closed gate");
                move(false, 3 + label.charAt(1) - 'A');
            }
            move(true, k);
        }
    }

    private String play(Set<MechanicPanel.Kind> seen) {
        int first = game.mechanic();
        var kinds = new LinkedHashSet<MechanicPanel.Kind>();
        int misses = 0;
        while (!game.won()) {
            var panel = game.panel();
            var kind = panel.kind;
            seen.add(kind);
            int side = game.mechanic();
            check(
                    side == (first + game.solved()) % 2 && game.stage() == game.solved() / 2 + 1,
                    "role and stage");
            if (game.step() == 1)
                check(
                        kinds.add(kind)
                                && (game.stage() == 4
                                        ? kind == MechanicPanel.Kind.REACTOR
                                        : MechanicPanel.STAGES
                                                .get(game.stage() - 1)
                                                .contains(kind)),
                        "distinct stage tasks");
            check(
                    !panel.correct() && rival.panel() != panel && rival.panel().kind == kind,
                    "fresh task");
            check(
                    game.press(-1, 0, tick) == IGNORED && game.press(2, 1, tick) == IGNORED,
                    "no outside edits");
            for (boolean m : List.of(false, true)) {
                check(panel.view(m).equals(rival.panel().view(m)), "same readings");
                check(
                        MechanicSession.view(game, seat(m), Component.empty()).size() <= 15,
                        "sidebar fits");
                for (int k = 0; k < 9; k++)
                    check(button(m, k).equals(rival.panel().key(m, k, tick)), "same labels");
            }
            check(MechanicSession.view(game, -1, Component.empty()).size() == 1, "neutral viewer");
            int firstKey = 0;
            while (firstKey < 9 && button(false, firstKey).isEmpty()) firstKey++;
            check(firstKey < 9, "dispatcher has controls");
            int before = lights(false);
            long now = tick;
            while (firstKey < 9
                    && (button(false, firstKey).isEmpty()
                            || game.press(1 - side, firstKey, tick) != EDIT)) firstKey++;
            check(firstKey < 9, "dispatcher can edit " + kind);
            var saved = List.of(panel.view(true), panel.view(false));
            check(
                    game.press(side, SUBMIT, tick) == RETRY && game.misses() == ++misses,
                    "one side cannot solve");
            check(
                    game.press(side, UNDO, tick + 19) == IGNORED && !rival.locked(tick),
                    "short lock stays local");
            check(
                    saved.equals(List.of(panel.view(true), panel.view(false))),
                    "failed check preserves settings");
            check(rival.misses() == 0, "errors stay with the pair");
            tick = now + 20;
            check(
                    game.press(side, UNDO, tick) == EDIT
                            && lights(false) == before
                            && panel.view(true).equals(rival.panel().view(true))
                            && panel.view(false).equals(rival.panel().view(false)),
                    "shared undo");
            usedMechanic = false;
            usedDispatcher = false;
            int solved = game.solved();
            // Take a long break partway through, then finish the same set of panels.
            if (solved == 3 && game.step() == 1) tick += 8 * 60 * 20L;
            boolean lastStep = game.step() == kind.steps;
            solve();
            check(usedMechanic && usedDispatcher && panel.correct(), "joint solution " + kind);
            var expected = !lastStep ? NEXT : solved == 6 ? WIN : SWAP;
            check(
                    game.press(side, SUBMIT, tick) == expected
                            && rival.press(1 - side, SUBMIT, tick) == expected,
                    "either can check " + kind);
            check(game.press(1 - side, SUBMIT, tick) == IGNORED, "no duplicate submits");
            check(game.solved() == solved + (lastStep ? 1 : 0), "only finished panels count");
            tick += 10;
        }
        check(
                kinds.size() == 7 && game.solved() == 7 && tick > 480 * 20L,
                "finish past eight minutes");
        check(rival.won() && game.won(), "mistakes never stop a pair from finishing");
        return kinds.toString();
    }

    public static void main(String[] args) {
        var seen = EnumSet.noneOf(MechanicPanel.Kind.class);
        var decks = new HashSet<String>();
        check(PANELS == 7, "seven tasks");
        for (var locale : List.of(Locale.ENGLISH, Locale.forLanguageTag("ru"))) {
            for (var sample : Map.of(0L, "00:00", 481L, "08:01", 3723L, "1:02:03").entrySet()) {
                var time = I18n.plain(MechanicSession.finalTime(sample.getKey() * 20 + 19), locale);
                check(time.endsWith(sample.getValue()), "finish time for " + locale + " " + time);
            }
        }
        for (int seed = 0; seed < 100; seed++) decks.add(new MechanicCheck(seed).play(seen));
        check(seen.size() == 13 && decks.size() > 85, "all tasks and replay variety");
        for (var kind : seen)
            for (String prefix :
                    List.of("do.", "direct.", "title.", "control.", "manual.", "fault."))
                for (Locale locale : List.of(Locale.ENGLISH, Locale.forLanguageTag("ru")))
                    check(
                            !I18n.plain(I18n.tr("duo.mechanic." + prefix + kind.id()), locale)
                                    .isBlank(),
                            "role cue");
        System.out.println(
                "Mechanic: 100 paired races solved from visible readouts, all 12 tasks and the"
                        + " reactor");
    }
}
