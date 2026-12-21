package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;
import static me.petr1furious.potatominigames.games.party.PartyScoringCheck.check;

import me.petr1furious.potatominigames.i18n.I18n;

import org.bukkit.Material;

import java.util.*;

final class DubkiCheck {
    private static final UUID A = new UUID(0, 1), B = new UUID(0, 2), C = new UUID(0, 3);
    private static final Point NORTH = new Point(0, -11);
    private static final Point EAST = new Point(11, 0);
    private static final Point CENTER = new Point(0, 0);

    static void run() {
        loadAndRecovery();
        packetRace();
        roaming();
        transitions();
        podium();
        court();
        hud();
        firstPlay();
        System.out.println(
                "Dubki VPN: routing, packets, events, finishes and playable court passed");
    }

    private static void loadAndRecovery() {
        var n = new DubkiNetwork(new Random(5), false);
        var separated = Map.of(A, NORTH, B, EAST);
        n.step(separated);
        check(
                n.link(A) == Site.NL && n.link(B) == Site.FI && n.progress(A) > 0,
                "Walk into a server to download");
        int first = n.progress(A);
        n.step(Map.of(A, NORTH, B, NORTH));
        check(
                n.progress(A) == first && n.status(Site.NL) == Status.FULL && n.rate(A) == 0,
                "The joining client stalls everyone on the same sample");
        n.step(Map.of(A, NORTH, B, CENTER));
        check(
                n.progress(A) == 2 * first && n.link(B) == null,
                "Leaving immediately restores the other client");
        n.step(Map.of(A, NORTH, B, NORTH, C, EAST));
        check(n.rate(A) > 0 && n.rate(A) < first && n.rate(A) == n.rate(B), "Shared bandwidth");
        check(n.jam(Site.FI) && !n.jam(Site.NL), "One short disruption at a time");
        int before = n.progress(C);
        n.step(Map.of(A, NORTH, B, EAST, C, EAST));
        check(n.progress(C) == before && n.status(Site.FI) == Status.JAM, "Jammed transfers halt");
        for (int i = 0; i < 16; i++) n.step(separated);
        check(
                n.rate(B) > 0 && n.link(C) == null && n.load(Site.FI) == 1,
                "Recovery and disconnect");
        var crowd = new LinkedHashMap<UUID, Point>();
        for (int i = 0; i < 16; i++) crowd.put(new UUID(1, i), OAKS.get(i % 4).center);
        n.step(crowd);
        for (var id : crowd.keySet())
            check(n.rate(id) >= 7, "Even a full queue gets at least 0.7%/s when evenly spread");
        int sum = 0;
        for (var site : OAKS) sum += n.speed(site);
        check(sum >= 40, "A balanced 16-player lobby can still average 1%/s before pickups");
    }

    private static void packetRace() {
        var n = new DubkiNetwork(new Random(3), false);
        var roster = Map.of(A, NORTH, B, NORTH, C, EAST);
        for (int i = 0; i < 14; i++) n.step(roster);
        var at = n.packet(Site.NL);
        check(at != null && NORTH.distance2(at) > 4, "Packets reward movement");
        var farther = new Point(at.x() + .45, at.z());
        int old = n.progress(A);
        n.step(Map.of(A, at, B, farther, C, EAST));
        check(
                n.bonus(A) == 125 && n.bonus(B) == 0 && n.progress(A) == old + n.rate(A) + 125,
                "Nearest client wins a single 2.5% burst");
        check(n.packet(Site.NL) == null, "No second pickup while recharging");
        for (int i = 0; i < 15; i++) n.step(roster);
        check(
                n.packet(Site.NL) != null && n.packet(Site.NL).distance2(at) > 9 && n.bonus(A) == 0,
                "Respawn moves the pickup beyond reach");
        var next = n.packet(Site.NL);
        n.step(Map.of(A, next, B, next));
        check(n.bonus(A) == 0 && n.bonus(B) == 0, "No packets from an overloaded oak");
    }

