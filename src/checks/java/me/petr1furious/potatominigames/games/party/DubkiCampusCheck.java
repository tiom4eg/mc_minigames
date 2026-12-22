package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;
import static me.petr1furious.potatominigames.games.party.DubkiStuntCheck.start;
import static me.petr1furious.potatominigames.games.party.PartyScoringCheck.check;

import me.petr1furious.potatominigames.i18n.I18n;

import java.util.*;

final class DubkiCampusCheck {
    private static final UUID A = new UUID(0, 1), B = new UUID(0, 2);
    private static final Point MID = Point.ORIGIN,
            NORTH = new Point(0, -9),
            SOUTH = new Point(0, 9);
    private static final Map<UUID, Point> OAKS = Map.of(A, NORTH, B, SOUTH);

    static void run() {
        cookie();
        parcel();
        derby();
        camera();
        letter();
        rewind();
        support();
        press();
        noodles();
        button();
        hints();
    }

    private static void hints() {
        for (var event :
                List.of(
                        Event.COOKIE,
                        Event.PARCEL,
                        Event.DERBY,
                        Event.CAMERA,
                        Event.LETTER,
                        Event.REWIND,
                        Event.SUPPORT,
                        Event.PRESS,
                        Event.NOODLES,
                        Event.BUTTON)) {
            var n = start(event, OAKS);
            var at = Map.of(A, MID, B, SOUTH);
            while (n.event() == event) {
                for (var locale : List.of(Locale.ENGLISH, Locale.forLanguageTag("ru"))) {
                    String banner = I18n.plain(DubkiHud.banner(n), locale);
                    check(
                            !banner.isBlank() && PartyText.width(banner) <= 288,
                            "Short stage cue: " + banner);
                    for (var id : at.keySet()) {
                        var objective = DubkiHud.objective(n, id, at.get(id), 0, true);
                        if (objective == null) continue;
                        var hint = I18n.plain(objective, locale);
                        check(
                                !hint.isBlank()
                                        && !hint.contains("<arg:")
                                        && PartyText.width(hint) <= 202,
                                "Short personal instruction: " + hint);
                        if (n.stunts.campus().carrying(id))
                            check(
                                    hint.contains(I18n.plain(DubkiHud.name(Site.KZ), locale)),
                                    "The parcel shows its address");
                    }
                }
                n.step(at);
            }
        }
    }

    private static void until(DubkiNetwork game, int age, Map<UUID, Point> positions) {
        while (game.event() != null && game.eventAge() < age) game.step(positions);
        check(game.eventAge() == age, "The event stays playable until its cue");
    }

    private static void cookie() {
        var at = Map.of(A, new Point(0, -2), B, SOUTH);
        var n = start(Event.COOKIE, at);
        var s = n.stunts;
        var c = s.campus();
        check(
                !s.click(B, SOUTH) && s.click(A, at.get(A)) && !s.click(A, at.get(A)),
                "One nearby kick per sample");
        n.step(at);
        check(c.ball().z() > 1, "Player kicks the cookie away");
        var reply = new Point(0, 4);
        check(s.click(B, reply), "Goalkeeper can send the ball straight back");
        int total = 0;
        for (int i = 0; i < 14; i++) {
            n.step(Map.of(A, at.get(A), B, reply));
            check(s.award(A) == 0, "Possession changes on a save");
            total += s.award(B);
        }
        check(total == 200 && c.kicking(), "One goal per shot and a fresh kickoff");
        check(
                !s.click(B, reply) && c.ball().distance2(reply) > 16,
                "No repeat goals from camping at the last shot");
        check(s.click(A, c.ball().plus(new Point(-2, 0))), "Kick again from the new mark");
        while (n.event() == Event.COOKIE) {
            n.step(at);
            check(c.ball().distance2(MID) < 144, "A miss rebounds inside the courtyard");
        }
        check(s.campus() == null && !s.click(A, MID), "No stale hitbox");
    }

