package me.petr1furious.potatominigames.games.party;

import java.util.*;

/** One sample every four ticks. A unit is 1/50 percent, so a rate of 16 means 1.6% per second. */
final class DubkiNetwork {
    static final int STEP = 4;
    static final int SECOND = 20 / STEP;
    static final int FIRST_EVENT = 10 * SECOND;
    static final int LIMIT = 135 * SECOND;
    static final int FINALE = 18 * SECOND;
    static final int COPY_AMOUNT = 75;
    static final int COMPLETE = 5000;
    static final int BURST = 75;
    static final int ROAMING_BURST = 150;
    static final int PAPER_BURST = 150;
    static final int ROAMING_WINDOW = 6 * SECOND;
    static final int SLIPPER_DELAY = 8;
    static final double SLIPPER_RADIUS = 2.2;
    static final int VOLLEY = 4 * SECOND;
    static final int BASS_CHARGE = 2;
    private static final double WAVE_REACH = 1.25;

    record Point(double x, double z) {
        static final Point ORIGIN = new Point(0, 0);

        Point plus(Point other) {
            return new Point(x + other.x, z + other.z);
        }

        Point minus(Point other) {
            return new Point(x - other.x, z - other.z);
        }

        Point times(double factor) {
            return new Point(x * factor, z * factor);
        }

        Point unit() {
            double length = Math.hypot(x, z);
            return length < 1e-6 ? new Point(0, 1) : times(1 / length);
        }

        Point left() {
            return new Point(z, -x);
        }

        Point mix(Point to, double fraction) {
            return plus(to.minus(this).times(fraction));
        }

        double distance2(Point other) {
            double dx = x - other.x, dz = z - other.z;
            return dx * dx + dz * dz;
        }
    }

    enum Site {
        NL,
        FI,
        KZ,
        FREE,
        HUB,
        PHONE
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
        STIPEND(8),
        GROUP(8),
        GYM(8),
        PAPERS(8),
        LIBRARY(8),
        BASS(8),
        SLIPPERS(8),
        COPY(8),
        BAN(6),
        TORRENT(8),
        BLACKOUT(2),
        REVERSE(6),
        GOOSE(8),
        CLOUD(8),
        CAPTCHA(8),
        DEAN(8),
        CABLE(8),
        BIN(8),
        AD(8),
        RKN(10),
        COOKIE(8),
        PARCEL(8),
        DERBY(8),
        CAMERA(8),
        LETTER(8),
        REWIND(8),
        SUPPORT(8),
        PRESS(8),
        NOODLES(8),
        BUTTON(8);
        final int duration;

        Event(int seconds) {
            duration = seconds * SECOND;
        }