    private static void roaming() {
        var n = new DubkiNetwork(new Random(9), false);
        for (int i = 0; i < 10; i++) n.step(Map.of(A, CENTER));
        n.step(Map.of(A, n.packet(Site.NL)));
        int first = n.progress(A);
        for (int i = 0; i < 12; i++) n.step(Map.of(A, new Point(6, -6)));
        n.step(Map.of(A, n.packet(Site.FI)));
        check(
                n.progress(A) == first + n.rate(A) + 200,
                "A second oak within 6 seconds pays 4% for the detour");
        for (int i = 0; i < 12; i++) n.step(Map.of(A, new Point(6, -6)));
        int before = n.progress(A);
        n.step(Map.of(A, n.packet(Site.FI)));
        check(
                n.progress(A) == before + n.rate(A) + 125,
                "Staying on one oak cannot chain the roaming bonus");
        for (int i = 0; i < 31; i++) n.step(Map.of(A, new Point(6, -6)));
        before = n.progress(A);
        n.step(Map.of(A, n.packet(Site.NL)));
        check(
                n.progress(A) == before + n.rate(A) + 125,
                "An expired roaming window pays base value");
    }

    private static void transitions() {
        var n = new DubkiNetwork(new Random(7), false);
        var players = Map.of(A, NORTH, B, CENTER);
        for (int i = 0; i < 40; i++) n.step(players);
        check(n.preview() == Event.PREMIUM && n.link(B) == null, "Warn before opening the plaza");
        for (int i = 0; i < 10; i++) n.step(players);
        check(
                n.event() == Event.PREMIUM && n.link(B) == Site.HUB && n.rate(B) > n.rate(A),
                "Premium lane");
        n.step(Map.of(A, CENTER, B, CENTER));
        check(n.rate(A) == 0 && n.rate(B) == 0, "Premium serves just one");
        for (int i = 51; i < 110; i++) n.step(Map.of(A, NORTH, B, new Point(5, 5)));
        check(
                n.event() == Event.PHONE && B.equals(n.host()),
                "Player behind gets to share a hotspot");
        n.step(Map.of(A, new Point(9, 1), B, EAST));
        check(
                n.link(A) == Site.PHONE && n.rate(A) > 20 && n.rate(B) > 0,
                "Moving signal follows the host");
        n.step(Map.of(A, n.packet(Site.NL), B, NORTH));
        check(
                n.link(A) == Site.PHONE && n.bonus(A) == 125 && n.packet(Site.NL) == null,
                "A visible diamond is collectible even when the hotspot covers the oak");
        n.step(Map.of(A, new Point(9, 1)));
        check(n.host() == null && n.link(A) == Site.FI, "Leaving ends the mobile signal");

        var seen = EnumSet.noneOf(Event.class);
        var fresh = new DubkiNetwork(new Random(7), false);
        for (int i = 1; i <= 450; i++) {
            var target = fresh.target();
            var stay = target == null ? NORTH : target.center;
            fresh.step(Map.of(A, stay, B, new Point(5, 5)));
            if (fresh.event() == null || target == null) continue;
            boolean first = seen.add(fresh.event());
            if (!first) continue;
            switch (fresh.event()) {
                case BAN, BLACKOUT -> check(fresh.rate(A) == 0, "Blocked");
                case REVERSE -> {
                    check(fresh.rate(A) < 0, "Reverse");
                    String hud = I18n.plain(DubkiHud.action(fresh, A, null), Locale.ENGLISH);
                    check(hud.contains("Reverse"), "A draining oak cannot report a download");
                }
                case TORRENT -> check(fresh.rate(A) > 0 && fresh.rate(A) <= 8, "Half rate");
                default -> {}
            }
        }
        check(
                seen.containsAll(List.of(Event.BAN, Event.BLACKOUT, Event.REVERSE, Event.TORRENT)),
                "Every disruption has an announced window");
    }

