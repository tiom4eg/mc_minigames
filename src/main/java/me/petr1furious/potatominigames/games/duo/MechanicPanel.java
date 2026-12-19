package me.petr1furious.potatominigames.games.duo;

import java.util.*;

/** A shared panel with two private readouts. The arena never receives the hidden solution. */
abstract class MechanicPanel {
    enum Kind {
        PRIORITY(3),
        MIRROR(2),
        TUNER,
        MASK,
        SOCKETS(2),
        MATRIX(3),
        MAZE,
        CLOCK(2),
        POWER,
        SORT,
        RELAYS,
        GEARS,
        REACTOR;

        final int steps;

        Kind() {
            this(1);
        }

        Kind(int steps) {
            this.steps = steps;
        }

        String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    static final List<List<Kind>> STAGES =
            List.of(
                    List.of(Kind.PRIORITY, Kind.MIRROR, Kind.TUNER, Kind.MASK),
                    List.of(Kind.SOCKETS, Kind.MATRIX, Kind.MAZE, Kind.CLOCK),
                    List.of(Kind.POWER, Kind.SORT, Kind.RELAYS, Kind.GEARS));

    static MechanicPanel create(Kind kind, Random rng) {
        return switch (kind) {
            case PRIORITY -> new Priority(rng);
            case MIRROR -> new Mirror(rng);
            case TUNER -> new Tuner(rng);
            case MASK -> new Mask(rng);
            case SOCKETS -> new Sockets(rng);
            case MATRIX -> new Matrix(rng);
            case MAZE -> new Maze(rng);
            case CLOCK -> new Clock(rng);
            case POWER -> new Power(rng);
            case SORT -> new Belt(rng);
            case RELAYS -> new Relays(rng);
            case GEARS -> new Gears(rng);
            case REACTOR -> new Reactor(rng);
        };
    }

    record Reading(String label, String value) {}

    final Kind kind;
    // All mutable controls are in one snapshot, so undo restores both ends of an operation.
    int[] state;
    private final Deque<int[]> history = new ArrayDeque<>();

    MechanicPanel(Kind kind, int size) {
        this.kind = kind;
        state = new int[size];
    }

    abstract String key(boolean mechanic, int key, long tick);

    abstract List<Reading> view(boolean mechanic);

    abstract void change(boolean mechanic, int key, long tick);

    abstract boolean correct();

    boolean lit(boolean mechanic, int key) {
        return false;
    }

    boolean edit(boolean mechanic, int key, long tick) {
        int[] previous = state.clone();
        change(mechanic, key, tick);
        if (Arrays.equals(previous, state)) return false;
        if (history.size() == 128) history.removeFirst();
        history.addLast(previous);
        return true;
    }

    boolean undo() {
        if (history.isEmpty()) return false;
        state = history.removeLast();
        return true;
    }

    static String shuffled(String symbols, Random rng) {
        char[] a = symbols.toCharArray();
        for (int i = a.length - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            char t = a[j];
            a[j] = a[i];
            a[i] = t;
        }
        return new String(a);
    }

    static String number(int n) {
        return n == 0 ? "–" : Integer.toString(n);
    }

    static String letter(int n) {
        return n == 0 ? "–" : String.valueOf((char) ('A' + n - 1));
    }

    static String symbol(String keys, int k) {
        return keys.substring(k, k + 1).strip();
    }

    static Reading line(String label, String value) {
        return new Reading(label, value);
    }

    static String digits(int[] values, int offset, int count) {
        StringJoiner s = new StringJoiner(" ");
        for (int i = offset; i < offset + count; i++) s.add(Integer.toString(values[i]));
        return s.toString();
    }

    static void grid(List<Reading> out, int lights, int visible) {
        for (int row = 0; row < 3; row++) {
            StringJoiner cells = new StringJoiner("  ");
            for (int i = 3 * row; i < 3 * row + 3; i++)
                cells.add((visible & 1 << i) == 0 ? "·" : (lights & 1 << i) != 0 ? "●" : "○");
            out.add(line("grid", cells.toString()));
        }
    }

