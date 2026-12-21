package me.petr1furious.potatominigames.games.party;

import java.util.*;

/** One sample every four ticks. A unit is 1/50 percent, so a rate of 16 means 1.6% per second. */
final class DubkiNetwork {
    static final int STEP = 4;
    static final int SECOND = 20 / STEP;
    static final int LIMIT = 90 * SECOND;
    static final int COMPLETE = 5000;
    static final int BURST = 125;
    static final int ROAMING_BURST = 200;
    static final int ROAMING_WINDOW = 6 * SECOND;
    static final List<Site> OAKS = List.of(Site.NL, Site.FI, Site.KZ, Site.FREE);
    static final List<Site> PADS = List.of(Site.NL, Site.FI, Site.KZ, Site.FREE, Site.HUB);

    record Point(double x, double z) {
        double distance2(Point other) {
            double dx = x - other.x, dz = z - other.z;
            return dx * dx + dz * dz;
        }
    }

    enum Site {
        NL(0, -11),
        FI(11, 0),
        KZ(0, 11),
        FREE(-11, 0),
        HUB(0, 0),
        PHONE(0, 0);

        final Point center;

        Site(int x, int z) {
            center = new Point(x, z);
        }

        Point pickup(int index) {
            double angle = index * Math.PI / 2;
            return new Point(
                    center.x() + 2.6 * Math.cos(angle), center.z() + 2.6 * Math.sin(angle));
        }

        boolean covers(Point at) {
            return center.distance2(at) <= (this == HUB ? 9 : 4.25 * 4.25);
        }
    }

    enum Status {
        LIVE,
        FULL,
        CLOSED,
        JAM,
        SLOW,
        REVERSE
    }

    enum Event {
        PREMIUM(8),
        PHONE(8),
        BAN(6),
        TORRENT(8),
        BLACKOUT(2),
        REVERSE(6);
        final int duration;

        Event(int seconds) {
            duration = seconds * SECOND;
        }
    }

    private static final class Router {
        int load;
        int speed;
        int packetIndex;
        int nextPacket;
        Point packet;
    }

    private final EnumMap<Site, Router> routers = new EnumMap<>(Site.class);
    private final Map<UUID, Integer> progress = new HashMap<>();
    private final Map<UUID, Site> links = new HashMap<>();
    private final Map<UUID, Site> directions = new HashMap<>();

    private record Pickup(Site site, int at, int amount) {}

    private final Map<UUID, Pickup> pickups = new HashMap<>();
    private final Random random;
    private final boolean tournament;
    private final List<Event> deck;
    private int time, capacity = 1, bandwidth, nextEvent = 10 * SECOND, eventIndex, expires;
    private Event preview, event;
    private Site target, jammed;
    private UUID host;
    private int jamStart = -8 * SECOND;
    private boolean done;

    DubkiNetwork(Random random, boolean tournament) {
        this.random = random;
        this.tournament = tournament;
        if (tournament) {
            deck =
                    List.of(
                            Event.PREMIUM,
                            Event.PHONE,
                            Event.BAN,
                            Event.PREMIUM,
                            Event.PHONE,
                            Event.BAN);
        } else {
            deck =
                    new ArrayList<>(
                            List.of(
                                    Event.PREMIUM,
                                    Event.PHONE,
                                    Event.BAN,
                                    Event.TORRENT,
                                    Event.BLACKOUT,
                                    Event.REVERSE));
            Collections.shuffle(deck.subList(2, deck.size()), random);
        }
        for (Site site : Site.values()) {
            var router = new Router();
            router.packetIndex = random.nextInt(4);
            router.nextPacket = 2 * SECOND;
            routers.put(site, router);
        }
        tune();
    }

    void sizeFor(int count) {
        capacity = Math.min(5, 1 + count / 3);
        // Larger queues share both the connection and its single collectible.
        bandwidth = Math.clamp((count - 6) / 3, 0, 3);
    }

