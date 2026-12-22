package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;
import static me.petr1furious.potatominigames.games.party.PartyScoringCheck.check;

import java.util.*;

final class DubkiStuntCheck {
    private static final UUID A = new UUID(0, 1), B = new UUID(0, 2), C = new UUID(0, 3);
    private static final Point MID = new Point(0, 0),
            NORTH = new Point(0, -9),
            SOUTH = new Point(0, 9);
    private static final Map<UUID, Point> IDLE = Map.of(A, new Point(7, -3), B, new Point(-7, -3));

    static void run() {
        pacing();
        raid();
        dean();
        chase();
        cable();
        cloud();
        captcha();
        bin();
    }

    private static void pacing() {
        Set<Event> previous = Set.of();
        var rng = new Random(65091);
        int raids = 0;
        var action =
                Set.of(
                        Event.DEAN,
                        Event.CABLE,
                        Event.BIN,
                        Event.GOOSE,
                        Event.CLOUD,
                        Event.CAPTCHA,
                        Event.COOKIE,
                        Event.PARCEL,
                        Event.DERBY,
                        Event.CAMERA,
                        Event.LETTER);
        var additions =
                Set.of(
                        Event.COOKIE,
                        Event.PARCEL,
                        Event.DERBY,
                        Event.CAMERA,
                        Event.LETTER,
                        Event.REWIND,
                        Event.SUPPORT,
                        Event.PRESS,
                        Event.NOODLES,
                        Event.BUTTON);
        for (int i = 0; i < 2000; i++) {
            var deck = Event.draw(rng, false, previous);
            check(
                    Collections.disjoint(deck, previous) && Set.copyOf(deck).size() == 9,
                    "No stale material in a rematch");
            for (int t : List.of(0, 3, 6)) {
                check(
                        !Collections.disjoint(deck.subList(t, t + 3), additions),
                        "A new mechanic in each act");
                if (t > 0)
                    check(
                            deck.get(t - 1) != Event.AD || deck.get(t) != Event.GOOSE,
                            "Space out consecutive chases");
                check(
                        action.contains(deck.get(t)) != action.contains(deck.get(t + 1)),
                        "One physical set piece and one ordinary event before each disruption");
                check(
                        deck.get(t + 2) != Event.AD
                                || !deck.subList(t, t + 2).contains(Event.GOOSE),
                        "Space out the two chases");
            }
            if (deck.contains(Event.RKN)) {
                raids++;
                check(
                        deck.get(2) == Event.RKN,
                        "The van has time to leave before the next preview and finale");
            }
            previous = Set.copyOf(deck);
        }
        check(raids > 480 && raids < 640, "An occasional visit, not every other round");
    }

    static DubkiNetwork preview(Event wanted, int size) {
        for (int seed = 0; seed < 100; seed++) {
            var n = new DubkiNetwork(new Random(seed * 10007L), size);
            for (int i = 0; i < LIMIT; i++) {
                n.step(IDLE);
                if (n.preview() == wanted) return n;
            }
        }
        throw new AssertionError("No preview for " + wanted);
    }

    static DubkiNetwork start(Event wanted, Map<UUID, Point> players) {
        var n = preview(wanted, players.size());
        for (int i = 0; i < 2 * SECOND; i++) n.step(players);
        check(n.event() == wanted, "Event starts on cue");
        return n;
    }

    private static void raid() {
        for (int size : List.of(2, 4, 16)) {
            var n = preview(Event.RKN, size);
            var s = n.stunts;
            var lane = s.lane();
            check(
                    lane != null && s.closed() == null && s.impulse(A) == null,
                    "Show the route before damaging or closing anything");
            var site = n.layout.oaks.getFirst();
            var a = n.layout.center(site);
            var b = n.layout.center(n.layout.oaks.get(1));
            var players = new LinkedHashMap<UUID, Point>();
            players.put(A, a);
            players.put(B, b);
            for (int j = 2; j < size; j++) {
                var oak = n.layout.oaks.get(j % n.layout.oaks.size());
                players.put(new UUID(0, j + 1), n.layout.center(oak));
            }
            n.jam(site);
            for (int i = 0; i < 2 * SECOND; i++) n.step(players);
            check(n.event() == Event.RKN && s.lane().equals(lane), "The van follows its warning");
            int hits = 0;
            var broken = EnumSet.noneOf(Site.class);
            for (int i = 0; i < Event.RKN.duration; i++) {
                var closed = s.closed();
                if (closed != null) {
                    broken.add(closed);
                    check(
                            n.speed(closed) == 0 && n.status(closed) == Status.CLOSED,
                            "Hit oak is offline");
                    check(
                            n.layout.oaks.stream().anyMatch(x -> n.speed(x) > 0),
                            "Always a live route");
                    check(
                            n.layout.oaks.stream()
                                            .filter(x -> n.speed(x) > 0)
                                            .mapToInt(n::capacity)
                                            .sum()
                                    >= size,
                            "The surviving servers have room for the entire group");
                    if (size == 2)
                        check(
                                !n.jam(closed == Site.NL ? Site.KZ : Site.NL),
                                "Last connection cannot be jammed");
                }
                if (s.impulse(A) != null) hits++;
                n.step(players);
            }
            check(
                    broken.size() == Math.min(3, n.layout.oaks.size()),
                    "Van actually crosses the courtyard twice");
            check(hits <= 2 && (size != 2 || hits == 2), "At most one collision per pass");
            check(
                    s.actor() == null && s.closed() == null && s.lane() == null,
                    "Crash restores the arena");
        }
    }