    // The request and the wiring change together after each successful pair.
    private static final class Priority extends MechanicPanel {
        final String wires;
        final int request;

        Priority(Random rng) {
            super(Kind.PRIORITY, 2);
            wires = shuffled("123", rng);
            request = rng.nextInt(1, 4);
        }

        String key(boolean m, int k, long tick) {
            return symbol(m ? "   ABC   " : "   123   ", k);
        }

        void change(boolean m, int k, long tick) {
            state[m ? 0 : 1] = k - 2;
        }

        boolean lit(boolean m, int k) {
            return k >= 3 && k <= 5 && state[m ? 0 : 1] == k - 2;
        }

        List<Reading> view(boolean m) {
            var out = new ArrayList<Reading>();
            if (m)
                for (int i = 0; i < 3; i++)
                    out.add(line("grid", letter(i + 1) + " → " + wires.charAt(i)));
            else out.add(line("request", letter(request)));
            out.add(line("pair", letter(state[0]) + " + " + number(state[1])));
            return out;
        }

        boolean correct() {
            return state[0] == request && state[1] == wires.charAt(request - 1) - '0';
        }
    }

    private static final class Mirror extends MechanicPanel {
        final int[] source;
        final boolean horizontal;

        Mirror(Random rng) {
            super(Kind.MIRROR, 2);
            horizontal = rng.nextBoolean();
            source = new int[] {rng.nextInt(9), rng.nextInt(9)};
        }

        String key(boolean m, int k, long tick) {
            return Integer.toString(k + 1);
        }

        void change(boolean m, int k, long tick) {
            state[m ? 0 : 1] = k + 1;
        }

        boolean lit(boolean m, int k) {
            return state[m ? 0 : 1] == k + 1;
        }

        List<Reading> view(boolean m) {
            return List.of(
                    line("signal", Integer.toString(source[m ? 0 : 1] + 1)),
                    line("axis", horizontal ? "← →" : "↑ ↓"),
                    line("pick", number(state[m ? 0 : 1])),
                    line("other", number(state[m ? 1 : 0])));
        }

        int reflected(int i) {
            return horizontal ? i / 3 * 3 + 2 - i % 3 : (2 - i / 3) * 3 + i % 3;
        }

        boolean correct() {
            return state[0] == reflected(source[1]) + 1 && state[1] == reflected(source[0]) + 1;
        }
    }

    private static final class Tuner extends MechanicPanel {
        final int[] target = new int[4];

        Tuner(Random rng) {
            super(Kind.TUNER, 4);
            for (int i = 0; i < 4; i++) {
                state[i] = rng.nextInt(10);
                target[i] = (state[i] + rng.nextInt(2, 9)) % 10;
            }
        }

        String key(boolean m, int k, long tick) {
            if (k % 3 == 2) return "";
            return letter(k % 3 + 1)
                    + switch (k / 3) {
                        case 0 -> "+";
                        case 1 -> "+3";
                        default -> "−";
                    };
        }

        void change(boolean m, int k, long tick) {
            int i = (m ? 0 : 2) + k % 3;
            state[i] = (state[i] + new int[] {1, 3, 9}[k / 3]) % 10;
        }

        List<Reading> view(boolean m) {
            return List.of(
                    line("channels", "A   B"),
                    line("mine", digits(state, m ? 0 : 2, 2)),
                    line("partnerGoal", digits(target, m ? 2 : 0, 2)));
        }

        boolean correct() {
            return Arrays.equals(state, target);
        }
    }

    private static final class Mask extends MechanicPanel {
        final int goal;

