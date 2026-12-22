package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;
import static me.petr1furious.potatominigames.games.party.PartyScoringCheck.check;

import me.petr1furious.potatominigames.i18n.I18n;

import org.bukkit.Material;

import java.util.*;

final class DubkiCheck {
    private static final UUID A = new UUID(0, 1), B = new UUID(0, 2), C = new UUID(0, 3);
    private static final Point NORTH = new Point(0, -9);
    private static final Point SOUTH = new Point(0, 9);
    private static final Point CENTER = new Point(0, 0);

    static void run() {
        check(LIMIT == 135 * SECOND && 20 == STEP * SECOND, "Exactly 135 seconds at 20 TPS");
        smallLobbies();
        DubkiEventCheck.run();
        loadAndRecovery();
        packetRace();
        pickupPace();
        roaming();
        podium();
        court();
        hud();
        firstPlay();
        System.out.println(
                "Dubki VPN: routing, packets, events, finishes and playable court passed");
    }

    private static void smallLobbies() {
        for (int size = 1; size <= 16; size++) {
            var n = new DubkiNetwork(new Random(37), size);
            int count = size <= 3 ? 2 : size <= 5 ? 3 : 4;
            var layout = n.layout;
            check(
                    layout.oaks.size() == count && layout.pads.size() == count + 1,
                    "Match the number of oak servers to a lobby of " + size);
            var speeds = new HashSet<Integer>();
            var signals = new HashSet<Integer>();
            for (Site site : layout.oaks) {
                speeds.add(n.speed(site));
                signals.add(n.signal(site));
                for (Site other : layout.oaks)
                    if (n.speed(site) > n.speed(other))
                        check(
                                n.signal(site) > n.signal(other),
                                "Stronger signal on the faster oak");
            }
            check(
                    speeds.size() == count
                            && Collections.max(speeds) - Collections.min(speeds) == 6
                            && (size > 5 || speeds.containsAll(Set.of(13, 7))),
                    "Distinct speeds even with two servers");
            check(signals.size() == count && signals.containsAll(Set.of(1, 4)), "Signal contrast");
            for (int i = 0; i < 10; i++) n.step(Map.of(A, CENTER));
            for (Site site : DubkiLayout.SQUARE.oaks) {
                if (layout.oaks.contains(site)) continue;
                check(
                        n.speed(site) == 0
                                && n.packet(site) == null
                                && n.capacity(site) == 0
                                && !n.jam(site),
                        "Absent servers have no connection, collectible or gadget target");
            }
            check(n.guide(A) != null && layout.oaks.contains(n.guide(A)), "Route to a real oak");
            check(n.layout == layout, "No terrain changes when players leave");
        }
        var n = new DubkiNetwork(new Random(19), 2);
        n.step(Map.of(A, NORTH, B, SOUTH));
        var fastest = n.speed(Site.NL) > n.speed(Site.KZ) ? Site.NL : Site.KZ;
        String label = I18n.plain(DubkiHud.label(n, fastest), Locale.ENGLISH);
        check(
                label.contains("%/s") && label.contains("▂▄▆█") && label.contains("1/1"),
                "A yellow ring still shows its speed and four signal bars");
        n.step(Map.of(A, NORTH, B, NORTH));
        check(n.signal(Site.NL) == 0 && n.signal(Site.KZ) == 4, "Overloaded oak goes dark");
        check((n.guide(A) == Site.KZ) != (n.guide(B) == Site.KZ), "One arrow for one vacancy");
        var original = n.guide(A) == null ? B : A;
        var other = original.equals(A) ? B : A;
        for (int i = 0; i < 2 * SECOND - 1; i++) {
            n.step(Map.of(A, NORTH, B, NORTH));
            check(
                    n.guide(original) == Site.KZ && n.guide(other) == null,
                    "Allow time to react to an arrow");
        }
        n.step(Map.of(A, NORTH, B, NORTH));
        check(
                n.guide(other) == Site.KZ && n.guide(original) == null,
                "Pass the arrow when a duelist stays put");
        n.step(Map.of(original, NORTH, other, SOUTH));
        check(n.rate(original) > 0 && n.rate(other) > 0, "Either player can resolve a standoff");
    }

