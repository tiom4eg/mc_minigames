package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;
import static me.petr1furious.potatominigames.games.party.PartyScoringCheck.check;

import me.petr1furious.potatominigames.i18n.I18n;

import java.util.*;

final class DubkiEventCheck {
    private static final UUID A = new UUID(0, 1), B = new UUID(0, 2);
    private static final Point NORTH = new Point(0, -9), SOUTH = new Point(0, 9);
    private static final Map<UUID, Point> IDLE = Map.of(A, new Point(6, -5), B, new Point(-6, -5));

    static void run() {
        var seen = EnumSet.noneOf(Event.class);
        var openings = EnumSet.noneOf(Event.class);
        for (int seed = 0; seed < 180; seed++) {
            int size = 1 + seed % 6;
            var n = new DubkiNetwork(random(seed), size);
            var drawn = EnumSet.noneOf(Event.class);
            var players = size == 1 ? Map.of(A, IDLE.get(A)) : IDLE;
            for (int tick = 1; tick <= LIMIT; tick++) {
                Event next = n.preview();
                n.step(players);
                if (n.target() != null)
                    check(n.layout.pads.contains(n.target()), "Event hits a real site");
                if (next != null && n.event() != null) {
                    check(next == n.event() && drawn.add(next), "Announced event starts once");
                    check(
                            tick == (10 + 12 * (drawn.size() - 1)) * SECOND,
                            "A warning leads into a new event every twelve seconds");
                    check(!n.finale(), "The final sprint has no competing event");
                    if (size == 1)
                        check(
                                !Set.of(
                                                Event.PHONE,
                                                Event.COPY,
                                                Event.GROUP,
                                                Event.CABLE,
                                                Event.LETTER)
                                        .contains(next),
                                "Solo events work alone");
                    if (drawn.size() == 1) openings.add(next);
                    seen.add(next);
                }
            }
            check(drawn.size() == 9, "Nine different events in a full round");
        }
        check(
                seen.size() == 32
                        && seen.equals(EnumSet.allOf(Event.class))
                        && openings.size() == 21,
                "Every classic and physical event can open and all 32 events can play");
        for (var locale : List.of(Locale.ENGLISH, Locale.forLanguageTag("ru")))
            for (var event : Event.values()) {
                var text = DubkiHud.tr("soon", 2, DubkiHud.event(event, Site.FREE));
                var plain = I18n.plain(text, locale);
                check(
                        PartyText.width(plain) <= 288 && !plain.contains("<arg:"),
                        "Event preview fits: " + plain);
            }
        cues();
        routes();
        dorm();
        action();
        movement();
        rematches();
        DubkiStuntCheck.run();
        DubkiCampusCheck.run();
    }

    private static void cues() {
        for (var event : Event.values()) {
            var n = during(event);
            int flashes = 0;
            while (n.event() == event) {
                var cue = DubkiHud.cue(n);
                if (cue != null) {
                    flashes++;
                    for (var locale : List.of(Locale.ENGLISH, Locale.forLanguageTag("ru"))) {
                        String banner = I18n.plain(DubkiHud.banner(n), locale);
                        check(PartyText.width(banner) <= 288, "Event instructions fit: " + banner);
                        // An oversized subtitle would replace the action bar or go to chat.
                        String line = I18n.plain(cue, locale);
                        check(
                                !line.isBlank()
                                        && line.lines().count() == 1
                                        && PartyText.width(line) <= 144,
                                "Short subtitle for " + event + ": " + line);
                    }
                }
                if (n.eventAge() == 0) {
                    check(
                            DubkiHud.tr("announce." + DubkiHud.key(event)).equals(cue),
                            "Start cue for " + event);
                }
                if (event == Event.CAPTCHA && n.eventAge() == DubkiStunts.JUMP)
                    check(DubkiHud.tr("captcha.jump").equals(cue), "Prompt the jump at phase two");
                if (event == Event.CAMERA && n.eventAge() == DubkiCampus.HALF)
                    check(DubkiHud.tr("camera.turn").equals(cue), "Turn for the second photo");
                if (event == Event.BUTTON && n.stunts.campus().green())
                    check(flashes == 2, "Show CLICK as soon as green appears");
                n.step(IDLE);
            }
            int expected =
                    switch (event) {
                        case CAPTCHA, CAMERA, BUTTON -> 2;
                        default -> 1;
                    };
            check(
                    flashes == expected && DubkiHud.cue(n) == null,
                    "Only prompt at the start and on a change of action: " + event);
        }
        var group = during(Event.GROUP);
        var outside = new Point(0, 4);
        group.step(Map.of(A, NORTH, B, outside));
        check(group.link(B) == null && group.guide(B) == Site.KZ, "The ordinary route is south");
        var hint = DubkiHud.objective(group, B, outside, 0, false);
        check(
                hint != null
                        && I18n.plain(hint, Locale.ENGLISH)
                                .contains(I18n.plain(DubkiHud.name(Site.NL), Locale.ENGLISH)),
                "Point to the group instead of the nearest empty oak");
        var gym = during(Event.GYM);
        check(
                DubkiHud.objective(gym, A, NORTH, 0, false) != null,
                "Give a stationary runner the sprint instruction");
    }

