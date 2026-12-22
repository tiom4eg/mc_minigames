package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;

import java.util.*;

/** Server-independent event state. A movement or payout is valid for exactly one network sample. */
final class DubkiStunts {
    record Impulse(Point flat, double up) {}

    record Cable(UUID a, UUID b) {}

    record Partner(UUID id, Point at) {}

    private record Root(Point at, int since) {}

    static final int GROW = 2 * SECOND;
    static final int JUMP = 4 * SECOND;
    static final double LENGTH = 8;
    private Event active;
    private int age;
    private final Map<UUID, Impulse> impulses = new HashMap<>();
    private final Map<UUID, Integer> awards = new HashMap<>();
    private DubkiTraffic traffic;
    private DubkiCampus campus;

    DubkiCampus campus() {
        return campus;
    }

    private Point actor, facing;
    private int dodge = -1;
    private UUID clicked;
    private UUID carrier;
    private int lock;
    private boolean settled;
    private final Map<UUID, Root> roots = new HashMap<>();
    private final Set<UUID> certified = new HashSet<>();
    private final Set<UUID> jumped = new HashSet<>();
    private final Set<UUID> grounded = new HashSet<>();
    private final List<Cable> cables = new ArrayList<>();
    private Set<UUID> linked = Set.of();
    private final Set<UUID> recovered = new HashSet<>();
    private final Map<UUID, Partner> stretched = new HashMap<>();
    private final Map<UUID, Integer> rest = new HashMap<>();
    private final Map<UUID, Point> launches = new HashMap<>();
    private final Set<Point> clouds = new LinkedHashSet<>();
    private final Map<Point, Integer> refill = new HashMap<>();

    Point actor() {
        return traffic == null ? actor : traffic.actor();
    }

    Point facing() {
        return traffic == null ? facing : traffic.facing();
    }

    DubkiTraffic.Lane lane() {
        return traffic == null ? null : traffic.lane();
    }

    Site closed() {
        return traffic == null ? null : traffic.closed();
    }

    UUID carrier() {
        return carrier;
    }

    boolean recovered(UUID id) {
        return recovered.contains(id);
    }

    Partner partner(UUID id) {
        return stretched.get(id);
    }

    int dodge() {
        return dodge;
    }

    Impulse impulse(UUID id) {
        return impulses.get(id);
    }

    int award(UUID id) {
        return awards.getOrDefault(id, 0);
    }

    List<Cable> cables() {
        return Collections.unmodifiableList(cables);
    }

    Set<Point> clouds() {
        return Collections.unmodifiableSet(clouds);
    }

    boolean rooted(UUID id) {
        return certified.contains(id) && !jumped.contains(id);
    }

    boolean certified(UUID id) {
        return certified.contains(id);
    }

    boolean jumped(UUID id) {
        return jumped.contains(id);
    }

    int growth(UUID id) {
        var r = roots.get(id);
        return r == null ? 0 : age - r.since() + 1;
    }

    private void begin(Event next, DubkiNetwork net, Random random) {
        active = next;
        campus =
                switch (next) {
                    case COOKIE,
                            PARCEL,
                            DERBY,
                            CAMERA,
                            LETTER,
                            REWIND,
                            SUPPORT,
                            PRESS,
                            NOODLES,
                            BUTTON ->
                            new DubkiCampus(next, random, impulses, awards);
                    case null, default -> null;
                };
        traffic = next == Event.RKN || next == Event.DEAN ? new DubkiTraffic(net, random) : null;
        actor = next == Event.AD || next == Event.GOOSE || next == Event.BIN ? Point.ORIGIN : null;
        facing = new Point(0, 1);
        carrier = null;
        lock = 0;
        dodge = -1;
        clicked = null;
        settled = false;
        roots.clear();
        certified.clear();
        jumped.clear();
        grounded.clear();
        cables.clear();
        linked = Set.of();
        recovered.clear();
        rest.clear();
        launches.clear();
        clouds.clear();
        refill.clear();
    }