    private static void loadAndRecovery() {
        var n = new DubkiNetwork(new Random(5), 2);
        var separated = Map.of(A, NORTH, B, SOUTH);
        n.step(separated);
        check(
                n.link(A) == Site.NL && n.link(B) == Site.KZ && n.progress(A) > 0,
                "Walk into a server to download");
        int first = n.progress(A);
        n.step(Map.of(A, NORTH, B, NORTH));
        check(
                n.progress(A) == first && n.status(Site.NL) == Status.FULL && n.rate(A) == 0,
                "The joining client stalls everyone on the same sample");
        var row = I18n.plain(DubkiHud.row(n, Site.NL), Locale.ENGLISH);
        check(row.contains("2/1"), "The sidebar still shows how crowded a stalled oak is");
        n.step(Map.of(A, NORTH, B, CENTER));
        check(
                n.progress(A) == 2 * first && n.link(B) == null,
                "Leaving immediately restores the other client");
        n.step(Map.of(A, NORTH, B, NORTH, C, SOUTH));
        check(n.rate(A) > 0 && n.rate(A) < first && n.rate(A) == n.rate(B), "Shared bandwidth");
        check(n.jam(Site.KZ) && !n.jam(Site.NL), "One short disruption at a time");
        int before = n.progress(C);
        n.step(Map.of(A, NORTH, B, SOUTH, C, SOUTH));
        check(n.progress(C) == before && n.status(Site.KZ) == Status.JAM, "Jammed transfers halt");
        for (int i = 0; i < 16; i++) n.step(separated);
        check(
                n.rate(B) > 0 && n.link(C) == null && n.load(Site.KZ) == 1,
                "Recovery and disconnect");
        n = new DubkiNetwork(new Random(8), 16);
        var crowd = new LinkedHashMap<UUID, Point>();
        for (int i = 0; i < 16; i++)
            crowd.put(new UUID(1, i), n.layout.center(n.layout.oaks.get(i % 4)));
        n.step(crowd);
        for (var id : crowd.keySet())
            check(n.rate(id) >= 5, "Even a full queue gets at least 0.5%/s when evenly spread");
        int sum = 0;
        for (var site : n.layout.oaks) sum += n.speed(site);
        check(sum >= 28, "A balanced 16-player lobby can still average 0.7%/s before pickups");
    }

    private static void packetRace() {
        var n = new DubkiNetwork(new Random(3), 3);
        var roster = Map.of(A, NORTH, B, NORTH, C, SOUTH);
        for (int i = 0; i < 14; i++) n.step(roster);
        var at = n.packet(Site.NL);
        check(at != null && NORTH.distance2(at) > 4, "Packets reward movement");
        var farther = new Point(at.x() + .45, at.z());
        int old = n.progress(A);
        n.step(Map.of(A, at, B, farther, C, SOUTH));
        check(
                n.bonus(A) == 75 && n.bonus(B) == 0 && n.progress(A) == old + n.rate(A) + 75,
                "Nearest client wins a single 1.5% burst");
        check(n.packet(Site.NL) == null, "No second pickup while recharging");
        for (int i = 0; i < 15; i++) n.step(roster);
        check(
                n.packet(Site.NL) != null && n.packet(Site.NL).distance2(at) > 9 && n.bonus(A) == 0,
                "Respawn moves the pickup beyond reach");
        var next = n.packet(Site.NL);
        n.step(Map.of(A, next, B, next));
        check(n.bonus(A) == 0 && n.bonus(B) == 0, "No packets from an overloaded oak");
    }

    private static void pickupPace() {
        for (int size : List.of(2, 3, 5, 6, 16)) {
            var n = new DubkiNetwork(new Random(17), size);
            var roster = new LinkedHashMap<UUID, Point>();
            for (int i = 1; i <= size; i++) roster.put(new UUID(0, i), CENTER);
            for (int t = 0; t < 2 * SECOND; t++) n.step(roster);
            roster.put(A, n.packet(Site.NL));
            n.step(roster);
            check(n.bonus(A) == BURST, "First pickup uses the shared rules");
            roster.put(A, CENTER);
            int delay = size == 2 ? 14 : size <= 5 ? 12 : 10;
            for (int t = 1; t <= delay; t++) {
                n.step(roster);
                check((n.packet(Site.NL) != null) == (t == delay), "Diamond refill for " + size);
            }
        }
    }

    private static void roaming() {
        var n = new DubkiNetwork(new Random(9), 2);
        for (int i = 0; i < 10; i++) n.step(Map.of(A, CENTER));
        n.step(Map.of(A, n.packet(Site.NL)));
        int first = n.progress(A);
        for (int i = 0; i < 12; i++) n.step(Map.of(A, new Point(6, -6)));
        n.step(Map.of(A, n.packet(Site.KZ)));
        check(
                n.progress(A) == first + n.rate(A) + 150,
                "A second oak within 6 seconds pays 3% for the detour");
        for (int i = 0; i < 14; i++) n.step(Map.of(A, new Point(6, -6)));
        int before = n.progress(A);
        n.step(Map.of(A, n.packet(Site.KZ)));
        check(
                n.progress(A) == before + n.rate(A) + 75,
                "Staying on one oak cannot chain the roaming bonus");
        var late = new DubkiNetwork(new Random(9), 2);
        for (int i = 0; i < 10; i++) late.step(Map.of(A, CENTER));
        late.step(Map.of(A, late.packet(Site.KZ)));
        for (int i = 0; i < 31; i++) late.step(Map.of(A, CENTER));
        late.step(Map.of(A, late.packet(Site.NL)));
        check(late.bonus(A) == 75, "An expired roaming window pays base value");
    }

