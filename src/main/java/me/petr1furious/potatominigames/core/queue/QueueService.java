package me.petr1furious.potatominigames.core.queue;

import io.papermc.paper.event.player.AsyncChatEvent;

import me.petr1furious.potatominigames.core.command.CommandFailure;
import me.petr1furious.potatominigames.core.config.ConfigRegistry;
import me.petr1furious.potatominigames.core.config.Property;
import me.petr1furious.potatominigames.core.config.PropertyBag;
import me.petr1furious.potatominigames.core.config.PropertyCodec;
import me.petr1furious.potatominigames.core.game.Ballot;
import me.petr1furious.potatominigames.core.game.Minigame;
import me.petr1furious.potatominigames.core.game.RankedGame;
import me.petr1furious.potatominigames.core.lobby.LobbyService;
import me.petr1furious.potatominigames.core.session.ActiveSession;
import me.petr1furious.potatominigames.core.session.SessionManager;
import me.petr1furious.potatominigames.core.team.TeamColor;
import me.petr1furious.potatominigames.core.team.TeamLineup;
import me.petr1furious.potatominigames.core.text.Messages;
import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * One auto-starting queue per game and mode; a player is in at most one.
 *
 * <p>At its minimum a queue counts down from {@code countdownSeconds}, shortened (never lengthened)
 * to {@code everyoneQueuedSeconds} when every free player is in it and to {@code voteSeconds} on a
 * start vote (all but one of 3+, both of 2, the only one of 1). Dropping below the minimum cancels
 * it.
 *
 * <p>Each session key runs one match. Only queues sharing that key send their remaining players to
 * spectate on start.
 */
public final class QueueService implements Listener {
    private java.util.function.BiConsumer<Player, Queue> afterOnboarding = (player, queue) -> {};

    public void setAfterOnboarding(java.util.function.BiConsumer<Player, Queue> callback) {
        afterOnboarding = callback;
    }

    private static final Messages QUEUE =
            new Messages(
                    Bukkit::getServer,
                    Messages.tag(I18n.tr("core.queue.tag").color(NamedTextColor.YELLOW)));

    private static final Title.Times COUNTDOWN_TITLE_TIMES =
            Title.Times.times(Duration.ZERO, Duration.ofMillis(900), Duration.ofMillis(200));

    public final class Queue {
        private final Minigame game;
        private final String mode;
        private final Property<Boolean> enabled;
        private final Property<Integer> minPlayers;
        private final Property<Integer> maxPlayers;
        private final LinkedHashSet<UUID> members = new LinkedHashSet<>();
        private final Set<UUID> votes = new LinkedHashSet<>();
        private final Map<UUID, TeamColor> teamPicks = new LinkedHashMap<>();
        final TeamLineup lineup;

        /** Ballot key to votes; no entry means any. */
        private final Map<String, Map<UUID, String>> ballotVotes = new LinkedHashMap<>();

        /** Seconds left, or null while not counting down. */
        private Integer countdown;

        private Map<String, String> settings = Map.of();
        private long settingsRevision;

        private Queue(Minigame game, String mode, PropertyBag bag) {
            this.game = game;
            this.mode = mode;
            this.lineup = game instanceof RankedGame ? null : game.newLineup(mode);
            this.enabled = bag.define("enabled", PropertyCodec.BOOL, true);
            this.minPlayers = bag.define("minPlayers", PropertyCodec.INT, game.minPlayers(mode));
            this.maxPlayers = bag.define("maxPlayers", PropertyCodec.INT, game.maxPlayers(mode));
        }

        public Minigame game() {
            return game;
        }

        public String mode() {
            return mode;
        }

        Map<String, String> settings() {
            return settings;
        }

        long settingsRevision() {
            return settingsRevision;
        }

        boolean canEditSettings(Player player) {
            return game instanceof QueueSettings
                    && !members.isEmpty()
                    && members.getFirst().equals(player.getUniqueId());
        }

        void updateSettings(Player player, long expectedRevision, Map<String, String> options)
                throws CommandFailure {
            if (!canEditSettings(player)
                    || settingsRevision != expectedRevision
                    || running().isPresent()) {
                throw new CommandFailure(I18n.tr("core.queue.settings_stale"));
            }
            if (settings.equals(options)) return;
            settings = Map.copyOf(options);
            settingsRevision++;
            votes.clear();
            countdown = null;
            for (Player member : online(this)) {
                QUEUE.send(member, I18n.tr("core.queue.settings_updated", player.getName()));
            }
        }

        public Optional<ActiveSession> running() {
            return sessions.sessionOf(game, mode);
        }

        public boolean experimental() {
            return game.experimental(mode);
        }

        public boolean enabled() {
            return enabled.get();
        }

        public int size() {
            return members.size();
        }

        public int minPlayers() {
            return game instanceof RankedGame ? 2 : Math.max(1, minPlayers.get());
        }

