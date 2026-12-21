package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;

import java.util.*;

/** The painted route and the swept hit test share world coordinates, even on the triangle. */
final class DubkiTraffic {
    record Lane(Point from, Point to) {
        double distance2(Point p) {
            var d = to.minus(from);
            var q = p.minus(from);
            double length2 = to.distance2(from);
            if (length2 < 1e-8) return from.distance2(p);
            double t = Math.clamp((q.x() * d.x() + q.z() * d.z()) / length2, 0, 1);
            return from.mix(to, t).distance2(p);
        }
    }

    static final int TURN = 18, RETURN = 24, CRASH = 43, GROWN = 46;
    static final int PERIOD = 13, WINDUP = 6;
    private final List<Site> route;
    private final Set<UUID> struck = new HashSet<>();
    private Map<UUID, Point> previous = Map.of();
    private Point actor = Point.ORIGIN, facing = new Point(0, 1);
    private Lane lane;
    private Site closed;

    DubkiTraffic(DubkiNetwork net, Random random) {
        if (net.event() == Event.DEAN) {
            route = List.of();
            return;
        }
        var stops = new ArrayList<>(net.layout.oaks);
        Collections.shuffle(stops, random);
        // Commit to the busiest oak at the start of the warning. Shuffle breaks ties.
        stops.sort(Comparator.comparingInt(net::load).reversed());
        if (stops.size() == 2) stops.add(stops.getFirst());
        route = List.copyOf(stops);
    }

    Point actor() {
        return actor;
    }

    Point facing() {
        return facing;
    }

    Lane lane() {
        return lane;
    }

    Site closed() {
        return closed;
    }

    private boolean drive(DubkiLayout layout, int t) {
        if (t >= CRASH) {
            lane = null;
            actor = null;
            if (t >= GROWN) closed = null;
            return false;
        }
        var first = route.getFirst();
        var turn = route.get(1);
        var last = route.get(2);
        var a = layout.center(first);
        var b = layout.center(turn);
        var c = layout.center(last);
        var entrance = layout.gate(first);
        var pivot = layout.trunk(turn);
        var exit = layout.gate(last);
        lane = t < TURN ? new Lane(a, b) : new Lane(b, c);
        if (t < 0) {
            actor = entrance;
            facing = a.minus(entrance).unit();
            return false;
        }
        if (t == RETURN) struck.clear();
        closed = t < 16 ? first : t < 40 ? turn : last;
        Point next;
        if (t < 4) next = entrance.mix(a, t / 4.);
        else if (t < 15) next = a.mix(b, (t - 4) / 11.);
        else if (t < TURN) next = b.mix(pivot, (t - 15) / 3.);
        else if (t < RETURN) {
            actor = pivot;
            var dir = pivot.minus(b).unit();
            double angle = Math.PI * (t - TURN) / (RETURN - TURN);
            facing = dir.times(Math.cos(angle)).plus(dir.left().times(Math.sin(angle)));
            return false;
        } else if (t < 28) next = pivot.mix(b, (t - RETURN) / 4.);
        else if (t < 39) next = b.mix(c, (t - 28) / 11.);
        else next = c.mix(exit, (t - 39) / 4.);
        if (next.distance2(actor) > .001) facing = next.minus(actor).unit();
        actor = next;
        return t != RETURN;
    }

    private boolean charge(DubkiNetwork net, Map<UUID, Point> players, int t) {
        int age = t % PERIOD;
        if (age == 0) {
            if (players.isEmpty() || t + WINDUP >= Event.DEAN.duration) {
                lane = null;
                return false;
            }
            var leader =
                    players.keySet().stream()
                            .min(
                                    Comparator.comparingInt(net::progress)
                                            .reversed()
                                            .thenComparing(Comparator.naturalOrder()))
                            .orElseThrow();
            var target = players.get(leader);
            facing = target.minus(actor).unit();
            var end = target.plus(facing.times(3));
            lane =
                    new Lane(
                            actor,
                            new Point(Math.clamp(end.x(), -14, 14), Math.clamp(end.z(), -14, 14)));
            struck.clear();
        }
        if (age < WINDUP || lane == null) return false;
        double p = (age - WINDUP + 1.) / (PERIOD - WINDUP);
        actor = lane.from.mix(lane.to, p);
        return true;
    }

    void step(
            DubkiNetwork net,
            int t,
            Map<UUID, Point> players,
            Map<UUID, Double> heights,
            Map<UUID, DubkiStunts.Impulse> moves) {
        var from = actor;
        boolean van = net.event() == Event.RKN || net.preview() == Event.RKN;
        boolean moving = van ? drive(net.layout, t) : charge(net, players, t);
        if (moving) {
            var side = facing.left();
            for (var e : players.entrySet()) {
                var id = e.getKey();
                if (struck.contains(id) || heights.getOrDefault(id, 0.) > (van ? 2.8 : 1.65))
                    continue;
                var pos = e.getValue();
                // Sweep relative motion. Change IP jumps immediately instead of crossing the lane.
                var last = previous.getOrDefault(id, pos);
                if (pos.distance2(last) > 36) last = pos;
                var rel = new Lane(last.minus(from), pos.minus(actor));
                if (rel.distance2(Point.ORIGIN) > (van ? 1.95 * 1.95 : 1.25 * 1.25)) continue;
                struck.add(id);
                var delta = pos.minus(actor);
                var sign = delta.x() * side.x() + delta.z() * side.z() < 0 ? -1 : 1;
                moves.put(
                        id,
                        new DubkiStunts.Impulse(
                                side.times(sign * (van ? 1.35 : .86)).plus(facing.times(.46)),
                                van ? .6 : .42));
            }
        }
        previous = Map.copyOf(players);
    }
}