    private static void parcel() {
        var n = start(Event.PARCEL, OAKS);
        var c = n.stunts.campus();
        check(!c.carrying(A), "Collect first");
        n.step(Map.of(A, MID, B, MID));
        check(
                c.carrying(A)
                        && c.carrying(B)
                        && c.address(A) == Site.KZ
                        && c.address(B) == Site.NL,
                "Every player can pick up a box with a personal destination");
        n.step(OAKS);
        check(n.stunts.award(A) == 0 && c.carrying(A), "Wrong address");
        n.step(Map.of(A, SOUTH, B, NORTH));
        check(
                n.stunts.award(A) == 200 && n.stunts.award(B) == 200 && !c.carrying(A),
                "Simultaneous deliveries");
        n.step(Map.of(A, MID, B, MID));
        check(!c.carrying(A), "One delivery per player");
    }

    private static void derby() {
        var teams = Map.of(A, new Point(-3, 1), B, new Point(3, 1));
        var n = start(Event.DERBY, teams);
        var c = n.stunts.campus();
        var air = Map.of(A, 1., B, 1.);
        n.step(teams, Set.of(), Set.of(), air);
        check(c.racer(0).z() > -5.5, "The first jump visibly propels both racers");
        check(c.side(A) != c.side(B), "First jump picks a lane");
        for (int i = 0; i < 4; i++) n.step(teams, Set.of(), Set.of(), Map.of(B, 1.));
        n.step(Map.of(A, teams.get(B), B, teams.get(A)), Set.of(), Set.of(), air);
        check(
                c.cheering(0) && !c.cheering(1) && c.side(A) == 0,
                "Land before the next cheer, no changing lanes");
        until(n, 34, teams);
        check(
                n.stunts.award(A) == 150
                        && n.stunts.award(B) == 0
                        && c.racer(0).z() > c.racer(1).z(),
                "The jumping team wins");
        n.step(teams);
        check(n.stunts.award(A) == 0, "One finish");
        until(n, 39, teams);
        check(
                Math.abs(c.racer(0).z() - 6) < .001 && c.racer(1).z() < 6,
                "Winning racer crosses the finish stripe");
        n = start(Event.DERBY, teams);
        n.step(teams, Set.of(), Set.of(), air);
        until(n, 34, teams);
        check(
                n.stunts.award(A) == 150 && n.stunts.award(B) == 150,
                "A real dead heat pays both sides");
        n = start(Event.DERBY, teams);
        until(n, 34, teams);
        check(n.stunts.award(A) == 0 && n.stunts.award(B) == 0, "No free points for spectators");
    }

    private static void camera() {
        var n = start(Event.CAMERA, OAKS);
        var looks = Map.of(A, new Point(0, 1), B, new Point(0, 1));
        until(n, 14, OAKS);
        n.step(OAKS, Set.of(), Set.of(), Map.of(), looks);
        check(
                n.stunts.impulse(A) != null && n.stunts.impulse(B) == null,
                "Caught looking at the lecture camera");
        until(n, 34, OAKS);
        n.step(OAKS, Set.of(), Set.of(), Map.of(), looks);
        check(
                n.stunts.award(A) == 150 && n.stunts.award(B) == 0,
                "For the ID photo, face the same camera");
        n.step(OAKS);
        check(n.stunts.award(A) == 0, "No lingering shutter");
    }

    private static void letter() {
        var n = start(Event.LETTER, OAKS);
        var c = n.stunts.campus();
        var target = c.target();
        var next = target.equals(A) ? B : A;
        check(!n.stunts.click(target, OAKS.get(target)), "No long distance parry");
        while (n.eventAge() < 25 && c.mail().distance2(OAKS.get(target)) > 9) n.step(OAKS);
        check(n.stunts.click(target, OAKS.get(target)), "Return the letter");
        n.step(OAKS);
        check(
                n.stunts.award(target) == 100
                        && next.equals(c.target())
                        && n.stunts.impulse(target) == null,
                "Parry sends it to someone else");
        boolean hit = false;
        while (n.event() == Event.LETTER) {
            n.step(OAKS);
            if (n.stunts.impulse(next) != null) hit = true;
        }
        check(hit, "Unreturned mail ejects recipient");
        n = start(Event.LETTER, OAKS);
        c = n.stunts.campus();
        var left = c.target().equals(A) ? B : A;
        n.step(Map.of(left, OAKS.get(left)));
        check(
                c.target() == null && n.stunts.impulse(left) == null,
                "No solo ping-pong after disconnect");
    }