        /** 0 means no limit. */
        public int maxPlayers() {
            return game instanceof RankedGame ? 2 : Math.max(0, maxPlayers.get());
        }

        public Integer countdown() {
            return countdown;
        }

        public boolean contains(UUID playerId) {
            return members.contains(playerId);
        }

        public Component displayName() {
            return SessionManager.displayName(game, mode);
        }

        public String command() {
            return sessions.playCommand(game, mode);
        }

        /** "3/16" or "3" for a queue without a maximum. */
        public String countText() {
            return !(game instanceof RankedGame) && maxPlayers() > 0
                    ? members.size() + "/" + maxPlayers()
                    : String.valueOf(members.size());
        }

        public int votesNeeded() {
            return members.size() >= 3 ? members.size() - 1 : Math.max(1, members.size());
        }

        public int votesCast() {
            int count = 0;
            for (UUID id : votes) {
                if (members.contains(id)) {
                    count++;
                }
            }
            return count;
        }

        /** Colours open to picks; empty for a game without teams. */
        public List<TeamColor> teamColors() {
            return game instanceof RankedGame ? List.of() : game.teamColors(mode);
        }

        public TeamColor teamPick(UUID playerId) {
            if (lineup != null)
                return lineup.slot(playerId) < 0 ? null : lineup.color(lineup.slot(playerId));
            return teamPicks.get(playerId);
        }

        /** Online members who picked this colour, in pick order. */
        public List<Player> pickedBy(TeamColor color) {
            List<Player> result = new ArrayList<>();
            if (lineup != null)
                return lineup.members(teamColors().indexOf(color)).stream()
                        .map(Bukkit::getPlayer)
                        .filter(Objects::nonNull)
                        .toList();
            teamPicks.forEach(
                    (id, pick) -> {
                        Player player = Bukkit.getPlayer(id);
                        if (pick == color && player != null) {
                            result.add(player);
                        }
                    });
            return result;
        }

        /** The game's ballots with at least two choices, in menu order. */
        public List<Ballot> ballots() {
            return game.ballots(mode).stream()
                    .filter(ballot -> ballot.choices().get().size() >= 2)
                    .toList();
        }

        public Ballot ballot(String key) {
            return ballots().stream()
                    .filter(ballot -> ballot.key().equals(key))
                    .findFirst()
                    .orElse(null);
        }

        /** Null for any. */
        public String vote(String key, UUID playerId) {
            Map<UUID, String> votes = ballotVotes.get(key);
            return votes == null ? null : votes.get(playerId);
        }

        /** Online members who voted for this choice, in vote order. */
        public List<Player> votedFor(String key, String choice) {
            List<Player> result = new ArrayList<>();
            ballotVotes
                    .getOrDefault(key, Map.of())
                    .forEach(
                            (id, vote) -> {
                                Player player = Bukkit.getPlayer(id);
                                if (vote.equals(choice) && player != null) {
                                    result.add(player);
                                }
                            });
            return result;
        }

        /**
         * The ballot's fallback if it is one of the choices; for an ordered ballot, else the middle
         * one.
         */
        private String fallback(Ballot ballot, List<String> choices) {
            String fallback = ballot.fallback() == null ? null : ballot.fallback().get();
            if (fallback != null && !choices.contains(fallback)) {
                fallback = choices.get(choices.size() / 2);
            }
            return fallback;
        }

        /** The most-voted choices, in menu order; all of them without votes. */
        private List<String> mostVoted(Ballot ballot, List<String> choices) {
            Map<String, Integer> counts = new HashMap<>();
            ballotVotes
                    .getOrDefault(ballot.key(), Map.of())
                    .forEach(
                            (id, vote) -> {
                                if (members.contains(id) && choices.contains(vote)) {
                                    counts.merge(vote, 1, Integer::sum);
                                }
                            });
            if (counts.isEmpty()) {
                return choices;
            }
            int best = counts.values().stream().max(Integer::compare).orElseThrow();
            return choices.stream()
                    .filter(choice -> counts.getOrDefault(choice, 0) == best)
                    .toList();
        }

        /**
         * The most-voted choice. Ties, and no votes, go to the fallback, else for a ballot with a
         * fallback to the middle of the tied ones. Null while a ballot without one is undecided.
         */
        public String leading(Ballot ballot) {
            List<String> choices = ballot.choices().get();
            if (choices.isEmpty()) {
                return null;
            }
            String fallback = fallback(ballot, choices);
            List<String> tied = mostVoted(ballot, choices);
            if (tied.size() == 1) {
                return tied.getFirst();
            }
            if (fallback != null) {
                return tied.contains(fallback) ? fallback : tied.get((tied.size() - 1) / 2);
            }
            return null;
        }

        /** {@link #leading}, or a random one of the tied. Null for a ballot without choices. */
        public String decide(Ballot ballot) {
            String leading = leading(ballot);
            if (leading != null) {
                return leading;
            }
            List<String> tied = mostVoted(ballot, ballot.choices().get());
            return tied.isEmpty()
                    ? null
                    : tied.get(ThreadLocalRandom.current().nextInt(tied.size()));
        }