        static List<Event> draw(Random random, boolean solo, Set<Event> recent) {
            var classics =
                    new ArrayList<>(
                            List.of(PREMIUM, STIPEND, GYM, PAPERS, LIBRARY, BASS, SLIPPERS));
            var stunts = new ArrayList<>(List.of(GOOSE, CLOUD, CAPTCHA, DEAN, BIN));
            var contests = new ArrayList<>(List.of(COOKIE, PARCEL, DERBY, CAMERA));
            var failures = new ArrayList<>(List.of(BAN, TORRENT, BLACKOUT, REVERSE, AD));
            var surprises = new ArrayList<>(List.of(REWIND, SUPPORT, PRESS, NOODLES, BUTTON));
            if (!solo) {
                classics.addAll(List.of(PHONE, GROUP, COPY));
                stunts.add(CABLE);
                contests.add(LETTER);
            }
            for (var pool : List.of(classics, stunts, contests, failures, surprises)) {
                if (!solo) pool.removeAll(recent);
                Collections.shuffle(pool, random);
            }
            // Each act pairs a simple rule with a contest, then throws in a disruption.
            // Put the two returning set pieces in different acts and leave room for the van.
            var deck = new ArrayList<Event>(9);
            boolean raid = (solo || !recent.contains(RKN)) && random.nextInt(5) < 2;
            int failureAct = raid ? 0 : random.nextInt(3);
            int stuntAct = (failureAct + 1 + random.nextInt(2)) % 3;
            for (int i = 0; i < 3; i++) {
                Event classic = classics.get(i);
                Event action = i == stuntAct ? stunts.getFirst() : contests.removeFirst();
                boolean chase = action == GOOSE && !deck.isEmpty() && deck.getLast() == AD;
                boolean first = !chase && random.nextBoolean();
                deck.add(first ? action : classic);
                deck.add(first ? classic : action);
                deck.add(
                        i != failureAct
                                ? surprises.removeFirst()
                                : raid ? RKN : failures.getFirst());
            }
            return List.copyOf(deck);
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
    private int duelStall;
    private UUID leaving;

    private record Pickup(Site site, int at, int amount) {}

    private final Map<UUID, Pickup> pickups = new HashMap<>();
    private final Set<Point> papers = new LinkedHashSet<>();
    private final Set<UUID> tookPaper = new HashSet<>();
    private final Map<UUID, Integer> copyReady = new HashMap<>();
    private Set<UUID> sneaking = Set.of();
    private final Set<UUID> running = new HashSet<>();
    private Map<UUID, Point> previous = Map.of();
    private final List<Point> marks = new ArrayList<>();
    private final Random random;
    final DubkiLayout layout;
    final DubkiStunts stunts = new DubkiStunts();
    private final List<Event> deck;
    private final EnumSet<Event> played = EnumSet.noneOf(Event.class);
    private int time,
            rosterSize,
            capacity = 1,
            bandwidth,
            nextEvent = FIRST_EVENT,
            eventIndex,
            started,
            expires;
    private Event preview, event;
    private Site target, jammed;
    private UUID host;
    private int jamStart = -8 * SECOND;
    private boolean done;

    DubkiNetwork(Random random, int playerCount) {
        this(random, playerCount, Set.of());
    }

    DubkiNetwork(Random random, int playerCount, Set<Event> recent) {
        this.random = random;
        layout = DubkiLayout.forPlayers(playerCount);
        sizeFor(playerCount);
        deck = Event.draw(random, playerCount < 2, recent);
        for (Site site : Site.values()) {
            var router = new Router();
            router.packetIndex = random.nextInt(4);
            router.nextPacket = 2 * SECOND;
            routers.put(site, router);
        }
        tune();
    }

    private void sizeFor(int count) {
        rosterSize = count;
        capacity = Math.min(5, 1 + count / 3);
        // Larger queues share both the connection and its single collectible.
        bandwidth = Math.clamp((count - 6) / 3, 0, 3);
    }

    private void tune() {
        var order = new ArrayList<>(layout.oaks);
        Site previous = Collections.max(order, Comparator.comparingInt(s -> routers.get(s).speed));
        Collections.shuffle(order, random);
        if (time > 0 && order.getFirst() == previous)
            Collections.swap(order, 0, 1 + random.nextInt(order.size() - 1));
        // Stretch the entire range across the available oaks, even in a duel.
        for (int i = 0; i < order.size(); i++)
            routers.get(order.get(i)).speed = 19 - Math.round(9f * i / (order.size() - 1));
    }

    void step(Map<UUID, Point> players) {
        step(players, Set.of(), Set.of());
    }

    void step(Map<UUID, Point> players, Set<UUID> sneaking, Set<UUID> sprinting) {
        step(players, sneaking, sprinting, Map.of());
    }

    void step(
            Map<UUID, Point> players,
            Set<UUID> sneaking,
            Set<UUID> sprinting,
            Map<UUID, Double> heights) {
        step(players, sneaking, sprinting, heights, Map.of());
    }

    void step(
            Map<UUID, Point> players,
            Set<UUID> sneaking,
            Set<UUID> sprinting,
            Map<UUID, Double> heights,
            Map<UUID, Point> looks) {
        if (done) return;
        time++;
        advanceEvents(players);
        stunts.step(this, players, sneaking, heights, looks, random);
        if (event == Event.AD && stunts.actor() == null)
            expires = Math.min(expires, time + SECOND + 1);
        this.sneaking = event == Event.LIBRARY ? Set.copyOf(sneaking) : Set.of();
        movement(players, sprinting);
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
        for (Site site : layout.oaks) updatePacket(site, players);
        updatePapers(players);
        for (UUID id : players.keySet()) {
            int score =
                    Math.clamp(progress(id) + rate(id) + bonus(id) + stunts.award(id), 0, COMPLETE);
            progress.put(id, score);
            if (score == COMPLETE) done = true;
        }
        if (time >= LIMIT) done = true;
    }

    private Site connect(Point at, Point mobile) {
        if (mobile != null && mobile.distance2(at) <= 16) return Site.PHONE;
        if (event == Event.PREMIUM && layout.covers(Site.HUB, at)) return Site.HUB;
        for (Site site : layout.oaks) if (layout.covers(site, at)) return site;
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
            if (players.size() < 2 && (preview == Event.PHONE || preview == Event.LETTER))
                preview = Event.PREMIUM;
            if (preview == Event.PREMIUM) target = Site.HUB;
            else if (preview == Event.BAN || preview == Event.TORRENT || preview == Event.REVERSE)
                target = layout.oaks.get(random.nextInt(layout.oaks.size()));
        }
        if (time != nextEvent) return;
        event = preview;
        preview = null;
        eventIndex++;
        nextEvent += 12 * SECOND;
        started = time;
        expires = started + event.duration;
        tune();
        // A jam must not take out the only escape route.
        if (event == Event.RKN || lastOakStanding()) jammed = null;
        if (event == Event.PHONE && players.size() >= 2) {
            int lowest = players.keySet().stream().mapToInt(this::progress).min().orElseThrow();
            var tied =
                    players.keySet().stream()
                            .filter(id -> progress(id) == lowest)
                            .sorted()
                            .toList();
            host = tied.get(random.nextInt(tied.size()));
        } else if (event == Event.PHONE) event = null;
        if (event != null) played.add(event);
    }

