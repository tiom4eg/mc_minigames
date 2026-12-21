package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** One geometry for the entire round, shared by scenery, movement, effects and scoring. */
enum DubkiLayout {
    DUEL(
            Map.of(Site.NL, new Point(0, -9), Site.KZ, new Point(0, 9)),
            new Point(-5, 0),
            new Point(5, 0)),
    TRIANGLE(
            Map.of(
                    Site.NL,
                    new Point(0, -10),
                    Site.FI,
                    new Point(9, 5),
                    Site.FREE,
                    new Point(-9, 5)),
            new Point(-5, -3),
            new Point(5, -3),
            new Point(0, 5)),
    SQUARE(
            Map.of(
                    Site.NL,
                    new Point(0, -11),
                    Site.FI,
                    new Point(11, 0),
                    Site.KZ,
                    new Point(0, 11),
                    Site.FREE,
                    new Point(-11, 0)),
            new Point(-6, -6),
            new Point(6, -6),
            new Point(-6, 6),
            new Point(6, 6));
    final List<Site> oaks, pads;
    final List<Point> boosts;
    private final Map<Site, Point> centers = new EnumMap<>(Site.class);

    DubkiLayout(Map<Site, Point> endpoints, Point... boosts) {
        centers.putAll(endpoints);
        oaks = List.copyOf(centers.keySet());
        centers.put(Site.HUB, new Point(0, 0));
        pads = List.copyOf(centers.keySet());
        this.boosts = List.of(boosts);
    }

    static DubkiLayout forPlayers(int count) {
        return count <= 3 ? DUEL : count <= 5 ? TRIANGLE : SQUARE;
    }

    Point center(Site site) {
        return centers.get(site);
    }

    private Point outside(Site oak, double distance) {
        return center(oak)
                .plus(
                        switch (oak) {
                            case NL -> new Point(0, -distance);
                            case FI -> new Point(distance, 0);
                            case KZ -> new Point(0, distance);
                            case FREE -> new Point(-distance, 0);
                            default -> throw new IllegalArgumentException();
                        });
    }

    Point trunk(Site oak) {
        return outside(oak, 6);
    }

    Point gate(Site oak) {
        var trunk = trunk(oak);
        return outside(oak, 6 + 19 - Math.max(Math.abs(trunk.x()), Math.abs(trunk.z())));
    }

    Point pickup(Site site, int index) {
        var center = center(site);
        double angle = index * Math.PI / 2;
        return new Point(center.x() + 2.6 * Math.cos(angle), center.z() + 2.6 * Math.sin(angle));
    }

    boolean covers(Site site, Point at) {
        return centers.containsKey(site)
                && center(site).distance2(at) <= (site == Site.HUB ? 9 : 4.25 * 4.25);
    }

    boolean boost(Point at) {
        for (Point pad : boosts)
            if (Math.abs(pad.x() - at.x()) < 1.5 && Math.abs(pad.z() - at.z()) < 1.5) return true;
        return false;
    }
}