        Mask(Random rng) {
            super(Kind.MASK, 1);
            int rows = rng.nextInt(1, 7), cols = rng.nextInt(1, 7);
            for (int i = 0; i < 3; i++) {
                if ((rows & 1 << i) != 0) change(true, i * 3, 0);
                if ((cols & 1 << i) != 0) change(false, i, 0);
            }
            goal = state[0];
            state[0] = 0;
        }

        String key(boolean m, int k, long tick) {
            return m ? "↔" + (k / 3 + 1) : "↕" + (k % 3 + 1);
        }

        void change(boolean m, int k, long tick) {
            state[0] ^= m ? 7 << (3 * (k / 3)) : 73 << (k % 3);
        }

        boolean lit(boolean m, int k) {
            return (state[0] & 1 << k) != 0;
        }

        List<Reading> view(boolean m) {
            var out = new ArrayList<Reading>();
            out.add(line("pattern", ""));
            grid(out, goal, m ? 341 : 170);
            return out;
        }

        boolean correct() {
            return state[0] == goal;
        }
    }

    private static final class Sockets extends MechanicPanel {
        final String wires;
        final String ports;
        final int target;

        Sockets(Random rng) {
            super(Kind.SOCKETS, 2);
            wires = shuffled("1234", rng);
            ports = shuffled("ABCD", rng);
            target = rng.nextInt(1, 5);
        }

        String key(boolean m, int k, long tick) {
            return symbol(m ? "AB CD    " : "12 34    ", k);
        }

        int lamp() {
            return state[1] == 0 ? 0 : wires.charAt(state[1] - 1) - '0';
        }

        void change(boolean m, int k, long tick) {
            state[m ? 0 : 1] = k - k / 3 + 1;
        }

        boolean lit(boolean m, int k) {
            return !key(m, k, 0).isEmpty() && state[m ? 0 : 1] == k - k / 3 + 1;
        }

        List<Reading> view(boolean m) {
            var out = new ArrayList<Reading>();
            if (m) {
                out.add(line("lamp", number(lamp())));
                for (int i = 0; i < 4; i++)
                    out.add(line("grid", (i + 1) + " → " + ports.charAt(i)));
            } else {
                out.add(line("wantedLamp", number(target)));
                out.add(line("wire", number(state[1])));
            }
            out.add(line("port", letter(state[0])));
            return out;
        }

        boolean correct() {
            return lamp() == target && letter(state[0]).charAt(0) == ports.charAt(target - 1);
        }
    }

    private static final class Matrix extends MechanicPanel {
        final int[] possible = new int[2];

        Matrix(Random rng) {
            super(Kind.MATRIX, 2);
            String cells = shuffled("012345678", rng);
            for (int i = 0; i < 2; i++)
                for (int j = 0; j < 3; j++) possible[i] |= 1 << (cells.charAt(i * 2 + j) - '0');
        }

        String key(boolean m, int k, long tick) {
            return m ? letter(k / 3 + 1) : number(k % 3 + 1);
        }

        void change(boolean m, int k, long tick) {
            state[m ? 0 : 1] = (m ? k / 3 : k % 3) + 1;
        }

        boolean lit(boolean m, int k) {
            return (state[0] == k / 3 + 1 || state[1] == k % 3 + 1);
        }

        List<Reading> view(boolean m) {
            var out = new ArrayList<Reading>();
            out.add(line("grid", "    1  2  3"));
            for (int r = 0; r < 3; r++) {
                String row = letter(r + 1) + "   ";
                for (int c = 0; c < 3; c++)
                    row += ((possible[m ? 0 : 1] & 1 << (3 * r + c)) != 0 ? "●" : "○") + "  ";
                out.add(line("grid", row.strip()));
            }
            out.add(line("pick", letter(state[0]) + number(state[1])));
            return out;
        }

        boolean correct() {
            return state[0] > 0
                    && state[1] > 0
                    && (possible[0] & possible[1] & 1 << ((state[0] - 1) * 3 + state[1] - 1)) != 0;
        }
    }

    private static final class Clock extends MechanicPanel {
        final int[] targets;

