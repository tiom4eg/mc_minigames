package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;

import me.petr1furious.potatominigames.games.party.DubkiStunts.Impulse;

import java.util.*;

/**
 * A single eight-second event. Inputs are latched between samples, rewards and motion last one
 * sample.
 */
final class DubkiCampus {
    static final int HALF = 4 * SECOND;
    static final int FLASH = 3 * SECOND;
    static final int FINISH = 34;
    static final int UNDO = 6 * SECOND;
    static final double GOAL = 3;
    static final double PORTAL = 1.5;
    private final Event event;
    private final Map<UUID, Impulse> impulses;
    private final Map<UUID, Integer> awards;
    private final Map<UUID, Integer> ready = new HashMap<>();
    private final Map<UUID, Point> warps = new HashMap<>();
    private int age;
    private UUID clicked;
    private Point touch;
    private Point ball = Point.ORIGIN, velocity = Point.ORIGIN;
    private UUID striker;
    private Point goal;
    private int kickoff;
    private final Map<UUID, Site> addresses = new HashMap<>();
    private final Set<UUID> carrying = new HashSet<>(), delivered = new HashSet<>();
    private final Map<UUID, Integer> lanes = new HashMap<>();
    private final Set<UUID> grounded = new HashSet<>();
    private final int[] cheers = new int[2];
    private final int[] lastCheer = {-3, -3};
    private final Map<UUID, Boolean> looking = new HashMap<>();
    private Point mail = Point.ORIGIN;
    private UUID target;
    private int sent;
    private final Map<UUID, Integer> parries = new HashMap<>();
    private Map<UUID, Point> starts = Map.of();
    private final Map<UUID, Integer> calls = new HashMap<>();
    private final int greenAt;
    private boolean pressed;

    DubkiCampus(
            Event event, Random random, Map<UUID, Impulse> impulses, Map<UUID, Integer> awards) {
        this.event = event;
        this.impulses = impulses;
        this.awards = awards;
        greenAt = event == Event.BUTTON ? random.nextInt(3 * SECOND, 5 * SECOND + 1) : 0;
    }

    void step(
            DubkiNetwork n,
            Map<UUID, Point> players,
            Set<UUID> sneak,
            Map<UUID, Double> heights,
            Map<UUID, Point> looks) {
        age = n.eventAge();
        warps.clear();
        if (clicked != null && !players.containsKey(clicked)) clicked = null;
        switch (event) {
            case COOKIE -> cookie(n.layout);
            case PARCEL -> parcel(n.layout, players);
            case DERBY -> derby(players, heights);
            case CAMERA -> camera(players, looks);
            case LETTER -> letter(n, players);
            case REWIND -> rewind(players);
            case SUPPORT -> support(n.layout, players);
            case PRESS -> press(players, sneak, heights);
            case NOODLES -> noodles(n.layout, players);
            case BUTTON -> button();
            default -> throw new IllegalStateException(event.name());
        }
        clicked = null;
    }

    boolean click(UUID id, Point at) {
        if (clicked != null || ready.getOrDefault(id, 0) > age) return false;
        Point item =
                switch (event) {
                    case COOKIE -> age < kickoff ? null : ball;
                    case LETTER -> id.equals(target) ? mail : null;
                    case BUTTON -> pressed ? null : Point.ORIGIN;
                    default -> null;
                };
        if (item == null || at.distance2(item) > 16) return false;
        clicked = id;
        touch = at;
        return true;
    }

    Point ball() {
        return ball;
    }

    Point goal() {
        return goal;
    }

    boolean kicking() {
        return age >= kickoff;
    }

    private void cookie(DubkiLayout layout) {
        goal = null;
        if (clicked != null) {
            striker = clicked;
            velocity = ball.minus(touch).unit().times(2.45);
            ready.put(clicked, age + 2);
        }
        if (striker == null) return;
        ball = ball.plus(velocity);
        for (Site site : layout.oaks) {
            if (ball.distance2(layout.center(site)) > GOAL * GOAL) continue;
            awards.put(striker, 200);
            goal = ball;
            // Restart across the shot, on the side farther from the kicker. Camping on
            // the centre spot must not turn a single shot into a string of free goals.
            var side = goal.unit().left();
            ball = side.times(dot(side, touch) > 0 ? -4.5 : 4.5);
            velocity = Point.ORIGIN;
            striker = null;
            kickoff = age + SECOND + 1;
            return;
        }
        // Reflect the outgoing component, keeping the tangential part for bank shots.
        if (ball.distance2(Point.ORIGIN) > 11.5 * 11.5) {
            Point normal = ball.unit();
            ball = normal.times(11.5);
            velocity = velocity.minus(normal.times(2 * dot(normal, velocity)));
        }
        velocity = velocity.times(.88);
    }