    private static void podium() {
        var n = new DubkiNetwork(new Random(10), 3);
        var players = Map.of(A, NORTH, B, NORTH, C, new Point(6, 6));
        for (int step = 0; step < LIMIT && !n.done(); step++) n.step(players);
        check(
                n.done() && n.progress(A) == n.progress(B) && n.progress(A) > n.progress(C),
                "Synchronized finish");
        var result = n.result(players.keySet());
        check(
                result.place(A) == 1 && result.place(B) == 1 && result.place(C) == 3,
                "Shared first skips second");
        check(n.result(Set.of(B, C)).place(C) == 2, "Withdrawals cannot keep a podium place");
        int score = n.progress(A);
        n.step(Map.of(A, SOUTH));
        check(n.progress(A) == score, "Presentation cannot alter results");
        var solo = new DubkiNetwork(new Random(17), 1);
        int steps = 0;
        while (!solo.done() && steps++ < LIMIT) {
            var at = solo.packet(Site.NL);
            solo.step(Map.of(A, at == null ? NORTH : at));
        }
        check(
                steps < LIMIT && solo.progress(A) == 5000,
                "An active player can reach 100% before timeout");
        var idle = new DubkiNetwork(new Random(17), 1);
        for (int i = 0; i < LIMIT - 1; i++) idle.step(Map.of(A, new Point(5, 5)));
        check(!idle.done(), "Full 135 s clock");
        idle.step(Map.of(A, new Point(5, 5)));
        check(
                idle.done() && idle.result(Set.of(A)).places().isEmpty(),
                "No AFK award on an idle court");
    }

    private static void hud() {
        var network = new DubkiNetwork(new Random(17), 2);
        for (int i = 0; i < LIMIT; i++) {
            network.step(Map.of(A, new Point(5, 5), B, new Point(-5, -5)));
            check(network.finale() == (i + 1 >= 117 * SECOND), "Double speed spans the last 18 s");
            for (var locale : List.of(Locale.ENGLISH, Locale.forLanguageTag("ru"))) {
                String banner = I18n.plain(DubkiHud.banner(network), locale);
                check(!banner.isBlank() && PartyText.width(banner) <= 288, "Boss bar: " + banner);
                if (i % 5 == 0)
                    for (var site : network.layout.pads) {
                        String label = I18n.plain(DubkiHud.label(network, site), locale);
                        check(
                                label.contains("/") && !label.contains("<arg:"),
                                "Localized capacity on " + site);
                    }
            }
        }
    }

    private static void firstPlay() {
        var context =
                new PartyRoundContext(
                        null, List.of(), PartyRoundOptions.party(), (reason, result) -> {});
        var round =
                (PartySurvivalSession) PartyRoundFactory.create("dubki_vpn", null, null, context);
        for (var locale : List.of(Locale.ENGLISH, Locale.forLanguageTag("ru"))) {
            String instruction = I18n.plain(round.instructions(), locale);
            check(
                    instruction.contains("100%") && PartyText.width(instruction) <= 288,
                    "The goal fits above the hotbar: " + instruction);
            var opening = new DubkiNetwork(new Random(11), 2);
            opening.step(Map.of(A, NORTH, B, SOUTH));
            check(
                    I18n.plain(DubkiHud.banner(opening), locale).equals(instruction),
                    "Keep the goal visible until the first preview");
            for (String key : List.of("dash", "cable", "swap", "block", "ddos")) {
                var action = DubkiHud.tr("use." + key);
                String text = I18n.plain(action, locale);
                String bar = I18n.plain(DubkiHud.action(opening, A, action), locale);
                check(
                        text.startsWith(locale.equals(Locale.ENGLISH) ? "Right-click" : "ПКМ")
                                && text.lines().count() == 1
                                && PartyText.width(bar) + PartyText.width("9") <= 288,
                        "One short item action beside the meter: " + bar);
            }
        }
        var n = new DubkiNetwork(new Random(11), 6);
        var left = new Point(-.2, -11);
        var right = new Point(.2, -11);
        n.step(Map.of(A, right, B, new Point(.5, -11)));
        var forA = n.guide(A);
        var forB = n.guide(B);
        check(
                forA != null && forB != null && forA != forB,
                "Do not send both runners to one free slot");
        n.step(Map.of(A, right, B, left));
        check(n.guide(A) == forA && n.guide(B) == forB, "A small bump cannot flip routes");
        n.step(Map.of(A, n.layout.center(forA), B, n.layout.center(forB)));
        check(
                n.rate(A) > 0 && n.rate(B) > 0 && n.guide(A) == null && n.guide(B) == null,
                "Following the two arrows immediately restores both downloads");
        n.step(Map.of(A, NORTH, B, new Point(0, -6)));
        check(
                n.guide(B) != null && n.guide(B) != Site.NL,
                "Never send a new player into a packed ring");
        n.step(Map.of(A, NORTH, B, NORTH));
        var suggestion = n.guide(A);
        check(
                suggestion != null && suggestion != Site.NL && suggestion != Site.HUB,
                "Leave red for an open oak");
        n.step(Map.of(A, SOUTH, B, new Point(0, -6)));
        check(n.guide(B) == Site.NL, "Guide picks the nearest open ring");
    }