    private static void rematches() {
        Set<Event> previous = Set.of();
        for (int round = 0; round < 18; round++) {
            // Even identical random draws must give a returning party different events.
            var n = new DubkiNetwork(random(5), round % 2 == 0 ? 2 : 6, previous);
            var played = EnumSet.noneOf(Event.class);
            int seconds =
                    switch (round % 3) {
                        case 0 -> 21;
                        case 1 -> 45;
                        default -> 135;
                    };
            for (int t = 0; t < seconds * SECOND; t++) {
                n.step(IDLE);
                if (n.event() != null) played.add(n.event());
            }
            check(played.equals(n.playedEvents()), "Only started events count, not previews");
            check(Collections.disjoint(previous, played), "No repeats between consecutive matches");
            previous = n.playedEvents();
        }
    }

    // Adjacent Random seeds yield identical first nextInt(4) values on the JDK.
    private static Random random(int index) {
        return new Random(10_007L * index);
    }

    // Use real schedules so that every rule is also exercised through its two-second warning.
    private static DubkiNetwork during(Event wanted) {
        for (int seed = 0; seed < 100; seed++) {
            var n = new DubkiNetwork(random(seed), 2);
            while (n.time() < LIMIT) {
                if (n.preview() == wanted) {
                    for (int i = 0; i < 2 * SECOND; i++)
                        n.step(Map.of(A, NORTH, B, wanted == Event.PHONE ? IDLE.get(B) : SOUTH));
                    check(n.event() == wanted, "Previewed event started");
                    return n;
                }
                n.step(IDLE);
            }
        }
        throw new AssertionError("Event never scheduled: " + wanted);
    }

    private static void routes() {
        var n = during(Event.PREMIUM);
        var center = n.layout.center(Site.HUB);
        n.step(Map.of(A, NORTH, B, center));
        check(n.link(B) == Site.HUB && n.rate(B) > n.rate(A), "Premium lane");
        n.step(Map.of(A, center, B, center));
        check(n.rate(A) == 0 && n.rate(B) == 0, "Premium serves one");
        n = during(Event.PHONE);
        check(B.equals(n.host()), "Player behind gets to share a hotspot");
        n.step(Map.of(A, new Point(1, 9), B, SOUTH));
        check(
                n.link(A) == Site.PHONE && n.rate(A) == 19 && n.rate(B) > 0,
                "Signal follows the host");
        n.step(Map.of(A, n.packet(Site.NL), B, NORTH));
        check(
                n.link(A) == Site.PHONE && n.bonus(A) == 75 && n.packet(Site.NL) == null,
                "A visible diamond is collectible even when the hotspot covers the oak");
        n.step(Map.of(A, SOUTH));
        check(n.host() == null && n.link(A) == Site.KZ, "Host disconnect ends sharing");
        n = during(Event.GROUP);
        int single = n.rate(A);
        n.step(Map.of(A, NORTH, B, NORTH));
        check(
                n.rate(A) > single && n.rate(A) == n.rate(B),
                "Group project reverses crowd pressure");
        n = during(Event.STIPEND);
        n.step(Map.of(A, n.packet(Site.NL), B, SOUTH));
        check(n.bonus(A) == 150, "Double diamond");
        n.step(Map.of(A, n.packet(Site.KZ), B, NORTH));
        check(n.bonus(A) == 300, "Double roaming");
    }

    private static void dorm() {
        for (Event e : List.of(Event.BAN, Event.REVERSE)) {
            var n = during(e);
            var blocked = n.target();
            var other = blocked == Site.NL ? Site.KZ : Site.NL;
            check(n.speed(blocked) == (e == Event.BAN ? 0 : -7), "Blocked or draining");
            check(!n.jam(other), "Gadget cannot close the last oak");
            if (e == Event.REVERSE) {
                var id = blocked == Site.NL ? A : B;
                var hud = I18n.plain(DubkiHud.action(n, id, null), Locale.ENGLISH);
                check(hud.contains("Reverse"), "A draining oak cannot report a download");
            }
            var safe = n.layout.center(other);
            n.step(Map.of(A, safe, B, safe));
            check(n.rate(A) > 0 && n.rate(B) > 0, "Both duelists fit on a sole working oak");
        }
        var n = during(Event.TORRENT);
        check(n.speed(n.target()) > 0 && n.speed(n.target()) <= 6, "Torrent halves rate");
        n = during(Event.BLACKOUT);
        check(n.rate(A) == 0 && n.rate(B) == 0, "Kettle trips both fuses");
        for (int i = 0; i < 2 * SECOND; i++) n.step(Map.of(A, NORTH, B, SOUTH));
        check(n.rate(A) > 0 && n.rate(B) > 0, "Automatic recovery");
    }