    private static void dean() {
        var n = preview(Event.DEAN, 2);
        for (int i = 0; i < 2 * SECOND; i++) n.step(Map.of(A, NORTH, B, IDLE.get(B)));
        var line = n.stunts.lane();
        check(line != null && line.distance2(NORTH) < .01, "Dean aims at the current leader");
        int bumped = 0;
        for (int i = 0; i < 12; i++) {
            n.step(Map.of(A, new Point(5, -9), B, NORTH));
            if (n.stunts.impulse(B) != null) bumped++;
            check(n.stunts.impulse(A) == null, "A sidestep beats a locked charge");
        }
        check(bumped == 1, "A bystander can take the hit");
    }

    private static void chase() {
        var n = start(Event.AD, Map.of(A, NORTH, B, SOUTH));
        for (int i = 0; i < Event.AD.duration; i++) n.step(Map.of(A, NORTH, B, SOUTH));
        check(
                n.event() == null && n.stunts.actor() == null && n.rate(A) > 0 && n.rate(B) > 0,
                "An ignored ad expires without leaving anyone offline");
        n = start(Event.AD, Map.of(A, NORTH, B, SOUTH));
        var s = n.stunts;
        check(
                n.rate(A) == 0 && n.rate(B) == 0 && s.actor() != null,
                "Everyone sees the same blocking ad");
        var cross = s.actor();
        n.step(Map.of(A, cross, B, SOUTH));
        check(
                !cross.equals(s.actor()) && s.award(A) == 0,
                "The close button dodges the first attempt");
        for (int i = 0; i < 10 && s.actor() != null; i++) {
            var pos = s.actor();
            n.step(Map.of(A, pos, B, pos));
        }
        check(
                s.actor() == null && s.award(A) + s.award(B) == 250 && n.speed(Site.NL) > 0,
                "One skip, one prize, immediate restoration");
        n.step(Map.of(A, NORTH, B, SOUTH));
        check(s.award(A) + s.award(B) == 0 && n.rate(A) > 0, "The ad stays gone");
        for (int t = 0; t < 2 * SECOND; t++) n.step(IDLE);
        check(n.event() == null, "The ad vacates the HUD promptly after someone skips it");
        n = start(Event.AD, IDLE);
        s = n.stunts;
        check(!s.click(A, NORTH), "No remote ad clicks");
        var hand = new Point(0, 2.95);
        check(s.click(A, hand), "Button can be clicked within reach");
        n.step(Map.of(A, hand, B, NORTH));
        check(s.dodge() >= 0 && s.award(A) == 0, "First click makes it bolt too");
        var chase = s.actor().plus(hand);
        n.step(Map.of(A, chase, B, NORTH));
        check(s.actor() != null, "A click cannot carry into the next sample");
        check(s.click(A, chase), "Second click accepted");
        n.step(Map.of(A, chase, B, NORTH));
        check(s.award(A) == 250 && !s.click(A, chase), "Only the visible button pays");
        n = start(Event.GOOSE, IDLE);
        s = n.stunts;
        n.step(Map.of(A, s.actor(), B, SOUTH));
        check(A.equals(s.carrier()), "Catch the goose");
        for (int i = 0; i < SECOND; i++) n.step(IDLE);
        check(s.steal(B, A) && !s.steal(A, B), "A punch takes possession without instant tag-back");
        while (n.eventAge() < Event.GOOSE.duration - 2) n.step(IDLE);
        int before = n.progress(B);
        n.step(IDLE);
        check(
                n.progress(B) == before + 250 && s.award(A) == 0,
                "Only the final holder gets the paper back");
        n.step(IDLE);
        check(s.carrier() == null && s.actor() == null && !s.steal(A, B), "No stale goose");
        n = start(Event.GOOSE, IDLE);
        n.step(Map.of(A, n.stunts.actor(), B, SOUTH));
        n.step(Map.of(B, SOUTH));
        check(
                n.stunts.carrier() == null && n.stunts.actor() != null,
                "A departing holder drops the goose");
    }