    private static void court() {
        for (var layout : DubkiLayout.values()) court(layout);
        for (int size = 1; size <= 16; size++) {
            var spawns = new ArrayList<Point>();
            for (int i = 0; i < size; i++) {
                var start = DubkiArena.spawn(i, size);
                for (var other : spawns)
                    check(start.distance2(other) > 1, "Spawn lanes are separate");
                spawns.add(start);
                check(start.distance2(CENTER) < 16, "Equal central start");
            }
        }
    }

    private static void court(DubkiLayout layout) {
        var tiles = new HashMap<List<Integer>, Material>();
        Scenery court = (x, y, z, m) -> tiles.put(List.of(x, y, z), m);
        DubkiArena.build(court, layout);
        var sliced = new HashMap<List<Integer>, Material>();
        int[] writes = {0};
        DubkiArena arena =
                new DubkiArena(
                        (x, y, z, m) -> {
                            writes[0]++;
                            sliced.put(List.of(x, y, z), m);
                        },
                        layout);
        check(sliced.size() == 81, "Only the starting platform is placed before teleport");
        for (int x = -4; x <= 4; x++)
            for (int z = -4; z <= 4; z++)
                check(sliced.containsKey(List.of(x, 0, z)), "Safe floor under every starting lane");
        boolean ready;
        do {
            writes[0] = 0;
            ready = arena.buildSlice(512);
            check(writes[0] > 0 && writes[0] <= 512, "Bounded main-thread build");
        } while (!ready);
        check(sliced.equals(tiles), "Sliced court matches the complete plan");
        for (int x = -18; x <= 18; x++)
            for (int z = -18; z <= 18; z++) {
                check(tiles.containsKey(List.of(x, 0, z)), "Continuous courtyard");
                Point p = new Point(x, z);
                check(
                        layout.boost(p)
                                == (tiles.get(List.of(x, 0, z)) == Material.HONEYCOMB_BLOCK
                                        || (tiles.get(List.of(x, 0, z)) == Material.GOLD_BLOCK
                                                && !layout.covers(Site.HUB, p))),
                        "Boost cross at " + p);
                if (layout.pads.stream().anyMatch(site -> layout.covers(site, p))
                        || p.distance2(CENTER) <= 121)
                    for (int y = 1; y <= 3; y++)
                        check(!tiles.containsKey(List.of(x, y, z)), "Open run at " + p);
            }
        for (var site : layout.oaks) {
            int x = (int) layout.center(site).x(), z = (int) layout.center(site).z();
            check(
                    tiles.get(List.of(x, 0, z)) == Material.SEA_LANTERN,
                    "Illuminated connection point");
            for (int i = 0; i < 4; i++) {
                var p = layout.pickup(site, i);
                check(p.distance2(layout.center(site)) < 14, "All pickup points inside an oak");
            }
            for (int strength = 0; strength <= 4; strength++) {
                DubkiArena.signal(court, layout, site, strength);
                int lit = 0;
                for (int level : List.of(5, 7, 9, 11))
                    if (tiles.get(List.of(x, level, z)) == Material.SEA_LANTERN) lit++;
                check(lit == strength, "Crown reflects the current Wi-Fi signal");
            }
        }
        for (Point boost : layout.boosts) {
            check(
                    layout.boost(boost)
                            && tiles.get(List.of((int) boost.x(), 0, (int) boost.z()))
                                    == Material.HONEYCOMB_BLOCK,
                    "Boost tile");
            check(
                    layout.pads.stream().noneMatch(s -> layout.covers(s, boost)),
                    "Boosts connect rings");
        }
        for (int i = -18; i <= 18; i++)
            for (int y = 1; y <= 4; y++)
                for (int edge : List.of(-19, 19))
                    check(
                            tiles.containsKey(List.of(edge, y, i))
                                    && tiles.containsKey(List.of(i, y, edge)),
                            "Sealed outer edge");
    }
}