    Set<Event> playedEvents() {
        return Set.copyOf(played);
    }

    private void updatePacket(Site site, Map<UUID, Point> players) {
        var router = routers.get(site);
        if (router.packet == null && time >= router.nextPacket) {
            router.packetIndex = (router.packetIndex + 1 + random.nextInt(3)) % 4;
            router.packet = layout.pickup(site, router.packetIndex);
        }
        if (router.packet == null || speed(site) <= 0) return;
        UUID winner = nearest(router.packet, players);
        if (winner != null) {
            var last = pickups.get(winner);
            boolean roaming =
                    last != null && site != last.site() && time - last.at() <= ROAMING_WINDOW;
            int amount = roaming ? ROAMING_BURST : BURST;
            pickups.put(
                    winner, new Pickup(site, time, event == Event.STIPEND ? 2 * amount : amount));
            router.packet = null;
            // At two players each runner can farm a private oak. Larger groups
            // need a faster refill to keep a contested ring worth visiting.
            router.nextPacket = time + (rosterSize <= 2 ? 14 : rosterSize <= 5 ? 12 : 10);
        }
    }

    private UUID nearest(Point point, Map<UUID, Point> players) {
        UUID winner = null;
        for (var id : players.keySet()) {
            // A hotspot changes the route, but the diamond remains on the ground.
            if (point.distance2(players.get(id)) <= 1.25 * 1.25
                    && closer(players, point, id, winner)) winner = id;
        }
        return winner;
    }

    // Exact overlaps are possible on a no-collision server. Break them by score, then ID.
    boolean closer(Map<UUID, Point> players, Point at, UUID id, UUID other) {
        if (other == null) return true;
        int diff = Double.compare(at.distance2(players.get(id)), at.distance2(players.get(other)));
        if (diff == 0) diff = Integer.compare(progress(id), progress(other));
        return diff < 0 || diff == 0 && id.compareTo(other) < 0;
    }