    void step(
            DubkiNetwork net,
            Map<UUID, Point> players,
            Set<UUID> sneaking,
            Map<UUID, Double> heights,
            Map<UUID, Point> looks,
            Random random) {
        impulses.clear();
        stretched.clear();
        awards.clear();
        // Only the raid has to commit to a route two seconds before the event.
        boolean preview = net.preview() == Event.RKN;
        var next = preview ? Event.RKN : net.event();
        if (next != active) begin(next, net, random);
        if (active == null) return;
        age = preview ? -1 : net.eventAge();
        if (campus != null) {
            campus.step(net, players, sneaking, heights, looks);
            return;
        }
        switch (active) {
            case RKN, DEAN -> traffic.step(net, age, players, heights, impulses);
            case GOOSE, AD -> {
                chase(net, players, heights);
                clicked = null;
            }
            case CAPTCHA -> grow(players, sneaking, heights);
            case BIN -> vacuum(players, sneaking, heights);
            case CABLE -> tether(players, random);
            case CLOUD -> launch(net, players, heights);
            default -> {}
        }
    }

    private void grow(Map<UUID, Point> players, Set<UUID> sneaking, Map<UUID, Double> heights) {
        roots.keySet().retainAll(players.keySet());
        players.forEach(
                (id, pos) -> {
                    double y = heights.getOrDefault(id, 0.);
                    if (y < .25) grounded.add(id);
                    if (age >= JUMP) {
                        roots.remove(id);
                        if (y > .65 && grounded.remove(id) && jumped.add(id)) awards.put(id, 150);
                        return;
                    }
                    if (certified.contains(id)) return;
                    if (!sneaking.contains(id) || y > .45) {
                        roots.remove(id);
                        return;
                    }
                    var anchor = roots.get(id);
                    if (anchor == null || anchor.at.distance2(pos) > .3 * .3)
                        roots.put(id, new Root(pos, age));
                    if (growth(id) >= GROW && certified.add(id)) awards.put(id, 150);
                });
    }

    private void vacuum(Map<UUID, Point> players, Set<UUID> sneaking, Map<UUID, Double> heights) {
        players.forEach(
                (id, pos) -> {
                    if (rest.getOrDefault(id, 0) > age) return;
                    double d2 = pos.distance2(Point.ORIGIN);
                    if (d2 <= 1.85 * 1.85 && heights.getOrDefault(id, 0.) < 2.5) {
                        if (recovered.add(id)) awards.put(id, 100);
                        impulses.put(id, new Impulse(pos.unit().times(1.25), .77));
                        rest.put(id, age + 2 * SECOND);
                    } else if (d2 <= 13 * 13 && !sneaking.contains(id)) {
                        // Brief pulses leave room to dash and allow a player to anchor with sneak.
                        var inward = pos.unit().times(-1);
                        impulses.put(
                                id,
                                new Impulse(
                                        inward.times(.26 + .1 * Math.sin(age * .8))
                                                .plus(inward.left().times(.12)),
                                        0));
                    }
                });
    }

    private void tether(Map<UUID, Point> players, Random random) {
        if (!linked.equals(players.keySet())) {
            linked = Set.copyOf(players.keySet());
            var ids = new ArrayList<>(linked);
            Collections.sort(ids);
            Collections.shuffle(ids, random);
            cables.clear();
            for (int i = 1; i < ids.size(); i += 2)
                cables.add(new Cable(ids.get(i - 1), ids.get(i)));
            if (ids.size() >= 3 && ids.size() % 2 == 1)
                cables.add(new Cable(ids.get(ids.size() - 2), ids.getLast()));
        }
        for (var pair : cables) {
            var a = players.get(pair.a);
            var b = players.get(pair.b);
            if (a.distance2(b) <= LENGTH * LENGTH) continue;
            stretched.putIfAbsent(pair.a, new Partner(pair.b, b));
            stretched.putIfAbsent(pair.b, new Partner(pair.a, a));
            if (age % 8 != 4) continue;
            var pull =
                    b.minus(a)
                            .unit()
                            .times(Math.min(1.3, .35 + (Math.sqrt(a.distance2(b)) - LENGTH) * .12));
            impulses.putIfAbsent(pair.a, new Impulse(pull, .27));
            impulses.putIfAbsent(pair.b, new Impulse(pull.times(-1), .27));
        }
    }