    Site address(UUID id) {
        return addresses.get(id);
    }

    boolean carrying(UUID id) {
        return carrying.contains(id);
    }

    boolean delivered(UUID id) {
        return delivered.contains(id);
    }

    private void parcel(DubkiLayout layout, Map<UUID, Point> players) {
        players.forEach(
                (id, at) -> {
                    if (delivered.contains(id)) return;
                    Site to =
                            addresses.computeIfAbsent(
                                    id,
                                    ignored ->
                                            Collections.max(
                                                    layout.oaks,
                                                    Comparator.comparingDouble(
                                                            s -> layout.center(s).distance2(at))));
                    if (at.distance2(Point.ORIGIN) <= 4) carrying.add(id);
                    if (carrying.contains(id) && layout.covers(to, at)) {
                        carrying.remove(id);
                        delivered.add(id);
                        awards.put(id, 200);
                    }
                });
    }

    int side(UUID id) {
        return lanes.getOrDefault(id, -1);
    }

    boolean cheering(int lane) {
        return age == lastCheer[lane];
    }

    boolean finished() {
        return age >= FINISH;
    }

    Point racer(int lane) {
        // Jumps propel your own racer without ever moving its rival backwards. After
        // the whistle both coast the same distance until the winner crosses the line.
        double stride = .2 * Math.min(age, FINISH) + .47 * cheers[lane];
        double coast = 12 - .2 * FINISH - .47 * Math.max(cheers[0], cheers[1]);
        double finish = Math.max(0, age - FINISH) / (double) (Event.DERBY.duration - 1 - FINISH);
        return new Point(lane == 0 ? -1.75 : 1.75, -6 + stride + coast * finish);
    }

    private void derby(Map<UUID, Point> players, Map<UUID, Double> heights) {
        if (age > FINISH) return;
        players.forEach(
                (id, at) -> {
                    double y = heights.getOrDefault(id, 0.);
                    if (y < .25) grounded.add(id);
                    if (y < .65 || !grounded.remove(id) || age >= FINISH) return;
                    int lane = lanes.computeIfAbsent(id, ignored -> at.x() < 0 ? 0 : 1);
                    // A crowd cannot instantly outrun a solo player by jumping on the very same
                    // beat.
                    if (age - lastCheer[lane] >= 3) {
                        lastCheer[lane] = age;
                        cheers[lane]++;
                    }
                });
        if (age == FINISH)
            lanes.forEach(
                    (id, lane) -> {
                        if (players.containsKey(id) && cheers[lane] >= cheers[1 - lane])
                            awards.put(id, 150);
                    });
    }

    private static double dot(Point a, Point b) {
        return a.x() * b.x() + a.z() * b.z();
    }

    boolean flash() {
        return age % HALF == FLASH;
    }

    boolean photo() {
        return age >= HALF;
    }

    boolean posed(UUID id) {
        return looking.getOrDefault(id, false);
    }

    private void camera(Map<UUID, Point> players, Map<UUID, Point> looks) {
        players.forEach(
                (id, at) -> {
                    var look = looks.get(id);
                    if (look == null) return;
                    double toward = -dot(look, at.unit());
                    boolean correct =
                            at.distance2(Point.ORIGIN) > .25
                                    && (photo() ? toward >= .7 : toward <= 0);
                    looking.put(id, correct);
                    if (!flash()) return;
                    if (photo() && correct) awards.put(id, 150);
                    if (!correct) impulses.put(id, new Impulse(at.unit().times(.85), .55));
                });
    }

    UUID target() {
        return target;
    }

    Point mail() {
        return mail;
    }