    private void updatePapers(Map<UUID, Point> players) {
        tookPaper.clear();
        if (event != Event.PAPERS) {
            papers.clear();
            return;
        }
        if (eventAge() % (4 * SECOND) == 0) papers.addAll(layout.boosts);
        papers.removeIf(
                point -> {
                    UUID winner = nearest(point, players);
                    return winner != null && tookPaper.add(winner);
                });
    }

    Set<Point> papers() {
        return Collections.unmodifiableSet(papers);
    }

    boolean tookPaper(UUID id) {
        return tookPaper.contains(id);
    }

    boolean copy(UUID attacker, UUID victim) {
        if (done
                || event != Event.COPY
                || attacker.equals(victim)
                || time < copyReady.getOrDefault(attacker, 0)
                || progress(victim) < COPY_AMOUNT) return false;
        int amount = Math.min(COPY_AMOUNT, COMPLETE - progress(attacker));
        progress.put(attacker, progress(attacker) + amount);
        progress.put(victim, progress(victim) - amount);
        copyReady.put(attacker, time + 2 * SECOND);
        if (progress(attacker) == COMPLETE) done = true;
        return true;
    }

    int eventAge() {
        return event == null ? 0 : time - started;
    }

    private void movement(Map<UUID, Point> players, Set<UUID> sprinting) {
        running.clear();
        if (event == Event.GYM) {
            players.forEach(
                    (id, at) -> {
                        // Ignore running into walls and long jumps from Change IP.
                        double d2 = at.distance2(previous.getOrDefault(id, at));
                        if (sprinting.contains(id) && d2 >= .35 * .35 && d2 <= 3 * 3)
                            running.add(id);
                    });
            previous = Map.copyOf(players);
        } else previous = Map.of();

        if (event != Event.SLIPPERS || volleyAge() > SLIPPER_DELAY) marks.clear();
        else if (volleyAge() == 0) {
            for (var point : players.values())
                if (marks.stream().noneMatch(mark -> inside(point, mark))) marks.add(point);
        }
    }

    boolean running(UUID id) {
        return running.contains(id);
    }

    int volleyAge() {
        return eventAge() % VOLLEY;
    }

    List<Point> marks() {
        return Collections.unmodifiableList(marks);
    }

    private static boolean inside(Point point, Point mark) {
        return point.distance2(mark) <= SLIPPER_RADIUS * SLIPPER_RADIUS;
    }

    Point slipperHit(Point at) {
        if (volleyAge() != SLIPPER_DELAY) return null;
        for (var mark : marks) if (inside(at, mark)) return mark;
        return null;
    }

    int wave() {
        return eventAge() / VOLLEY;
    }

    static double waveRadius(int age) {
        return Math.max(0, age - BASS_CHARGE) * 1.25;
    }

    // Warn two samples (eight game ticks) before the leading edge reaches these feet.
    boolean waveSoon(Point at) {
        if (event != Event.BASS || volleyAge() + 2 <= BASS_CHARGE) return false;
        double radius = waveRadius(volleyAge());
        double distance = Math.hypot(at.x(), at.z());
        return (radius == 0 || distance > radius + WAVE_REACH)
                && distance <= waveRadius(Math.min(VOLLEY - 1, volleyAge() + 2)) + WAVE_REACH;
    }

    boolean touchesWave(Point at) {
        if (event != Event.BASS) return false;
        double radius = waveRadius(volleyAge());
        return radius > 0 && Math.abs(Math.hypot(at.x(), at.z()) - radius) <= WAVE_REACH;
    }

    boolean hitsWave(Point at, double height) {
        return height < .55 && touchesWave(at);
    }

    private boolean lastOakStanding() {
        return layout.oaks.size() == 2 && (event == Event.BAN || event == Event.REVERSE);
    }

    boolean jam(Site site) {
        if (done
                || site == null
                || !layout.oaks.contains(site)
                || event == Event.RKN
                || lastOakStanding()
                || speed(site) <= 0
                || time - jamStart < 8 * SECOND) return false;
        jammed = site;
        jamStart = time;
        return true;
    }