    private void launch(DubkiNetwork net, Map<UUID, Point> players, Map<UUID, Double> heights) {
        launches.entrySet()
                .removeIf(
                        e ->
                                !players.containsKey(e.getKey())
                                        || e.getValue().distance2(players.get(e.getKey()))
                                                > 2.5 * 2.5);
        for (var pad : net.layout.boosts) {
            if (refill.getOrDefault(pad, 0) <= age) clouds.add(pad);
            if (!clouds.contains(pad)) continue;
            UUID winner = null;
            for (var e : players.entrySet()) {
                var id = e.getKey();
                var pos = e.getValue();
                double y = heights.getOrDefault(id, 0.);
                if (y <= .45
                        && Math.abs(pad.x() - pos.x()) < 1.5
                        && Math.abs(pad.z() - pos.z()) < 1.5
                        && launches.putIfAbsent(id, pad) == null) {
                    impulses.put(id, new Impulse(pad.minus(pos).times(.12), 1.02));
                } else if (y >= 3.25
                        && y <= 6.5
                        && pad.equals(launches.get(id))
                        && pad.distance2(pos) <= 4
                        && net.closer(players, pad, id, winner)) winner = id;
            }
            if (winner != null) {
                awards.put(winner, 150);
                clouds.remove(pad);
                refill.put(pad, age + 3 * SECOND);
            }
        }
    }

    boolean click(UUID id, Point pos) {
        if (campus != null) return campus.click(id, pos);
        if (active != Event.AD || actor == null || clicked != null || pos.distance2(actor) > 4 * 4)
            return false;
        clicked = id;
        return true;
    }

    boolean steal(UUID attacker, UUID victim) {
        if (active != Event.GOOSE
                || settled
                || age < lock
                || !victim.equals(carrier)
                || attacker.equals(victim)) return false;
        hold(attacker);
        return true;
    }

    private void hold(UUID id) {
        carrier = id;
        lock = age + 4;
    }

    private void chase(DubkiNetwork net, Map<UUID, Point> players, Map<UUID, Double> heights) {
        if (actor == null || players.isEmpty()) return;
        if (carrier != null && !players.containsKey(carrier)) {
            carrier = null;
            actor = Point.ORIGIN;
        }
        if (carrier == null) {
            UUID target = null;
            for (var id : players.keySet())
                if (heights.getOrDefault(id, 0.) < 2.65 && net.closer(players, actor, id, target))
                    target = id;
            boolean pressed = clicked != null && players.containsKey(clicked);
            if (pressed) target = clicked;
            if (target == null) return;
            var pos = players.get(target);
            var away = actor.minus(pos).unit();
            double d2 = actor.distance2(pos);
            if (active == Event.AD
                    && dodge < 0
                    && (pressed || d2 < 3.8 * 3.8)
                    && age < 5 * SECOND) {
                // The first time someone reaches for the X, it sprouts legs and bolts.
                dodge = age;
                facing = away;
                actor = actor.plus(away.times(4.8));
                return;
            }
            if (pressed || d2 <= 1.85 * 1.85) {
                if (active == Event.AD) {
                    awards.put(target, 250);
                    actor = null;
                    return;
                }
                hold(target);
            } else if (active == Event.GOOSE || dodge >= 0 && age - dodge > 2) {
                var dir = away.plus(away.left().times(.85 * Math.sin(age * .53)));
                if (actor.distance2(Point.ORIGIN) > 8 * 8)
                    dir = actor.unit().times(-1).plus(away.left());
                facing = dir.unit();
                double speed = active == Event.GOOSE ? .67 : .45;
                actor = actor.plus(facing.times(age < 6 * SECOND ? speed : speed * .3));
            }
        }
        if (carrier != null) {
            var pos = players.get(carrier);
            if (actor.distance2(pos) > .01) facing = pos.minus(actor).unit();
            actor = pos;
            if (age == Event.GOOSE.duration - 1) {
                awards.put(carrier, 250);
                settled = true;
            }
        }
    }
}