    private static void podium() {
        var n = new DubkiNetwork(new Random(10), false);
        var players = Map.of(A, NORTH, B, NORTH, C, new Point(6, 6));
        for (int step = 0; step < 450 && !n.done(); step++) n.step(players);
        check(
                n.done() && n.progress(A) == n.progress(B) && n.progress(A) > n.progress(C),
                "Synchronized finish");
        var result = n.result(players.keySet());
        check(
                result.place(A) == 1 && result.place(B) == 1 && result.place(C) == 3,
                "Shared first skips second");
        check(n.result(Set.of(B, C)).place(C) == 2, "Withdrawals cannot keep a podium place");
        int score = n.progress(A);
        n.step(Map.of(A, EAST));
        check(n.progress(A) == score, "Presentation cannot alter results");
        var solo = new DubkiNetwork(new Random(17), false);
        int steps = 0;
        while (!solo.done() && steps++ < 450) {
            var at = solo.packet(Site.NL);
            solo.step(Map.of(A, at == null ? NORTH : at));
        }
        check(
                steps < 450 && solo.progress(A) == 5000,
                "An active player can reach 100% before timeout");
        var idle = new DubkiNetwork(new Random(17), false);
        for (int i = 0; i < 449; i++) idle.step(Map.of(A, new Point(5, 5)));
        check(!idle.done(), "Full 90 s clock");
        idle.step(Map.of(A, new Point(5, 5)));
        check(
                idle.done() && idle.result(Set.of(A)).places().isEmpty(),
                "No AFK award on an idle court");
    }

    private static void hud() {
        var network = new DubkiNetwork(new Random(17), false);
        for (int i = 0; i < 450; i++) {
            network.step(Map.of(A, new Point(5, 5), B, new Point(-5, -5)));
            for (var locale : List.of(Locale.ENGLISH, Locale.forLanguageTag("ru"))) {
                String banner = I18n.plain(DubkiHud.banner(network), locale);
                check(!banner.isBlank() && PartyText.width(banner) <= 288, "Boss bar: " + banner);
                if (i % 5 == 0)
                    for (var site : PADS) {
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
        }
        var n = new DubkiNetwork(new Random(11), true);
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
        n.step(Map.of(A, forA.center, B, forB.center));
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
        n.step(Map.of(A, EAST, B, new Point(0, -6)));
        check(n.guide(B) == Site.NL, "Guide picks the nearest open ring");
        while (n.time() < 10) n.step(Map.of(A, CENTER, B, CENTER));
        n.step(Map.of(A, n.packet(Site.NL), B, CENTER));
        n.step(Map.of(A, n.packet(Site.FI), B, CENTER));
        check(n.bonus(A) == 125, "Tournament diamonds always have the same value");
        for (int i = 12; i < 450; i++) {
            n.step(Map.of(A, new Point(6, 6), B, new Point(-6, -6)));
            check(
                    n.event() == null
                            || Set.of(Event.PREMIUM, Event.PHONE, Event.BAN).contains(n.event()),
                    "Tournament events only add a fast zone or close a ring");
            for (var site : OAKS)
                check(n.speed(site) >= 0, "Tournament progress never runs backwards");
        }
    }

    private static void court() {
        var tiles = new HashMap<List<Integer>, Material>();
        DubkiArena.build((x, y, z, m) -> tiles.put(List.of(x, y, z), m));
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
        for (int x = -18; x <= 18; x++)
            for (int z = -18; z <= 18; z++) {
                check(tiles.containsKey(List.of(x, 0, z)), "Continuous courtyard");
                if (Math.max(Math.abs(x), Math.abs(z)) <= 14
                        && Math.min(Math.abs(x), Math.abs(z)) <= 10)
                    for (int y = 1; y <= 3; y++)
                        check(
                                !tiles.containsKey(List.of(x, y, z)),
                                "Open sprint route at " + x + "," + z);
            }
        for (var site : OAKS) {
            int x = (int) site.center.x(), z = (int) site.center.z();
            check(
                    tiles.get(List.of(x, 0, z)) == Material.SEA_LANTERN,
                    "Illuminated connection point");
            for (int i = 0; i < 4; i++) {
                var p = site.pickup(i);
                check(p.distance2(site.center) < 14, "All pickup points inside an oak");
            }
        }
        for (int sx : List.of(-1, 1))
            for (int sz : List.of(-1, 1)) {
                check(
                        DubkiArena.boost(new Point(sx * 6, sz * 6))
                                && !DubkiArena.boost(new Point(sx * 8, sz * 8))
                                && tiles.get(List.of(sx * 6, 0, sz * 6))
                                        == Material.HONEYCOMB_BLOCK,
                        "Gold launch tiles coincide with sprint lanes");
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