    private static void movement() {
        var n = during(Event.GYM);
        n.step(IDLE);
        n.step(IDLE);
        check(n.rate(A) == 0, "Standing still outside a ring is not a workout");
        var run = new Point(7.12, -5);
        n.step(Map.of(A, run, B, IDLE.get(B)), Set.of(), Set.of(A));
        check(n.link(A) == null && n.running(A) && n.rate(A) == 18, "Running works outside Wi-Fi");
        n.step(Map.of(A, run, B, IDLE.get(B)), Set.of(), Set.of(A));
        check(!n.running(A) && n.rate(A) == 0, "No passive gym downloads");
        n.step(IDLE);
        check(!n.running(A) && n.rate(A) == 0, "A push is not a sprint");
        n.step(Map.of(A, NORTH, B, SOUTH), Set.of(), Set.of(A));
        check(!n.running(A) && n.rate(A) == n.speed(Site.NL), "Teleports do not count as strides");

        n = during(Event.SLIPPERS);
        check(n.marks().containsAll(List.of(NORTH, SOUTH)), "Slippers target both starting spots");
        int hits = 0;
        for (int i = 0; i < Event.SLIPPERS.duration; i++) {
            if (n.slipperHit(NORTH) != null) hits++;
            check(n.slipperHit(new Point(3, -9)) == null, "Leaving the circle dodges a slipper");
            if (i < 7) check(hits == 0, "Time to dodge before impact");
            n.step(Map.of(A, NORTH, B, NORTH));
            if (i == 4 * SECOND - 1) check(n.marks().size() == 1, "One mark per cluster");
        }
        check(hits == 2 && n.marks().isEmpty(), "Two volleys and clean expiry");
    }

    private static void action() {
        var n = during(Event.LIBRARY);
        int base = n.rate(A);
        n.step(Map.of(A, NORTH, B, SOUTH), Set.of(A), Set.of());
        check(n.rate(A) == 2 * base, "Sneak for twice the bandwidth");
        n.step(IDLE, Set.of(A), Set.of());
        check(n.rate(A) == 0, "Sneaking outside a ring doesn't download");
        n = during(Event.COPY);
        n.step(Map.of(A, NORTH, B, SOUTH));
        int total = n.progress(A) + n.progress(B);
        int victim = n.progress(B);
        check(
                n.copy(A, B)
                        && n.progress(B) == victim - 75
                        && n.progress(A) + n.progress(B) == total,
                "Copy transfers 1.5%");
        check(!n.copy(A, B) && !n.copy(A, A), "No spam or self credit");
        n = during(Event.PAPERS);
        check(n.papers().size() == 2, "A sheet on every launch pad");
        var sheet = n.papers().iterator().next();
        n.step(Map.of(A, sheet, B, sheet));
        check(
                !n.papers().contains(sheet) && n.bonus(A) + n.bonus(B) == 150,
                "Contested sheet paid once");
        for (int i = 1; i < 4 * SECOND; i++) n.step(IDLE);
        check(n.papers().size() == 2, "Second paper drop");
        for (int i = 0; i < 4 * SECOND; i++) n.step(IDLE);
        check(n.papers().isEmpty() && !n.copy(A, B), "Temporary jobs expire");
        for (double radius : new double[] {0, .5, 5, 9, 10, 11, 16}) {
            n = during(Event.BASS);
            var at = new Point(radius, 0);
            var waves = new HashSet<Integer>();
            int warned = -1;
            for (int i = 0; i < Event.BASS.duration; i++) {
                if (n.waveSoon(at) && warned == -1) warned = i;
                if (n.hitsWave(at, 0) && waves.add(n.wave())) {
                    check(
                            warned >= 0 && i - warned == 2,
                            "Jump cue leads the hit by 8 ticks at " + radius);
                    warned = -1;
                }
                check(!n.hitsWave(at, .95), "A well-timed jump clears the bass");
                n.step(IDLE);
            }
            check(
                    waves.size() == 2 && !n.hitsWave(at, 0) && !n.waveSoon(at),
                    "Two distinct bass pulses, no stale warning");
        }
    }
}