    private void tune() {
        var order = new ArrayList<>(OAKS);
        Collections.shuffle(order, random);
        for (int i = 0; i < order.size(); i++) routers.get(order.get(i)).speed = 16 - 2 * i;
    }

    void step(Map<UUID, Point> players) {
        if (done) return;
        time++;
        advanceEvents(players);
        // Take a complete occupancy snapshot before paying anyone, including the last arrival.
        sizeFor(players.size());
        links.clear();
        routers.values().forEach(r -> r.load = 0);
        Point mobile = host == null ? null : players.get(host);
        players.forEach(
                (id, at) -> {
                    Site site = connect(at, mobile);
                    if (site != null) {
                        links.put(id, site);
                        routers.get(site).load++;
                    }
                });
        suggestRoutes(players);
        for (Site site : OAKS) updatePacket(site, players);
        for (UUID id : players.keySet()) {
            int score = Math.clamp(progress(id) + rate(id) + bonus(id), 0, COMPLETE);
            progress.put(id, score);
            if (score == COMPLETE) done = true;
        }
        if (time >= LIMIT) done = true;
    }

    private Site connect(Point at, Point mobile) {
        if (mobile != null && mobile.distance2(at) <= 16) return Site.PHONE;
        if (event == Event.PREMIUM && Site.HUB.covers(at)) return Site.HUB;
        for (Site site : OAKS) if (site.covers(at)) return site;
        return null;
    }

    private void advanceEvents(Map<UUID, Point> players) {
        if (jammed != null && time - jamStart >= 13) jammed = null;
        if (event != null && (time >= expires || (host != null && !players.containsKey(host)))) {
            event = null;
            target = null;
            host = null;
        }
        if (eventIndex >= deck.size()) return;
        if (time == nextEvent - 2 * SECOND) {
            preview = deck.get(eventIndex);
            if (preview == Event.PHONE && players.size() < 2) preview = Event.PREMIUM;
            if (preview == Event.PREMIUM) target = Site.HUB;
            else if (preview != Event.PHONE) target = OAKS.get(random.nextInt(OAKS.size()));
        }
        if (time != nextEvent) return;
        event = preview;
        preview = null;
        eventIndex++;
        nextEvent += 12 * SECOND;
        expires = time + event.duration;
        tune();
        if (event == Event.PHONE && players.size() >= 2) {
            int lowest = players.keySet().stream().mapToInt(this::progress).min().orElseThrow();
            var tied =
                    players.keySet().stream()
                            .filter(id -> progress(id) == lowest)
                            .sorted()
                            .toList();
            host = tied.get(random.nextInt(tied.size()));
        } else if (event == Event.PHONE) event = null;
    }

    private void updatePacket(Site site, Map<UUID, Point> players) {
        var router = routers.get(site);
        if (router.packet == null && time >= router.nextPacket) {
            router.packetIndex = (router.packetIndex + 1 + random.nextInt(3)) % 4;
            router.packet = site.pickup(router.packetIndex);
        }
        if (router.packet == null || speed(site) <= 0) return;
        double best = 1.25 * 1.25;
        UUID winner = null;
        for (var entry : players.entrySet()) {
            UUID id = entry.getKey();
            // A hotspot changes the download route, but the diamond remains on the ground.
            double distance = router.packet.distance2(entry.getValue());
            if (distance > best) continue;
            // Exact overlaps are possible on a no-collision server. Break them by score, then ID.
            if (distance == best
                    && winner != null
                    && (progress(id) > progress(winner)
                            || (progress(id) == progress(winner) && id.compareTo(winner) > 0)))
                continue;
            winner = id;
            best = distance;
        }
        if (winner != null) {
            var last = pickups.get(winner);
            boolean roaming =
                    !tournament
                            && last != null
                            && site != last.site()
                            && time - last.at() <= ROAMING_WINDOW;
            pickups.put(winner, new Pickup(site, time, roaming ? ROAMING_BURST : BURST));
            router.packet = null;
            router.nextPacket = time + 12;
        }
    }