        Clock(Random rng) {
            super(Kind.CLOCK, 2);
            targets = new int[] {rng.nextInt(1, 9), rng.nextInt(1, 9)};
        }

        String key(boolean m, int k, long tick) {
            return k == 4 ? number(1 + (int) (tick / 30 % 8)) : "";
        }

        void change(boolean m, int k, long tick) {
            state[m ? 0 : 1] = Integer.parseInt(key(m, k, tick));
        }

        List<Reading> view(boolean m) {
            return List.of(
                    line("partnerGoal", number(targets[m ? 1 : 0])),
                    line("mine", number(state[m ? 0 : 1])),
                    line("other", number(state[m ? 1 : 0])));
        }

        boolean correct() {
            return Arrays.equals(targets, state);
        }
    }

    private static final class Maze extends MechanicPanel {
        final char[] map = new char[25];
        final int exit;

        Maze(Random rng) {
            super(Kind.MAZE, 2);
            String doors = shuffled("ABC", rng);
            boolean flip = rng.nextBoolean();
            int turns = rng.nextInt(4);
            Arrays.fill(map, '#');
            for (int r = 0; r < 5; r++) {
                int door = rng.nextInt(1, 4);
                for (int c = 0; c < 5; c++) {
                    int pos = r * 5 + (flip ? 4 - c : c);
                    for (int j = 0; j < turns; j++) pos = pos % 5 * 5 + 4 - pos / 5;
                    if (r % 2 == 0) map[pos] = c == door ? doors.charAt(r / 2) : '.';
                    else if (c == (r == 1 ? 4 : 0) || c == 2 && rng.nextBoolean()) map[pos] = '.';
                    if (r == 0 && c == 0) state[0] = pos;
                    if (r == 4 && c == 4) map[pos] = 'X';
                }
            }
            exit = new String(map).indexOf('X');
        }

        int next(int k) {
            int x = state[0] % 5 + k % 3 - 1, y = state[0] / 5 + k / 3 - 1;
            return x < 0 || x >= 5 || y < 0 || y >= 5 ? -1 : y * 5 + x;
        }

        String key(boolean m, int k, long tick) {
            if (!m) return symbol("   ABC   ", k);
            String arrow = symbol(" ↑ ← → ↓ ", k);
            int p = next(k);
            if (arrow.isEmpty() || p < 0 || map[p] == '#') return "";
            return arrow + (map[p] == '.' ? "" : map[p]);
        }

        void change(boolean m, int k, long tick) {
            if (!m) {
                state[1] = k - 2;
                return;
            }
            int p = next(k);
            if (map[p] == '.' || p == exit || map[p] - 'A' + 1 == state[1]) state[0] = p;
        }

        boolean lit(boolean m, int k) {
            if (!m) return k >= 3 && k <= 5 && state[1] == k - 2;
            int p = next(k);
            return p >= 0 && (p == exit || (state[1] > 0 && map[p] - 'A' + 1 == state[1]));
        }

        List<Reading> view(boolean m) {
            var out = new ArrayList<Reading>();
            out.add(line("gate", letter(state[1])));
            if (!m) {
                for (int row = 0; row < 5; row++) {
                    StringJoiner cells = new StringJoiner(" ");
                    for (int c = 0; c < 5; c++) {
                        int p = 5 * row + c;
                        cells.add(
                                p == state[0] ? "●" : p == exit ? "X" : map[p] == '#' ? "■" : "·");
                    }
                    out.add(line("grid", cells.toString()));
                }
            }
            out.add(
                    line(
                            "position",
                            letter(state[0] % 5 + 1)
                                    + number(state[0] / 5 + 1)
                                    + (correct() ? " ✓" : "")));
            return out;
        }

        boolean correct() {
            return state[0] == exit;
        }
    }

    private static final class Power extends MechanicPanel {
        final int[] loads = new int[6], targets = new int[3];