    private static void rewind() {
        var n = start(Event.REWIND, OAKS);
        var c = n.stunts.campus();
        var moved = Map.of(A, SOUTH, B, SOUTH);
        until(n, 29, moved);
        check(c.warp(A) == null, "Autoplay cannot recall early");
        n.step(moved);
        check(
                NORTH.equals(c.warp(A)) && n.stunts.award(A) == 100 && n.stunts.award(B) == 0,
                "Undo a trip, keep the download");
        n.step(moved);
        check(c.warp(A) == null, "Recall only once");
        var edge = Map.of(A, new Point(16, 16), B, MID);
        n = start(Event.REWIND, edge);
        until(n, 30, edge);
        check(
                n.stunts.campus().warp(A).distance2(MID) < 145 && n.stunts.award(A) == 0,
                "Project a corner onto safe floor without rewarding an idle player");
    }

    private static void support() {
        for (int count : List.of(2, 5, 16)) {
            var n = DubkiStuntCheck.preview(Event.SUPPORT, count);
            var oak = n.layout.oaks;
            var from = Map.of(A, n.layout.center(oak.getFirst()), B, MID);
            for (int i = 0; i < 2 * SECOND; i++) n.step(from);
            var c = n.stunts.campus();
            var exit = c.warp(A);
            check(
                    exit != null
                            && n.layout.covers(oak.get(1), exit)
                            && exit.distance2(n.layout.center(oak.get(1))) > 2.25,
                    "Transfer ends outside the next portal");
            var to = Map.of(A, n.layout.center(oak.get(1)), B, MID);
            n.step(to);
            check(c.warp(A) == null, "No bounce on arrival");
            until(n, SECOND, to);
            check(c.warp(A) != null && n.stunts.award(A) == 150, "Two support transfers");
            until(n, 2 * SECOND, to);
            check(n.stunts.award(A) == 0, "Only one support bonus");
        }
    }

    private static void press() {
        var at = Map.of(A, MID, B, MID);
        var n = start(Event.PRESS, at);
        int hits = 0;
        for (int i = 1; i < 40; i++) {
            n.step(at, Set.of(A), Set.of());
            check(n.stunts.impulse(A) == null, "Sneak under rolling pin");
            if (n.stunts.impulse(B) != null) hits++;
        }
        check(hits == 2, "One rolling pin hit along each axis");
    }

    private static void noodles() {
        var n = start(Event.NOODLES, OAKS);
        var safe = Map.of(A, n.layout.boosts.getFirst(), B, SOUTH);
        until(n, 15, safe);
        check(
                n.stunts.award(A) == 100
                        && n.stunts.impulse(A) == null
                        && n.stunts.impulse(B) != null,
                "Only the gold islands stay dry");
        until(n, 35, OAKS);
        check(n.stunts.impulse(A) != null && n.stunts.impulse(B) != null, "Two independent boils");
    }

    private static void button() {
        var at = Map.of(A, new Point(-1, 0), B, new Point(1, 0));
        var n = start(Event.BUTTON, at);
        var s = n.stunts;
        var c = s.campus();
        check(s.click(A, at.get(A)), "An early press is possible");
        n.step(at);
        check(
                s.impulse(A) != null && s.award(A) == 0 && !s.click(A, at.get(A)),
                "False start kicks the player out and locks spamming");
        boolean amber = false;
        while (n.eventAge() < 30 && !c.green()) {
            amber |= c.amber();
            n.step(at);
        }
        check(
                amber && c.green() && s.click(B, at.get(B)) && !s.click(A, at.get(A)),
                "Only the first green click counts");
        n.step(at);
        check(
                s.award(B) == 200 && s.award(A) == 0 && c.pressed() && !s.click(A, at.get(A)),
                "Button stays down after winning");
        var before = start(Event.BUTTON, at);
        until(before, n.eventAge() - 2, at);
        check(
                !before.stunts.campus().green() && before.stunts.click(B, at.get(B)),
                "The last red frame is clickable");
        before.step(at);
        check(
                before.stunts.campus().green()
                        && before.stunts.impulse(B) != null
                        && !before.stunts.campus().pressed(),
                "The red click cannot win when processed on green");
    }
}