    boolean jam(Site site) {
        if (done
                || site == null
                || !OAKS.contains(site)
                || speed(site) <= 0
                || time - jamStart < 8 * SECOND) return false;
        jammed = site;
        jamStart = time;
        return true;
    }

    Status status(Site site) {
        if (event == Event.BLACKOUT
                || (event == Event.BAN && site == target)
                || (site == Site.HUB && event != Event.PREMIUM)) return Status.CLOSED;
        if (site == jammed) return Status.JAM;
        if (load(site) > capacity(site)) return Status.FULL;
        if (site == target && event == Event.REVERSE) return Status.REVERSE;
        if (site == target && event == Event.TORRENT) return Status.SLOW;
        return Status.LIVE;
    }

    int speed(Site site) {
        int base =
                Math.max(6, routers.get(site).speed + bandwidth - 2 * Math.max(0, load(site) - 1));
        int speed =
                switch (status(site)) {
                    case LIVE -> site == Site.HUB ? 38 : site == Site.PHONE ? 28 : base;
                    case CLOSED, JAM, FULL -> 0;
                    case REVERSE -> -10;
                    case SLOW -> base / 2;
                };
        return finale() ? speed * 2 : speed;
    }

    int rate(UUID id) {
        if (id.equals(host)) return Math.min(30, 14 + 4 * (load(Site.PHONE) - 1));
        var site = link(id);
        return site == null ? 0 : speed(site);
    }

    // Match nearby runners to open slots without actually reserving the connections.
    private void suggestRoutes(Map<UUID, Point> players) {
        record Route(UUID player, Site site, double distance) {}
        var choices = new ArrayList<Route>();
        var slots = new EnumMap<Site, Integer>(Site.class);
        for (Site site : PADS) {
            if (speed(site) <= 0 || load(site) >= capacity(site)) continue;
            slots.put(site, capacity(site) - load(site));
            for (var entry : players.entrySet()) {
                var id = entry.getKey();
                if (rate(id) > 0) continue;
                double distance = Math.sqrt(site.center.distance2(entry.getValue()));
                // Keep the arrow steady through small bumps on a route boundary.
                if (directions.get(id) == site) distance -= 2;
                choices.add(new Route(id, site, distance));
            }
        }
        choices.sort(
                Comparator.comparingDouble(Route::distance)
                        .thenComparingInt(r -> -speed(r.site()))
                        .thenComparing(Route::player));
        directions.clear();
        for (var route : choices) {
            int free = slots.get(route.site());
            if (free > 0 && directions.putIfAbsent(route.player(), route.site()) == null)
                slots.put(route.site(), free - 1);
        }
    }

    Site guide(UUID id) {
        return directions.get(id);
    }

    int capacity(Site site) {
        return site == Site.PHONE ? Integer.MAX_VALUE : site == Site.HUB ? 1 : capacity;
    }

    int load(Site site) {
        return routers.get(site).load;
    }

    Point packet(Site site) {
        return routers.get(site).packet;
    }

    int bonus(UUID id) {
        var pickup = pickups.get(id);
        return pickup != null && pickup.at() == time ? pickup.amount() : 0;
    }

    Site link(UUID id) {
        return links.get(id);
    }

    int progress(UUID id) {
        return progress.getOrDefault(id, 0);
    }

    UUID host() {
        return host;
    }

    Event preview() {
        return preview;
    }

    Event event() {
        return event;
    }

    Site target() {
        return target;
    }

    int time() {
        return time;
    }

    int remaining() {
        return (LIMIT - time + SECOND - 1) / SECOND;
    }

    int eventSeconds() {
        return ((preview != null ? nextEvent : expires) - time + SECOND - 1) / SECOND;
    }

    boolean finale() {
        return time >= 78 * SECOND;
    }

    boolean done() {
        return done;
    }

    PartyRoundResult result(Collection<UUID> eligible) {
        if (eligible.stream().noneMatch(id -> progress(id) > 0)) return PartyRoundResult.empty();
        return PartyRoundResult.ordered(
                eligible, Comparator.comparingInt(this::progress).reversed());
    }
}