        Power(Random rng) {
            super(Kind.POWER, 7);
            String weights = shuffled("123456789", rng), order = shuffled("012345", rng);
            for (int i = 0; i < 6; i++) {
                int index = order.charAt(i) - '0';
                loads[index] = weights.charAt(i) - '0';
                targets[i / 2] += loads[index];
            }
        }

        String key(boolean m, int k, long tick) {
            if (!m) return symbol("   ABC   ", k);
            return k < 6 ? number(loads[k]) + (state[k] == 0 ? "" : letter(state[k])) : "";
        }

        void change(boolean m, int k, long tick) {
            if (!m) state[6] = k - 2;
            else if (state[6] != 0) state[k] = state[k] == state[6] ? 0 : state[6];
        }

        boolean lit(boolean m, int k) {
            return m ? k < 6 && state[k] != 0 : k >= 3 && k <= 5 && state[6] == k - 2;
        }

        int sum(int line, boolean count) {
            int value = 0;
            for (int i = 0; i < 6; i++) if (state[i] == line) value += count ? 1 : loads[i];
            return value;
        }

        List<Reading> view(boolean m) {
            var out = new ArrayList<Reading>();
            out.add(line("bus", letter(state[6])));
            for (int i = 1; i <= 3; i++) {
                String data =
                        letter(i)
                                + "   "
                                + sum(i, false)
                                + (m ? "" : " / " + targets[i - 1])
                                + "   ×"
                                + sum(i, true);
                out.add(line("grid", data));
            }
            return out;
        }

        boolean correct() {
            for (int i = 1; i <= 3; i++)
                if (sum(i, true) != 2 || sum(i, false) != targets[i - 1]) return false;
            return true;
        }
    }

    private static final class Belt extends MechanicPanel {
        final String goal;

        Belt(Random rng) {
            super(Kind.SORT, 6);
            String start = shuffled("ABCDEF", rng);
            for (int i = 0; i < 6; i++) state[i] = start.charAt(i);
            // Moving the first letter across two boundaries needs both sets of switches.
            String end;
            do {
                end = shuffled(start, rng);
            } while (end.indexOf(start.charAt(0)) < 2);
            goal = end;
        }

        String key(boolean m, int k, long tick) {
            int i = (k - 3) * 2 + (m ? 0 : 1);
            return i >= 0 && i < 5 ? (i + 1) + "↔" + (i + 2) : "";
        }

        void change(boolean m, int k, long tick) {
            int i = (k - 3) * 2 + (m ? 0 : 1);
            int t = state[i];
            state[i] = state[i + 1];
            state[i + 1] = t;
        }

        String belt() {
            StringBuilder s = new StringBuilder();
            for (int value : state) s.append((char) value);
            return s.toString();
        }

        List<Reading> view(boolean m) {
            StringBuilder clues = new StringBuilder();
            for (int i = 0; i < 6; i++) clues.append((i % 2 == 0) == m ? goal.charAt(i) : '·');
            return List.of(
                    line("grid", "1 2 3 4 5 6"),
                    line("grid", String.join(" ", belt().split(""))),
                    line("pattern", ""),
                    line("grid", String.join(" ", clues.toString().split(""))));
        }

        boolean correct() {
            return belt().equals(goal);
        }
    }

    private static final class Relays extends MechanicPanel {
        Relays(Random rng) {
            super(Kind.RELAYS, 2);
            for (int side = 0; side < 2; side++) {
                state[side] = 511;
                String switches = shuffled("012345678", rng);
                for (int i = 0; i < 2; i++) change(side == 1, switches.charAt(i) - '0', 0);
            }
        }

        String key(boolean m, int k, long tick) {
            return number(k + 1);
        }

        void change(boolean m, int k, long tick) {
            int i = m ? 1 : 0;
            state[i] ^= 1 << k;
            if (k % 3 > 0) state[i] ^= 1 << (k - 1);
            if (k % 3 < 2) state[i] ^= 1 << (k + 1);
            if (k >= 3) state[i] ^= 1 << (k - 3);
            if (k < 6) state[i] ^= 1 << (k + 3);
        }