    Status status(Site site) {
        if ((site != Site.PHONE && !layout.pads.contains(site))
                || event == Event.BLACKOUT
                || (event == Event.AD && stunts.actor() != null)
                || site == stunts.closed()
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
        if (event == Event.GROUP)
            base = Math.min(36, routers.get(site).speed + 9 * Math.max(0, load(site) - 1));
        int speed =
                switch (status(site)) {
                    case LIVE -> site == Site.HUB ? 38 : site == Site.PHONE ? 28 : base;
                    case CLOSED, JAM, FULL -> 0;
                    case REVERSE -> -10;
                    case SLOW -> base / 2;
                };
        int rate = courseRate(speed);
        return finale() ? rate * 2 : rate;
    }

    /** Relative signal bars. Ties and the final double-speed window preserve the ranking. */
    int signal(Site site) {
        int rate = speed(site);
        if (rate <= 0) return 0;
        int faster = 0, slower = 0;
        for (var oak : layout.oaks) {
            int other = speed(oak);
            if (other > rate) faster++;
            else if (other > 0 && other < rate) slower++;
        }
        if (faster == 0) return 4;
        if (slower == 0) return 1;
        return faster == 1 && slower > 1 ? 3 : 2;
    }

    // A course paper is 50% larger. Round once to keep the HUD and payouts identical.
    private static int courseRate(int speed) {
        return Math.round(speed * 2 / 3f);
    }

    int rate(UUID id) {
        if (running(id)) return courseRate(27);
        if (id.equals(host)) return courseRate(Math.min(30, 14 + 4 * (load(Site.PHONE) - 1)));
        var site = link(id);
        return site == null ? 0 : speed(site) * (sneaking.contains(id) ? 2 : 1);
    }

    // Match nearby runners to open slots without actually reserving the connections.
    private void suggestRoutes(Map<UUID, Point> players) {
        record Route(UUID player, Site site, double distance) {}
        var choices = new ArrayList<Route>();
        var slots = new EnumMap<Site, Integer>(Site.class);
        for (Site site : layout.pads) {
            if (speed(site) <= 0 || load(site) >= capacity(site)) continue;
            slots.put(site, capacity(site) - load(site));
            for (var entry : players.entrySet()) {
                var id = entry.getKey();
                if (rate(id) > 0) continue;
                double distance = Math.sqrt(layout.center(site).distance2(entry.getValue()));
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
        // In a duel there is only one spare slot. If its runner is idle, pass the
        // arrow to the other player instead of leaving them to wait indefinitely.
        if (layout == DubkiLayout.DUEL
                && rosterSize == 2
                && directions.size() == 1
                && layout.oaks.stream().anyMatch(s -> status(s) == Status.FULL)) {
            var route = directions.entrySet().iterator().next();
            if (duelStall == 0) leaving = route.getKey();
            if (duelStall++ == 2 * SECOND) {
                for (UUID id : players.keySet())
                    if (!id.equals(leaving)) {
                        leaving = id;
                        break;
                    }
                duelStall = 1;
            }
            Site to = route.getValue();
            directions.clear();
            directions.put(leaving, to);
        } else duelStall = 0;
    }

    Site guide(UUID id) {
        return directions.get(id);
    }

    int capacity(Site site) {
        if (site == Site.PHONE) return Integer.MAX_VALUE;
        if (site == Site.HUB) return 1;
        if (!layout.oaks.contains(site)) return 0;
        // Both duelists can use the surviving oak if a disruption knocks the other one out.
        if (event == Event.GROUP || event == Event.CABLE) return rosterSize;
        if (event == Event.RKN)
            return Math.max(capacity, Math.ceilDiv(rosterSize, layout.oaks.size() - 1));
        if (layout.oaks.size() == 2 && (lastOakStanding() || jammed != null)) return rosterSize;
        return capacity;
    }

    int load(Site site) {
        return routers.get(site).load;
    }

    Point packet(Site site) {
        return routers.get(site).packet;
    }

    int bonus(UUID id) {
        if (tookPaper(id)) return PAPER_BURST;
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
        return time >= LIMIT - FINALE;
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