        /** "hard" / "random"; what the ballot would pick now. */
        public String leadingText(Ballot ballot) {
            String leading = leading(ballot);
            return leading != null ? leading : RANDOM;
        }

        public Component leadingComponent(Ballot ballot) {
            String leading = leading(ballot);
            return leading != null
                    ? ballot.choiceComponent(leading)
                    : I18n.tr("common.choice.random");
        }
    }

    /** Shown for an undecided ballot without a fallback. */
    public static final String RANDOM = "random";

    private final JavaPlugin plugin;
    private final SessionManager sessions;
    private final LobbyService lobby;

    private final PropertyBag config = new PropertyBag("queue");
    private final Property<Integer> countdownSeconds =
            config.define("countdownSeconds", PropertyCodec.INT, 60);
    private final Property<Integer> everyoneQueuedSeconds =
            config.define("everyoneQueuedSeconds", PropertyCodec.INT, 15);
    private final Property<Integer> voteSeconds =
            config.define("voteSeconds", PropertyCodec.INT, 5);
    private final Property<Integer> afkSeconds =
            config.define("afkSeconds", PropertyCodec.INT, 300);

    private final Map<String, Queue> queues = new LinkedHashMap<>();
    private final Map<UUID, Queue> byPlayer = new LinkedHashMap<>();

    /** Last time each player did something; written from the async chat thread too. */
    private final Map<UUID, Long> lastActivity = new ConcurrentHashMap<>();