        boolean lit(boolean m, int k) {
            return (state[m ? 0 : 1] & 1 << k) != 0;
        }

        List<Reading> view(boolean m) {
            return List.of(
                    line("mine", Integer.bitCount(state[m ? 0 : 1]) + "/9"),
                    line("other", Integer.bitCount(state[m ? 1 : 0]) + "/9"));
        }

        boolean correct() {
            return state[0] == 511 && state[1] == 511;
        }
    }

    private static final class Gears extends MechanicPanel {
        final int[] target = new int[4];

        Gears(Random rng) {
            super(Kind.GEARS, 7);
            for (int i = 0; i < 4; i++) {
                state[i] = rng.nextInt(6);
                target[i] = (state[i] + rng.nextInt(1, 6)) % 6;
            }
        }

        String key(boolean m, int k, long tick) {
            if (m) return symbol("   + −   ", k);
            return switch (k) {
                case 3 -> "AB";
                case 4 -> "BC";
                case 5 -> "CD";
                default -> "";
            };
        }

        void change(boolean m, int k, long tick) {
            if (!m) {
                state[k + 1] ^= 1;
                return;
            }
            int delta = k == 3 ? 1 : -1;
            for (int i = 0; i < 4; i++) {
                state[i] = Math.floorMod(state[i] + delta, 6);
                if (i == 3 || state[4 + i] == 0) break;
                delta = -delta;
            }
        }

        boolean lit(boolean m, int k) {
            return !m && k >= 3 && k <= 5 && state[k + 1] != 0;
        }

        List<Reading> view(boolean m) {
            String chain = "A";
            for (int i = 0; i < 3; i++) chain += (state[4 + i] == 1 ? "━" : "  ") + letter(i + 2);
            return List.of(
                    line("grid", chain),
                    line(m ? "mine" : "goal", digits(m ? state : target, 0, 4)));
        }

        boolean correct() {
            for (int i = 0; i < 4; i++) if (state[i] != target[i]) return false;
            return true;
        }
    }

    /**
     * Each extra generator powers the grid and heats the coolant. Pumps draw from the same grid.
     */
    private static final class Reactor extends MechanicPanel {
        final int[] targets = new int[6];

        Reactor(Random rng) {
            super(Kind.REACTOR, 6);
            for (int i = 0; i < 3; i++) {
                int generators = rng.nextInt(2, 5), pumps = rng.nextInt(2, 5);
                targets[i] = 2 * generators - pumps;
                targets[i + 3] = 2 * pumps - generators;
            }
        }

        int reading(int i) {
            return 2 * state[i] - state[(i + 3) % 6];
        }

        String key(boolean m, int k, long tick) {
            if (k / 3 == 1) return "";
            return letter(k % 3 + 1) + (k < 3 ? "+" : "−");
        }

        void change(boolean m, int k, long tick) {
            int i = (m ? 0 : 3) + k % 3;
            state[i] = Math.clamp(state[i] + (k < 3 ? 1 : -1), 0, 5);
        }

        List<Reading> view(boolean m) {
            var out = new ArrayList<Reading>();
            out.add(line(m ? "power" : "cooling", ""));
            for (int j = 0; j < 3; j++) {
                int i = j + (m ? 0 : 3);
                out.add(
                        line(
                                "grid",
                                letter(j + 1)
                                        + "    "
                                        + reading(i)
                                        + " / "
                                        + targets[i]
                                        + (reading(i) == targets[i] ? " ✓" : "")));
            }
            out.add(line("levels", digits(state, m ? 0 : 3, 3)));
            return out;
        }

        boolean correct() {
            for (int i = 0; i < 6; i++) if (reading(i) != targets[i]) return false;
            return true;
        }
    }
}