    private void letter(DubkiNetwork net, Map<UUID, Point> players) {
        if (players.size() < 2) {
            target = null;
            return;
        }
        if (target == null || !players.containsKey(target)) {
            target =
                    Collections.max(
                            players.keySet(),
                            Comparator.comparingInt(net::progress)
                                    .thenComparing(Comparator.naturalOrder()));
            sent = age;
        }
        var to = players.get(target);
        if (clicked != null || age - sent >= 4 && mail.distance2(to) < 1.35 * 1.35) {
            if (clicked != null) {
                if (parries.merge(clicked, 1, Integer::sum) <= 2) awards.put(clicked, 100);
            } else impulses.put(target, new Impulse(to.minus(mail).unit().times(1.15), .62));
            target =
                    players.keySet().stream()
                            .filter(id -> !id.equals(target))
                            .max(
                                    Comparator.<UUID>comparingDouble(
                                                    id -> players.get(id).distance2(mail))
                                            .thenComparing(Comparator.naturalOrder()))
                            .orElseThrow();
            sent = age;
        } else if (age - sent >= 2) {
            double speed = .94 + age * .019;
            mail =
                    mail.plus(
                            to.minus(mail)
                                    .unit()
                                    .times(Math.min(speed, Math.sqrt(to.distance2(mail)))));
        }
    }

    Point warp(UUID id) {
        return warps.get(id);
    }

    Point save(UUID id) {
        var at = starts.get(id);
        // Keep the marker clear of trunks and benches at the edge of the court.
        return at != null && at.distance2(Point.ORIGIN) > 12 * 12 ? at.unit().times(12) : at;
    }

    boolean travelled(UUID id, Point at) {
        var start = starts.get(id);
        return start != null && start.distance2(at) >= 36 && save(id).distance2(at) >= 36;
    }

    private void rewind(Map<UUID, Point> players) {
        if (age == 0) starts = Map.copyOf(players);
        if (age != UNDO) return;
        players.forEach(
                (id, at) -> {
                    var save = save(id);
                    if (save == null) return;
                    warps.put(id, save);
                    if (travelled(id, at)) awards.put(id, 100);
                });
    }

    int calls(UUID id) {
        return calls.getOrDefault(id, 0);
    }

    private void support(DubkiLayout layout, Map<UUID, Point> players) {
        players.forEach(
                (id, at) -> {
                    if (ready.getOrDefault(id, 0) > age) return;
                    for (int i = 0; i < layout.oaks.size(); i++) {
                        if (layout.center(layout.oaks.get(i)).distance2(at) > PORTAL * PORTAL)
                            continue;
                        Point to = layout.center(layout.oaks.get((i + 1) % layout.oaks.size()));
                        warps.put(id, to.minus(to.unit().times(2.65)));
                        ready.put(id, age + SECOND);
                        if (calls.merge(id, 1, Integer::sum) == 2) awards.put(id, 150);
                        return;
                    }
                });
    }

    boolean across() {
        return age >= HALF;
    }

    double roller() {
        return (age % HALF - 9.5) * 2;
    }

    private void press(Map<UUID, Point> players, Set<UUID> sneak, Map<UUID, Double> heights) {
        int pass = age / HALF + 1;
        players.forEach(
                (id, at) -> {
                    double axis = across() ? at.x() : at.z();
                    if (Math.abs(axis - roller()) > 1.65
                            || sneak.contains(id)
                            || heights.getOrDefault(id, 0.) > 3.2
                            || ready.getOrDefault(id, 0) >= pass) return;
                    ready.put(id, pass);
                    impulses.put(
                            id,
                            new Impulse(across() ? new Point(1.22, 0) : new Point(0, 1.22), .61));
                });
    }

    private void noodles(DubkiLayout layout, Map<UUID, Point> players) {
        if (!flash()) return;
        players.forEach(
                (id, at) -> {
                    if (layout.boost(at)) awards.put(id, 100);
                    else impulses.put(id, new Impulse(at.unit().times(.48), .97));
                });
    }

    boolean green() {
        return age >= greenAt && !pressed;
    }

    boolean justGreen() {
        return age == greenAt && !pressed;
    }

    boolean pressed() {
        return pressed;
    }

    boolean amber() {
        return age >= 7 && age <= 10;
    }

    private void button() {
        if (clicked == null) return;
        // Judge the colour the player saw, not the next sample that consumes the click.
        if (age > greenAt) {
            pressed = true;
            awards.put(clicked, 200);
        } else {
            impulses.put(clicked, new Impulse(touch.unit().times(1.12), .66));
            ready.put(clicked, age + 5);
        }
    }
}