    public QueueService(JavaPlugin plugin, SessionManager sessions, LobbyService lobby) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.lobby = lobby;
    }

    public PropertyBag config() {
        return config;
    }

    public void createQueues(ConfigRegistry configs) {
        configs.register(config, "config.yml", "queue");
        for (Minigame game : sessions.games()) {
            refreshQueues(game, configs);
        }
        sessions.addStartListener(this::onGameStarted);
        // Any way into a game (admin join, spectating) removes them from queues.
        sessions.addJoinListener(
                player -> {
                    Queue queue = byPlayer.get(player.getUniqueId());
                    if (queue != null) {
                        remove(player, queue);
                    }
                });
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    /** Reconciles dynamic modes without resetting queues that still exist. */
    public void refreshQueues(Minigame game, ConfigRegistry configs) {
        List<String> modes = game.modes();
        for (Queue queue : queues.values()) {
            if (queue.game == game
                    && !modes.contains(queue.mode)
                    && isModeInUse(game, queue.mode)) {
                throw new IllegalStateException("Cannot remove a queue in use: " + queue.mode);
            }
        }
        queues.entrySet()
                .removeIf(
                        entry -> {
                            Queue queue = entry.getValue();
                            if (queue.game != game || modes.contains(queue.mode)) {
                                return false;
                            }
                            configs.unregister("queues." + game.id() + "." + queue.mode);
                            return true;
                        });
        for (String mode : modes) {
            String key = game.id() + "." + mode;
            if (!queues.containsKey(key)) {
                PropertyBag bag = new PropertyBag("queues." + key);
                Queue queue = new Queue(game, mode, bag);
                configs.register(bag, "config.yml", "queues." + key);
                queues.put(key, queue);
            }
        }
    }

    public boolean isModeInUse(Minigame game, String mode) {
        Queue queue = queues.get(game.id() + "." + mode);
        return (queue != null && queue.size() > 0)
                || sessions.sessionOf(game, mode)
                        .map(session -> session.mode().equals(mode))
                        .orElse(false);
    }

    public List<Queue> visibleQueues() {
        return queues.values().stream().filter(Queue::enabled).toList();
    }

    /** Visible queues, in mode order. */
    public List<Queue> queuesOf(Minigame game) {
        return visibleQueues().stream().filter(queue -> queue.game == game).toList();
    }

    public Optional<Queue> find(Minigame game, String mode) {
        return Optional.ofNullable(queues.get(game.id() + "." + game.canonicalMode(mode)));
    }

    public Optional<Queue> queueOf(Player player) {
        return Optional.ofNullable(byPlayer.get(player.getUniqueId()));
    }

    /** Spectates instead if the game is already running. */
    public void join(Player player, Queue queue) throws CommandFailure {
        if (queues.get(queue.game.id() + "." + queue.mode) != queue || !queue.enabled()) {
            throw new CommandFailure(I18n.tr("core.queue.closed"));
        }
        Optional<ActiveSession> current = sessions.sessionOf(player);
        if (current.isPresent() && current.get().isParticipant(player)) {
            throw new CommandFailure(
                    I18n.tr("core.queue.already_playing", current.get().displayName()));
        }
        if (queue.game.beforeQueue(
                player,
                () -> {
                    try {
                        join(player, queue);
                        if (queue.contains(player.getUniqueId()))
                            afterOnboarding.accept(player, queue);
                    } catch (CommandFailure failure) {
                        player.sendMessage(failure.text());
                    }
                })) return;
        touch(player);

        Optional<ActiveSession> running = queue.running();
        if (running.isPresent()) {
            transferSpectator(player, running.get(), current);
            return;
        }

        Queue previous = byPlayer.get(player.getUniqueId());
        if (previous == queue) {
            throw new CommandFailure(I18n.tr("core.queue.already_joined"));
        }
        if (previous != null) {
            remove(player, previous);
        }
        current.ifPresent(session -> session.dropSpectator(player));

        lobby.enterQueue(player);
        queue.members.add(player.getUniqueId());
        byPlayer.put(player.getUniqueId(), queue);
        if (queue.lineup != null) queue.lineup.auto(player.getUniqueId());

        QUEUE.send(
                player,
                I18n.tr(
                                "core.queue.joined",
                                queue.displayName(),
                                queue.countText(),
                                memberButtons(queue))
                        .color(NamedTextColor.GREEN));
        if (queue.lineup != null) showSelection(queue, player);
        announce(queue, player, true);
    }

    /** Explicit spectator entry does not depend on an enabled queue. */
    public void spectate(Player player, Minigame game, String mode) throws CommandFailure {
        ActiveSession running =
                sessions.sessionOf(game, mode)
                        .orElseThrow(() -> new CommandFailure(I18n.tr("core.session.not_running")));
        Optional<ActiveSession> current = sessions.sessionOf(player);
        if (current.isPresent() && current.get().isParticipant(player)) {
            throw new CommandFailure(
                    I18n.tr("core.queue.already_playing", current.get().displayName()));
        }
        touch(player);
        transferSpectator(player, running, current);
    }

    private void transferSpectator(
            Player player, ActiveSession running, Optional<ActiveSession> current)
            throws CommandFailure {
        if (current.isPresent() && current.get() == running) {
            throw new CommandFailure(I18n.tr("core.queue.already_spectating"));
        }
        Queue previous = byPlayer.get(player.getUniqueId());
        if (previous != null) remove(player, previous);
        current.ifPresent(session -> session.dropSpectator(player));
        running.spectate(player);
    }

    /** Leaves the queue or stops spectating. */
    public void leave(Player player) throws CommandFailure {
        Queue queue = byPlayer.get(player.getUniqueId());
        if (queue != null) {
            remove(player, queue);
            lobby.leaveQueue(player);
            QUEUE.send(player, I18n.tr("core.queue.left").color(NamedTextColor.YELLOW));
            return;
        }
        Optional<ActiveSession> session = sessions.sessionOf(player);
        if (session.isPresent()) {
            session.get().leave(player);
            return;
        }
        throw new CommandFailure(I18n.tr("core.queue.not_in_game_or_queue"));
    }

    public void vote(Player player) throws CommandFailure {
        Queue queue = byPlayer.get(player.getUniqueId());
        if (queue == null) {
            throw new CommandFailure(I18n.tr("core.queue.not_queued"));
        }
        if (!queue.votes.add(player.getUniqueId())) {
            throw new CommandFailure(I18n.tr("core.queue.already_start_voted"));
        }
        touch(player);
        Component line =
                I18n.tr(
                                "core.queue.start_vote",
                                Component.text(player.getName(), NamedTextColor.AQUA),
                                queue.votesCast(),
                                queue.votesNeeded())
                        .color(NamedTextColor.GRAY);
        for (Player member : online(queue)) {
            QUEUE.send(member, line);
        }
    }

    /** The queue of a team game the player is in. */
    public Queue requireTeamQueue(Player player) throws CommandFailure {
        Queue queue = byPlayer.get(player.getUniqueId());
        if (queue == null) {
            throw new CommandFailure(I18n.tr("core.queue.join_first"));
        }
        if (queue.teamColors().isEmpty()) {
            throw new CommandFailure(I18n.tr("core.queue.no_teams"));
        }
        return queue;
    }

    /** Lasts only while they stay in this queue; never saved. */
    public void pickTeam(Player player, TeamColor color) throws CommandFailure {
        Queue queue = requireTeamQueue(player);
        if (!queue.teamColors().contains(color)) {
            throw new CommandFailure(
                    I18n.tr(
                            "core.queue.color_unavailable",
                            color.displayNameComponent(),
                            queue.displayName()));
        }
        if (queue.lineup != null) {
            pickSlot(player, queue.teamColors().indexOf(color));
            return;
        }
        if (queue.teamPicks.get(player.getUniqueId()) == color) {
            throw new CommandFailure(I18n.tr("core.queue.already_team_picked"));
        }
        int limit = queue.game.maxTeamSize(queue.mode);
        if (limit > 0 && queue.pickedBy(color).size() >= limit)
            throw new CommandFailure(I18n.tr("core.queue.team_full", color.displayNameComponent()));
        touch(player);
        queue.teamPicks.put(player.getUniqueId(), color);
        announcePick(
                queue,
                I18n.tr(
                                "core.queue.team_picked",
                                Component.text(player.getName(), NamedTextColor.AQUA),
                                color.displayNameComponent())
                        .color(NamedTextColor.GRAY));
    }

    private void showSelection(Queue queue, Player player) {
        QUEUE.send(
                player,
                I18n.tr(
                        "core.menu.your_team",
                        queue.lineup.label(queue.lineup.slot(player.getUniqueId()))));
    }

    void pickSlot(Player player, int slot) throws CommandFailure {
        Queue queue = requireTeamQueue(player);
        var lineup = queue.lineup;
        if (lineup == null || slot < 0 || slot >= lineup.slots()) return;
        if (lineup.slot(player.getUniqueId()) == slot) return;
        if (!lineup.pick(player.getUniqueId(), slot))
            throw new CommandFailure(I18n.tr("core.queue.team_full", lineup.label(slot)));
        touch(player);
        announcePick(
                queue,
                I18n.tr(
                                "core.queue.team_picked",
                                Component.text(player.getName(), NamedTextColor.AQUA),
                                lineup.label(slot))
                        .color(NamedTextColor.GRAY));
    }

    /** Back to auto-balancing. */
    public void clearTeamPick(Player player) throws CommandFailure {
        Queue queue = requireTeamQueue(player);
        if (queue.lineup != null) {
            queue.lineup.auto(player.getUniqueId());
            touch(player);
            showSelection(queue, player);
            return;
        }
        if (queue.teamPicks.remove(player.getUniqueId()) == null) {
            throw new CommandFailure(I18n.tr("core.queue.no_team_picked"));
        }
        touch(player);
        announcePick(
                queue,
                I18n.tr(
                                "core.queue.auto_balanced",
                                Component.text(player.getName(), NamedTextColor.AQUA))
                        .color(NamedTextColor.GRAY));
    }

    /** The player's queue, if it votes on this ballot. */
    public Queue requireBallotQueue(Player player, String key) throws CommandFailure {
        Queue queue = byPlayer.get(player.getUniqueId());
        if (queue == null) {
            throw new CommandFailure(I18n.tr("core.queue.join_first"));
        }
        if (queue.ballot(key) == null) {
            throw new CommandFailure(
                    I18n.tr(
                            "core.queue.no_ballot",
                            switch (key) {
                                case "difficulty" -> I18n.tr("core.ballot.difficulty");
                                case "map" -> I18n.tr("core.ballot.map");
                                default -> Component.text(key);
                            }));
        }
        return queue;
    }

    /** Null votes for any. Lasts only while they stay in this queue; never saved. */
    public void pick(Player player, String key, String choice) throws CommandFailure {
        Queue queue = requireBallotQueue(player, key);
        Ballot ballot = queue.ballot(key);
        List<String> choices = ballot.choices().get();
        String picked = null;
        if (choice != null) {
            picked =
                    choices.stream()
                            .filter(option -> option.equalsIgnoreCase(choice))
                            .findFirst()
                            .orElseThrow(
                                    () ->
                                            new CommandFailure(
                                                    I18n.tr(
                                                            "core.ballot.unknown_choice",
                                                            ballot.titleComponent(),
                                                            choice,
                                                            String.join(", ", choices)
                                                                    + ", "
                                                                    + Ballot.ANY)));
        }
        Map<UUID, String> votes =
                queue.ballotVotes.computeIfAbsent(key, ignored -> new LinkedHashMap<>());
        if (Objects.equals(votes.get(player.getUniqueId()), picked)) {
            throw new CommandFailure(
                    I18n.tr(
                            picked == null
                                    ? "core.ballot.already_any"
                                    : "core.ballot.already_voted"));
        }
        touch(player);
        if (picked == null) {
            votes.remove(player.getUniqueId());
        } else {
            votes.put(player.getUniqueId(), picked);
        }
        announcePick(
                queue,
                I18n.tr(
                                "core.ballot.voted",
                                Component.text(player.getName(), NamedTextColor.AQUA),
                                ballot.titleComponent(),
                                ballot.choiceComponent(picked).color(NamedTextColor.WHITE),
                                queue.leadingComponent(ballot))
                        .color(NamedTextColor.GRAY));
    }

    private void announcePick(Queue queue, Component line) {
        for (Player member : online(queue)) {
            QUEUE.send(member, line);
        }
    }

    /** Ignores the minimum and timers. */
    public void forceStart(Queue queue) throws CommandFailure {
        var running = queue.running();
        if (running.isPresent()) {
            throw new CommandFailure(
                    I18n.tr("core.session.already_running", running.get().displayName()));
        }
        if (queue.game instanceof RankedGame && online(queue).size() < 2)
            throw new CommandFailure(I18n.tr("core.duels.queue_only"));
        if (online(queue).isEmpty()) {
            throw new CommandFailure(I18n.tr("core.queue.empty"));
        }
        if (queue.lineup != null && !queue.lineup.ready())
            throw new CommandFailure(waitingForTeams(queue));
        startGame(queue);
    }

    private static Component waitingForTeams(Queue queue) {
        return I18n.tr(queue.lineup.pairs() ? "core.queue.need_pair" : "core.queue.need_sides");
    }

    private void tick() {
        long now = System.currentTimeMillis();
        long afkMillis = afkSeconds.get() * 1000L;
        for (Queue queue : queues.values()) {
            if (queue.members.isEmpty()) {
                queue.countdown = null;
                continue;
            }
            var running = queue.running();
            if (running.isPresent()) {
                // Normally handled on game start; catches stragglers.
                moveToSpectators(queue, running.get());
                continue;
            }
            if (afkMillis > 0) {
                for (Player member : online(queue)) {
                    if (now - lastActivity.getOrDefault(member.getUniqueId(), now) > afkMillis) {
                        remove(member, queue);
                        lobby.leaveQueue(member);
                        QUEUE.send(
                                member,
                                I18n.tr("core.queue.afk_removed").color(NamedTextColor.YELLOW));
                    }
                }
            }
            if (queue.members.size() < queue.minPlayers()) {
                queue.countdown = null;
                showWaiting(queue);
                continue;
            }

            if (queue.lineup != null && !queue.lineup.ready()) {
                queue.countdown = null;
                var waiting = waitingForTeams(queue);
                for (Player member : online(queue)) member.sendActionBar(waiting);
                continue;
            }
            int allowed = countdownSeconds.get();
            if (queue.game instanceof RankedGame) allowed = Math.min(allowed, 3);
            if (everyoneFreeIsIn(queue)) {
                allowed = Math.min(allowed, everyoneQueuedSeconds.get());
            }
            if (queue.votesCast() >= queue.votesNeeded()) {
                allowed = Math.min(allowed, voteSeconds.get());
            }
            if (queue.countdown == null) {
                queue.countdown = allowed;
                announceCountdown(queue);
            } else {
                queue.countdown = Math.min(queue.countdown - 1, allowed);
            }
            if (queue.countdown <= 0) {
                startGame(queue);
            } else {
                showCountdown(queue);
            }
        }
    }

    private boolean everyoneFreeIsIn(Queue queue) {
        long now = System.currentTimeMillis();
        long afkMillis = afkSeconds.get() * 1000L;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (queue.members.contains(player.getUniqueId()) || sessions.isBusy(player)) {
                continue;
            }
            if (player.getGameMode() == GameMode.CREATIVE
                    || player.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            if (afkMillis > 0
                    && now - lastActivity.getOrDefault(player.getUniqueId(), now) > afkMillis) {
                continue;
            }
            return false;
        }
        return true;
    }

    private void startGame(Queue queue) {
        List<Player> members = online(queue);
        int max = queue.maxPlayers();
        if (queue.game instanceof RankedGame ranked) {
            queue.countdown = null;
            if (members.size() < 2) return;
            UUID opponent =
                    ranked.ratings()
                            .opponent(
                                    queue.mode, members.stream().map(Player::getUniqueId).toList());
            List<Player> pair =
                    List.of(
                            members.getFirst(),
                            members.stream()
                                    .filter(p -> p.getUniqueId().equals(opponent))
                                    .findFirst()
                                    .orElseThrow());
            pair.forEach(this::removeQuietly);
            try {
                sessions.start(queue.game, queue.mode, pair, Map.of(), true);
            } catch (CommandFailure failure) {
                for (Player member : pair) {
                    member.sendMessage(failure.text());
                    lobby.leaveQueue(member);
                }
            }
            return;
        }
        Map<String, String> settings = queue.settings;
        Map<String, String> options = new LinkedHashMap<>(settings);
        for (Ballot ballot : queue.ballots()) {
            String winner = queue.decide(ballot);
            if (winner != null) {
                options.put(ballot.key(), winner);
            }
        }
        if (queue.lineup != null) {
            // The start listener removes participants and transfers incomplete pairs to spectators.
            // Leave the queue intact on a failed start.
            try {
                sessions.start(
                        queue.game,
                        queue.mode,
                        members,
                        Map.of(),
                        true,
                        options,
                        queue.lineup,
                        max);
            } catch (CommandFailure failure) {
                for (Player member : members) member.sendMessage(failure.text());
                queue.countdown = countdownSeconds.get();
            }
            return;
        }
        List<Player> roster = max > 0 && members.size() > max ? members.subList(0, max) : members;
        roster = List.copyOf(roster);
        Map<UUID, TeamColor> picks = new LinkedHashMap<>();
        for (Player player : roster) {
            TeamColor pick = queue.teamPicks.get(player.getUniqueId());
            if (pick != null) {
                picks.put(player.getUniqueId(), pick);
            }
        }
        Map<String, Map<UUID, String>> ballotVotes = new LinkedHashMap<>();
        queue.ballotVotes.forEach((key, votes) -> ballotVotes.put(key, new LinkedHashMap<>(votes)));
        for (Player player : roster) {
            removeQuietly(player);
        }
        try {
            sessions.start(queue.game, queue.mode, roster, picks, true, options);
        } catch (CommandFailure failure) {
            plugin.getLogger()
                    .warning(
                            "Queued "
                                    + queue.game.id()
                                    + " could not start: "
                                    + I18n.plain(failure.text(), Locale.ENGLISH));
            // Requeue at the front with a full countdown.
            List<UUID> rest = new ArrayList<>(queue.members);
            queue.members.clear();
            for (Player player : roster) {
                queue.members.add(player.getUniqueId());
                byPlayer.put(player.getUniqueId(), queue);
                player.sendMessage(failure.text());
            }
            queue.teamPicks.putAll(picks);
            queue.settings = settings;
            ballotVotes.forEach(
                    (key, votes) ->
                            votes.forEach(
                                    queue.ballotVotes.computeIfAbsent(
                                                    key, ignored -> new LinkedHashMap<>())
                                            ::putIfAbsent));
            queue.members.addAll(rest);
            queue.countdown = countdownSeconds.get();
        }
    }

    /**
     * Leftover queuers spectate; the game's players leave any queue (admins can start with anyone).
     */
    private void onGameStarted(ActiveSession session) {
        for (Player player : session.participants().onlinePlayers()) {
            Queue queue = byPlayer.get(player.getUniqueId());
            if (queue != null) {
                remove(player, queue);
            }
        }
        for (Queue queue : queues.values()) {
            if (queue.running().orElse(null) == session) {
                moveToSpectators(queue, session);
            }
        }
    }

    private void moveToSpectators(Queue queue, ActiveSession session) {
        var waiting = online(queue);
        if (queue.lineup != null && queue.lineup.pairs()) {
            for (Player player : waiting)
                if (queue.lineup.members(queue.lineup.slot(player.getUniqueId())).size() == 1)
                    QUEUE.send(player, I18n.tr("core.queue.unpaired"));
        }
        for (Player player : waiting) {
            removeQuietly(player);
            try {
                session.spectate(player);
            } catch (CommandFailure failure) {
                player.sendMessage(failure.text());
            }
        }
        queue.countdown = null;
    }

    private void remove(Player player, Queue queue) {
        removeQuietly(player);
        announce(queue, player, false);
    }

    private void removeQuietly(Player player) {
        Queue queue = byPlayer.remove(player.getUniqueId());
        if (queue == null) {
            return;
        }
        if (queue.game instanceof QueueSettings && queue.canEditSettings(player)) {
            // Invalidate dialogs from the previous host, even if they rejoin this queue.
            queue.settingsRevision++;
        }
        queue.members.remove(player.getUniqueId());
        if (queue.members.isEmpty()) queue.settings = Map.of();
        queue.votes.remove(player.getUniqueId());
        queue.teamPicks.remove(player.getUniqueId());
        if (queue.lineup != null) queue.lineup.remove(player.getUniqueId());
        for (Map<UUID, String> votes : queue.ballotVotes.values()) {
            votes.remove(player.getUniqueId());
        }
        player.sendActionBar(Component.empty());
        if (queue.members.size() < queue.minPlayers()) {
            queue.countdown = null;
        }
    }

    private List<Player> online(Queue queue) {
        List<Player> players = new ArrayList<>();
        for (UUID id : queue.members) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                players.add(player);
            }
        }
        return players;
    }

    /** Not in a game or queue. Only they get join/leave messages. */
    private List<Player> freePlayers() {
        List<Player> result = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!sessions.isBusy(player) && !byPlayer.containsKey(player.getUniqueId())) {
                result.add(player);
            }
        }
        return result;
    }

    private void announce(Queue queue, Player who, boolean joined) {
        Component line =
                I18n.tr(
                                joined ? "core.queue.player_joined" : "core.queue.player_left",
                                Component.text(who.getName(), NamedTextColor.AQUA),
                                queue.displayName(),
                                queue.countText(),
                                button(
                                        I18n.tr("core.button.join"),
                                        queue.command(),
                                        I18n.tr("core.button.join_queue")))
                        .color(NamedTextColor.GRAY);
        for (Player player : freePlayers()) {
            if (player != who) {
                QUEUE.send(player, line);
            }
        }
        Component memberLine =
                I18n.tr(
                                joined ? "core.queue.member_joined" : "core.queue.member_left",
                                Component.text(who.getName(), NamedTextColor.AQUA),
                                queue.countText())
                        .color(NamedTextColor.GRAY);
        for (Player member : online(queue)) {
            if (member != who) {
                QUEUE.send(member, memberLine);
            }
        }
    }

    private void announceCountdown(Queue queue) {
        if (queue.game instanceof RankedGame) return;
        Component members =
                I18n.tr(
                                "core.queue.countdown_members",
                                queue.displayName(),
                                queue.countdown,
                                ballotSuffix(queue, ", "),
                                memberButtons(queue))
                        .color(NamedTextColor.GREEN);
        for (Player member : online(queue)) {
            QUEUE.send(member, members);
        }
        Component others =
                I18n.tr(
                                "core.queue.countdown_others",
                                queue.displayName(),
                                queue.countdown,
                                queue.countText(),
                                ballotSuffix(queue, ", "),
                                button(
                                        I18n.tr("core.button.join"),
                                        queue.command(),
                                        I18n.tr("core.button.join_queue")))
                        .color(NamedTextColor.GRAY);
        for (Player player : freePlayers()) {
            QUEUE.send(player, others);
        }
    }

    private void showWaiting(Queue queue) {
        Component bar =
                I18n.tr(
                                "core.queue.waiting_bar",
                                queue.displayName(),
                                queue.members.size(),
                                queue.minPlayers(),
                                ballotSuffix(queue, " • "))
                        .color(NamedTextColor.GRAY);
        for (Player member : online(queue)) {
            member.sendActionBar(bar);
        }
    }

    private void showCountdown(Queue queue) {
        int seconds = queue.countdown;
        if (queue.game instanceof RankedGame) {
            Component matching = I18n.tr("core.duels.matching", queue.displayName(), seconds);
            for (var member : online(queue)) member.sendActionBar(matching);
            return;
        }
        Component bar =
                I18n.tr(
                                "core.queue.countdown_bar",
                                queue.displayName(),
                                queue.countText(),
                                seconds,
                                queue.votesCast(),
                                queue.votesNeeded(),
                                ballotSuffix(queue, " • "))
                        .color(NamedTextColor.GRAY);
        for (Player member : online(queue)) {
            member.sendActionBar(bar);
            if (seconds <= 5) {
                member.showTitle(
                        Title.title(
                                Component.text(
                                                String.valueOf(seconds),
                                                seconds <= 3
                                                        ? NamedTextColor.RED
                                                        : NamedTextColor.YELLOW)
                                        .decorate(TextDecoration.BOLD),
                                queue.displayName(),
                                COUNTDOWN_TITLE_TIMES));
                member.playSound(member.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.5f, 1.0f);
            }
        }
    }

    /** "difficulty hard" per ballot, each after a separator; "" without ballots. */
    private static Component ballotSuffix(Queue queue, String separator) {
        var suffix = Component.text();
        for (Ballot ballot : queue.ballots()) {
            suffix.append(Component.text(separator))
                    .append(
                            I18n.tr(
                                    "core.ballot.summary",
                                    ballot.titleComponent(),
                                    queue.leadingComponent(ballot)));
        }
        return suffix.build();
    }

    /**
     * [Vote start] [Difficulty] [Map] [Pick team] [Leave]; the pick buttons only where there is
     * something to pick.
     */
    private static Component memberButtons(Queue queue) {
        if (queue.game instanceof RankedGame)
            return button(
                    I18n.tr("core.button.leave"),
                    "/duels leave",
                    I18n.tr("core.button.leave_queue"));
        var buttons =
                Component.text()
                        .append(
                                button(
                                        I18n.tr("core.button.vote_start"),
                                        "/play vote",
                                        I18n.tr("core.button.vote_start_hover")))
                        .append(Component.space());
        for (Ballot ballot : queue.ballots()) {
            buttons.append(
                            button(
                                    ballot.titleComponent(),
                                    "/play " + ballot.key(),
                                    I18n.tr("core.button.vote_ballot", ballot.titleComponent())))
                    .append(Component.space());
        }
        if (!queue.teamColors().isEmpty()) {
            buttons.append(
                            button(
                                    I18n.tr("core.button.pick_team"),
                                    "/play team",
                                    I18n.tr("core.button.pick_team_hover")))
                    .append(Component.space());
        }
        return buttons.append(
                        button(
                                I18n.tr("core.button.leave"),
                                "/play leave",
                                I18n.tr("core.button.leave_queue")))
                .build();
    }

    private static Component button(Component label, String command, Component hover) {
        return I18n.tr("core.button.bracket", label)
                .color(NamedTextColor.AQUA)
                .clickEvent(ClickEvent.runCommand(command))
                .hoverEvent(HoverEvent.showText(hover.color(NamedTextColor.GRAY)));
    }

    private void touch(Player player) {
        lastActivity.put(player.getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        // Looking around counts as activity; falling does not.
        if (event.hasChangedOrientation()
                || event.getFrom().getX() != event.getTo().getX()
                || event.getFrom().getZ() != event.getTo().getZ()) {
            touch(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChat(AsyncChatEvent event) {
        lastActivity.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        touch(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        touch(event.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        touch(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        Queue queue = byPlayer.get(player.getUniqueId());
        if (queue != null) {
            // Return is resolved on next login.
            remove(player, queue);
        }
        lastActivity.remove(player.getUniqueId());
    }
}