    private static void cable() {
        var players = Map.of(A, NORTH, B, SOUTH);
        var n = start(Event.CABLE, players);
        check(
                n.stunts.partner(A).id().equals(B) && n.stunts.partner(A).at().equals(SOUTH),
                "The tug warning points to your partner");
        int pulls = 0;
        for (int i = 0; i < 10; i++) {
            var tug = n.stunts.impulse(A);
            if (tug != null) {
                pulls++;
                check(
                        tug.flat().z() > 0 && n.stunts.impulse(B).flat().z() < 0,
                        "Tug toward each other");
            }
            n.step(players);
        }
        check(pulls >= 1 && pulls <= 2, "Room to move between tugs");
        n.step(Map.of(A, NORTH, B, NORTH));
        check(n.stunts.partner(A) == null, "No warning on a slack cable");
        check(
                n.stunts.impulse(A) == null && n.rate(A) > 0 && n.rate(B) > 0,
                "A duo can share one oak");
        n = start(Event.CABLE, Map.of(A, NORTH, B, SOUTH, C, MID));
        check(n.stunts.cables().size() == 2, "Odd party has a trio");
        n.step(Map.of(A, NORTH, B, SOUTH));
        check(n.stunts.cables().size() == 1, "No ghost anchor after a disconnect");
    }

    private static void cloud() {
        var n = start(Event.CLOUD, IDLE);
        var pad = n.layout.boosts.getFirst();
        var players = Map.of(A, pad, B, pad);
        n.step(players);
        check(
                n.stunts.impulse(A).up() > .9 && n.stunts.award(A) == 0,
                "Gold launches, ground contact alone is insufficient");
        n.step(players, Set.of(), Set.of(), Map.of(A, 3.8, B, 3.8));
        check(
                n.stunts.award(A) + n.stunts.award(B) == 150 && !n.stunts.clouds().contains(pad),
                "One mid-air prize per cloud");
        for (int i = 0; i < 18; i++) {
            n.step(players);
            check(n.stunts.impulse(A) == null, "No repeated launch without leaving the pad");
        }
        check(n.stunts.clouds().contains(pad), "Cloud refills");
    }

    private static void captcha() {
        var n = start(Event.CAPTCHA, IDLE);
        int before = n.progress(A);
        for (int t = 0; t < 6; t++) n.step(IDLE, Set.of(A), Set.of());
        n.step(Map.of(A, MID, B, SOUTH), Set.of(A), Set.of());
        check(n.stunts.growth(A) == 1, "A push uproots the sapling");
        for (int t = 0; t < 12; t++) n.step(IDLE, Set.of(A), Set.of());
        check(!n.stunts.rooted(B), "No passive bonus");
        check(n.stunts.rooted(A) && n.progress(A) == before + 150, "A still crouch grows an oak");
        for (int t = 0; t < 5; t++) n.step(IDLE, Set.of(A), Set.of());
        check(n.progress(A) == before + 150, "The second half never rewards holding Shift");
        n.step(IDLE, Set.of(), Set.of(), Map.of(A, 1.1));
        check(n.stunts.award(A) == 150 && !n.stunts.rooted(A), "Now even oaks have to jump");
        n.step(IDLE);
        n.step(IDLE, Set.of(), Set.of(), Map.of(A, 1.1, B, 1.1));
        check(
                n.stunts.award(A) == 0 && n.stunts.award(B) == 150,
                "One jump bonus, even if you missed the first test");
    }

    private static void bin() {
        var n = start(Event.BIN, IDLE);
        n.step(IDLE, Set.of(A), Set.of());
        check(
                n.stunts.impulse(A) == null && n.stunts.impulse(B).flat().x() > 0,
                "Sneaking anchors against the bin");
        n.step(Map.of(A, MID, B, SOUTH));
        check(
                n.stunts.impulse(A).up() > .5 && n.stunts.award(A) == 100,
                "Recover the file and get spat out");
        for (int i = 0; i < 20; i++) {
            n.step(Map.of(A, MID, B, SOUTH));
            check(n.stunts.award(A) == 0, "No camping for repeat file recovery");
        }
    }
}
