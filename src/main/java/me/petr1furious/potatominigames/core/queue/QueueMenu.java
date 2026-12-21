package me.petr1furious.potatominigames.core.queue;

import me.petr1furious.potatominigames.core.command.CommandFailure;
import me.petr1furious.potatominigames.core.game.Ballot;
import me.petr1furious.potatominigames.core.game.Minigame;
import me.petr1furious.potatominigames.core.game.RankedGame;
import me.petr1furious.potatominigames.core.preset.GamePreset;
import me.petr1furious.potatominigames.core.preset.PresetDialog;
import me.petr1furious.potatominigames.core.preset.PresetGame;
import me.petr1furious.potatominigames.core.session.ActiveSession;
import me.petr1furious.potatominigames.core.session.SessionManager;
import me.petr1furious.potatominigames.core.team.TeamColor;
import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Chest menus: one icon per game, and for games with several modes a second menu with one icon per
 * mode. A running game is spectated, as with {@code /play}. Joining opens the queue's votes
 * (difficulty, map) one after another and then the team picker, for games with them.
 */
public final class QueueMenu implements Listener {
    private final JavaPlugin plugin;
    private final SessionManager sessions;
    private final QueueService queues;

    private enum Board {
        ARCADE,
        ROUNDS,
        PVP
    }

    private record PartyGroup(
            int markerSlot,
            int firstModeSlot,
            String key,
            Material marker,
            NamedTextColor color,
            List<String> modes) {}

    // Rows 1–4 of a six-row chest. Fixed slots keep neighbouring actions in place when a queue
    // closes.
    private static final List<PartyGroup> PARTY_GROUPS =
            List.of(
                    new PartyGroup(
                            9,
                            12,
                            "duels",
                            Material.ORANGE_STAINED_GLASS_PANE,
                            NamedTextColor.GOLD,
                            List.of("sumo")),
                    new PartyGroup(
                            13,
                            14,
                            "races",
                            Material.LIGHT_BLUE_STAINED_GLASS_PANE,
                            NamedTextColor.AQUA,
                            List.of("parkour_race", "drop_tower", "tool_race", "wait_for_it")),
                    new PartyGroup(
                            18,
                            19,
                            "combat",
                            Material.RED_STAINED_GLASS_PANE,
                            NamedTextColor.RED,
                            List.of("arms_race", "one_shot", "miners", "dubki_vpn")),
                    new PartyGroup(
                            27,
                            29,
                            "survival",
                            Material.LIME_STAINED_GLASS_PANE,
                            NamedTextColor.GREEN,
                            List.of(
                                    "tnt_run",
                                    "rhino",
                                    "color_floor",
                                    "anvils",
                                    "hot_potato",
                                    "jump_rope",
                                    "hole_in_the_wall")),
                    new PartyGroup(
                            36,
                            38,
                            "creative",
                            Material.PURPLE_STAINED_GLASS_PANE,
                            NamedTextColor.LIGHT_PURPLE,
                            List.of("mob_count", "build_memory", "less_is_better")),
                    new PartyGroup(
                            42,
                            43,
                            "aim",
                            Material.YELLOW_STAINED_GLASS_PANE,
                            NamedTextColor.YELLOW,
                            List.of("chicken_shooter", "furry_quest")));

    private interface Action {
        void click(Player player) throws CommandFailure;
    }

    private record Entry(Function<Player, ItemStack> icon, Action action) {}

    private static final class Holder implements InventoryHolder {
        private final Map<Integer, Entry> entries = new LinkedHashMap<>();

        /** Set for a pick menu, which closes once they leave that queue. */
        private QueueService.Queue queue;

        /** Party browsing remains open across queue and session changes. */
        private Board board;

        private Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    public QueueMenu(JavaPlugin plugin, SessionManager sessions, QueueService queues) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.queues = queues;
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::refreshOpen, 20L, 20L);
    }

    /** The game menu. */
    public void open(Player player) {
        List<Minigame> games = new ArrayList<>();
        for (QueueService.Queue queue : queues.visibleQueues()) {
            if (!games.contains(queue.game())) {
                games.add(queue.game());
            }
        }
        List<Entry> entries = new ArrayList<>();
        boolean arcadeShown = false;
        for (Minigame game : games) {
            if (game.id().equals("party") || game.id().equals("duo")) {
                if (!arcadeShown) addArcadeTabs(entries);
                arcadeShown = true;
                continue;
            }
            entries.add(
                    new Entry(
                            viewer -> gameIcon(game, viewer), clicker -> pickGame(clicker, game)));
        }
        show(player, I18n.tr("core.menu.play"), entries, null, null);
    }

    /** The mode menu of one game. */
    public void open(Player player, Minigame game) {
        if (game.id().equals("party") || game.id().equals("duo")) {
            openBoard(player, Board.ARCADE);
            return;
        }
        List<Entry> entries = new ArrayList<>();
        if (game instanceof PresetGame presets) {
            entries.add(presetEditorEntry(presets));
            entries.add(presetBrowserEntry(presets, true));
            entries.add(presetBrowserEntry(presets, false));
        }
        Set<Minigame.ModeGroup> shown = new HashSet<>();
        List<String> classic =
                game instanceof PresetGame presets ? presets.classicModes() : game.modes();
        for (QueueService.Queue queue : queues.queuesOf(game)) {
            if (!classic.contains(queue.mode())) continue;
            Optional<Minigame.ModeGroup> group = modeGroup(game, queue.mode());
            if (group.isPresent()) {
                if (shown.add(group.get()))
                    entries.add(
                            new Entry(
                                    viewer -> groupIcon(game, group.get(), viewer),
                                    clicker -> openGroup(clicker, game, group.get())));
            } else entries.add(queueEntry(queue, false));
        }
        show(
                player,
                game.displayName(),
                entries,
                new Entry(viewer -> backIcon(), this::open),
                null);
    }

    private void backFromPresets(Player player, PresetGame game) {
        if (game.id().equals("party")) openBoard(player, Board.ROUNDS);
        else open(player, game);
    }

    private Entry presetEditorEntry(PresetGame game) {
        return new Entry(
                viewer ->
                        infoIcon(Material.WRITABLE_BOOK, I18n.tr("core.preset.create"), List.of()),
                player ->
                        fromInventory(
                                player,
                                () ->
                                        game.openPresetEditor(
                                                player,
                                                sessions,
                                                () -> backFromPresets(player, game))));
    }

    private Entry presetBrowserEntry(PresetGame game, boolean mine) {
        return new Entry(
                viewer ->
                        infoIcon(
                                mine ? Material.CHEST : Material.ENDER_CHEST,
                                presetListTitle(mine),
                                List.of()),
                player -> fromInventory(player, () -> openPresets(player, game, mine, "")));
    }

    private static Component presetListTitle(boolean mine) {
        return I18n.tr(mine ? "core.preset.mine" : "core.preset.others");
    }

    private void fromInventory(Player player, Runnable action) {
        plugin.getServer()
                .getScheduler()
                .runTask(
                        plugin,
                        () -> {
                            if (!player.isOnline()) return;
                            player.closeInventory();
                            action.run();
                        });
    }

    private void openPresets(Player player, PresetGame game, boolean mine, String query) {
        Component title = presetListTitle(mine);
        String filter = query.toLowerCase(Locale.ROOT);
        List<Entry> entries = new ArrayList<>();
        Runnable back = () -> openPresets(player, game, mine, query);
        for (GamePreset<?> preset : game.presets()) {
            if ((!mine && queues.find(game, preset.id()).isEmpty())
                    || preset.owner().equals(player.getUniqueId()) != mine
                    || !preset.id().contains(filter)) continue;
            ItemStack[] icon = {null};
            entries.add(
                    new Entry(
                            viewer -> {
                                if (icon[0] == null) {
                                    icon[0] = preset.item();
                                    icon[0].editMeta(
                                            meta -> {
                                                meta.displayName(
                                                        plain(
                                                                Component.text(
                                                                        preset.name(),
                                                                        NamedTextColor.GOLD)));
                                                var lore = modeLore(game.experimental(preset.id()));
                                                lore.add(
                                                        plain(
                                                                        I18n.tr(
                                                                                "core.preset.author",
                                                                                preset.ownerName()))
                                                                .color(NamedTextColor.GRAY));
                                                lore.add(
                                                        plain(I18n.tr("core.preset.details"))
                                                                .color(NamedTextColor.AQUA));
                                                meta.lore(lore);
                                            });
                                    icon[0] = I18n.item(icon[0], viewer);
                                }
                                return icon[0];
                            },
                            clicker ->
                                    fromInventory(
                                            clicker,
                                            () -> openPreset(clicker, game, preset.id(), back))));
        }
        if (entries.isEmpty()) {
            entries.add(
                    new Entry(
                            viewer ->
                                    infoIcon(
                                            Material.GRAY_DYE,
                                            I18n.tr("core.preset.empty"),
                                            List.of()),
                            clicker -> {}));
        }
        Entry search =
                new Entry(
                        viewer ->
                                infoIcon(
                                        Material.COMPASS,
                                        I18n.tr("core.preset.search"),
                                        query.isEmpty()
                                                ? List.of()
                                                : List.of(
                                                        I18n.tr(
                                                                "core.preset.search_active",
                                                                query))),
                        clicker ->
                                fromInventory(
                                        clicker,
                                        () ->
                                                PresetDialog.show(
                                                        clicker,
                                                        title,
                                                        List.of(),
                                                        List.of(
                                                                PresetDialog.text(
                                                                        clicker,
                                                                        "query",
                                                                        "core.preset.search",
                                                                        query,
                                                                        GamePreset.NAME_LENGTH)),
                                                        List.of(
                                                                new PresetDialog.Button(
                                                                        I18n.tr(
                                                                                "core.preset.search"),
                                                                        (viewer, form) -> {
                                                                            String submitted =
                                                                                    form.text(
                                                                                                    "query")
                                                                                            .strip();
                                                                            if (submitted.length()
                                                                                    > GamePreset
                                                                                            .NAME_LENGTH)
                                                                                throw I18n
                                                                                        .exception(
                                                                                                "core.preset.invalid_form");
                                                                            openPresets(
                                                                                    viewer, game,
                                                                                    mine,
                                                                                    submitted);
                                                                        })),
                                                        back)));
        show(
                player,
                title,
                entries,
                new Entry(
                        viewer -> backIcon(),
                        clicker -> fromInventory(clicker, () -> backFromPresets(clicker, game))),
                search);
    }

    private void openPreset(Player player, PresetGame game, String id, Runnable back) {
        GamePreset<?> preset =
                game.presets().stream()
                        .filter(candidate -> candidate.id().equals(id))
                        .findFirst()
                        .orElse(null);
        if (preset == null) {
            player.sendMessage(I18n.tr("core.preset.unknown", id));
            back.run();
            return;
        }
        List<PresetDialog.Button> buttons = new ArrayList<>();
        if (queues.find(game, id).isPresent())
            buttons.add(
                    new PresetDialog.Button(
                            I18n.tr("core.preset.join"),
                            (viewer, form) -> {
                                var queue =
                                        queues.find(game, id)
                                                .filter(QueueService.Queue::enabled)
                                                .orElseThrow(
                                                        () ->
                                                                new CommandFailure(
                                                                        I18n.tr(
                                                                                "core.queue.closed")));
                                if (!queue.contains(viewer.getUniqueId()))
                                    queues.join(viewer, queue);
                                openPicks(viewer, queue);
                            }));
        if (preset.owner().equals(player.getUniqueId())) {
            buttons.add(
                    new PresetDialog.Button(
                            I18n.tr("core.preset.delete").color(NamedTextColor.RED),
                            (viewer, form) ->
                                    PresetDialog.show(
                                            viewer,
                                            I18n.tr("core.preset.confirm_delete", preset.name()),
                                            List.of(),
                                            List.of(),
                                            List.of(
                                                    new PresetDialog.Button(
                                                            I18n.tr("core.preset.delete"),
                                                            (owner, ignored) -> {
                                                                game.deletePreset(owner, id);
                                                                owner.sendMessage(
                                                                        I18n.tr(
                                                                                "core.preset.deleted",
                                                                                preset.name()));
                                                                back.run();
                                                            })),
                                            () -> openPreset(viewer, game, id, back))));
        }
        var details = modeLore(game.experimental(id));
        details.add(I18n.tr("core.preset.author", preset.ownerName()));
        details.add(game.description(id));
        PresetDialog.show(player, Component.text(preset.name()), details, List.of(), buttons, back);
    }

    private void addArcadeTabs(List<Entry> entries) {
        var party = sessions.game("party");
        var pvp = party.modeGroups().getFirst();
        var available = queues.queuesOf(party);
        if (queues.visibleQueues().stream().anyMatch(this::inArcade))
            entries.add(new Entry(this::arcadeIcon, clicker -> openBoard(clicker, Board.ARCADE)));
        if (available.stream().anyMatch(q -> pvp.modes().contains(q.mode())))
            entries.add(
                    new Entry(
                            viewer -> groupIcon(party, pvp, viewer),
                            clicker -> openBoard(clicker, Board.PVP)));
        queues.find(party, "magic_battle")
                .filter(QueueService.Queue::enabled)
                .ifPresent(queue -> entries.add(queueEntry(queue, false)));
        for (var queue : queues.queuesOf(sessions.game("duo"))) {
            if (queue.game().standaloneMode(queue.mode())) entries.add(queueEntry(queue, false));
        }
    }

    private boolean inArcade(QueueService.Queue queue) {
        return (queue.game().id().equals("duo") || queue.game().id().equals("party"))
                && !queue.game().standaloneMode(queue.mode());
    }

    private ItemStack arcadeIcon(Player viewer) {
        var game = sessions.game("party");
        var item =
                infoIcon(
                        game.icon(),
                        game.displayName(),
                        List.of(
                                I18n.tr("core.menu.party.description").color(NamedTextColor.GRAY),
                                I18n.tr("core.menu.click_mode").color(NamedTextColor.AQUA)));
        boolean queued = queues.queueOf(viewer).filter(this::inArcade).isPresent();
        item.editMeta(meta -> meta.setEnchantmentGlintOverride(queued));
        return item;
    }

    private void openBoard(Player player, Board board) {
        var party = sessions.game("party");
        Holder holder = new Holder();
        holder.board = board;
        Component title =
                switch (board) {
                    case ARCADE -> party.displayName();
                    case PVP -> party.modeGroups().getFirst().title();
                    case ROUNDS -> I18n.tr("core.menu.party.rounds");
                };
        int size =
                switch (board) {
                    case ARCADE -> 45;
                    case PVP -> 27;
                    case ROUNDS -> 54;
                };
        holder.inventory = Bukkit.createInventory(holder, size, I18n.render(title, player));
        render(holder, player);
        player.openInventory(holder.inventory);
    }

    private Optional<Minigame.ModeGroup> modeGroup(Minigame game, String mode) {
        return game.modeGroups().stream().filter(group -> group.modes().contains(mode)).findFirst();
    }

    private Entry queueEntry(QueueService.Queue queue, boolean grouped) {
        return new Entry(
                viewer ->
                        grouped
                                ? queueIcon(
                                        queue, viewer, queue.game().groupedModeTitle(queue.mode()))
                                : queueIcon(queue, viewer),
                clicker -> {
                    if (hasPicks(clicker, queue)) {
                        openPicks(clicker, queue);
                        return;
                    }
                    clicker.closeInventory();
                    queues.join(clicker, queue);
                    openPicks(clicker, queue);
                });
    }

    private void openGroup(Player player, Minigame game, Minigame.ModeGroup group) {
        List<Entry> entries =
                queues.queuesOf(game).stream()
                        .filter(queue -> group.modes().contains(queue.mode()))
                        .map(queue -> queueEntry(queue, true))
                        .toList();
        show(
                player,
                group.title(),
                entries,
                new Entry(viewer -> backIcon(), clicker -> open(clicker, game)),
                null);
    }

    private ItemStack groupIcon(Minigame game, Minigame.ModeGroup group, Player viewer) {
        ItemStack item = new ItemStack(group.icon());
        var available =
                queues.queuesOf(game).stream()
                        .filter(queue -> group.modes().contains(queue.mode()))
                        .toList();
        item.editMeta(
                meta -> {
                    meta.displayName(plain(group.title()).decorate(TextDecoration.BOLD));
                    boolean allExperimental = allExperimental(available);
                    List<Component> lore = modeLore(allExperimental);
                    for (var queue : available) {
                        lore.add(
                                plain(
                                        listedMode(
                                                queue,
                                                game.groupedModeTitle(queue.mode())
                                                        .color(NamedTextColor.GOLD),
                                                allExperimental)));
                        queueStatus(lore, queue);
                    }
                    lore.add(plain(I18n.tr("core.menu.click_mode")).color(NamedTextColor.AQUA));
                    meta.lore(lore);
                    meta.setEnchantmentGlintOverride(
                            available.stream().anyMatch(q -> q.contains(viewer.getUniqueId())));
                });
        return item;
    }

    private void pickGame(Player player, Minigame game) throws CommandFailure {
        List<QueueService.Queue> available = queues.queuesOf(game);
        if (available.isEmpty()) {
            return;
        }

        Optional<QueueService.Queue> mine = queues.queueOf(player);
        if (mine.isPresent() && mine.get().game() == game && hasPicks(player, mine.get())) {
            openPicks(player, mine.get());
            return;
        }
        if (game.showModes() && sessions.sessionOf(game, game.defaultMode()).isEmpty()) {
            open(player, game);
            return;
        }
        player.closeInventory();
        queues.join(player, available.getFirst());
        openPicks(player, available.getFirst());
    }

    /**
     * After joining: each vote menu, then the team menu, for whichever the game has. Does nothing
     * unless they are in the queue (joining a running game spectates).
     */
    public void openPicks(Player player, QueueService.Queue queue) {
        if (!queue.contains(player.getUniqueId())) {
            return;
        }
        openPick(player, queue, 0);
    }

    /**
     * The menu at this step: the queue's ballots in order, then teams; past the end the last one
     * stays open.
     */
    private void openPick(Player player, QueueService.Queue queue, int step) {
        List<Ballot> ballots = queue.ballots();
        if (step < ballots.size()) {
            openBallot(player, queue, ballots.get(step));
        } else if (!queue.teamColors().isEmpty()) {
            openTeams(player, queue);
        } else if (queue.game() instanceof QueueSettings settings) {
            Holder holder =
                    show(
                            player,
                            queue.displayName(),
                            List.of(queueSettingsEntry(queue, settings)),
                            backFrom(queue, step),
                            null);
            holder.queue = queue;
        }
    }

    private Entry queueSettingsEntry(QueueService.Queue queue, QueueSettings settings) {
        return new Entry(
                viewer -> {
                    List<Component> lore =
                            new ArrayList<>(settings.settingsSummary(queue.settings()));
                    lore.add(
                            I18n.tr(
                                            queue.canEditSettings(viewer)
                                                    ? "core.queue.settings_edit"
                                                    : "core.queue.settings_host")
                                    .color(NamedTextColor.GRAY));
                    return infoIcon(Material.WRITABLE_BOOK, I18n.tr("core.queue.settings"), lore);
                },
                player -> {
                    requireQueued(player, queue);
                    if (!queue.canEditSettings(player)) {
                        throw new CommandFailure(I18n.tr("core.queue.settings_host"));
                    }
                    long revision = queue.settingsRevision();
                    fromInventory(
                            player,
                            () -> {
                                if (!queue.canEditSettings(player)
                                        || revision != queue.settingsRevision()) return;
                                settings.editSettings(
                                        player,
                                        queue.settings(),
                                        options -> queue.updateSettings(player, revision, options),
                                        () -> openPicks(player, queue));
                            });
                });
    }

    /** Back from the first pick menu: the mode menu, or the game menu for one mode. */
    private Entry backFromPicks(QueueService.Queue queue) {
        return new Entry(
                viewer -> backIcon(),
                clicker -> {
                    if (queue.game().showModes()) {
                        var group = modeGroup(queue.game(), queue.mode());
                        if (queue.game().standaloneMode(queue.mode()) && group.isEmpty()) {
                            open(clicker);
                        } else if (queue.game().id().equals("party")) {
                            openBoard(clicker, group.isPresent() ? Board.PVP : Board.ARCADE);
                        } else if (group.isPresent()) openGroup(clicker, queue.game(), group.get());
                        else open(clicker, queue.game());
                    } else {
                        open(clicker);
                    }
                });
    }

    /** Back to the menu before this step. */
    private Entry backFrom(QueueService.Queue queue, int step) {
        if (step == 0) {
            return backFromPicks(queue);
        }
        return new Entry(viewer -> backIcon(), clicker -> openPick(clicker, queue, step - 1));
    }

    /** One vote of the queue the player is in; any pick moves on to the next menu. */
    public void openBallot(Player player, QueueService.Queue queue, Ballot ballot) {
        int step = queue.ballots().indexOf(ballot);
        List<String> choices = ballot.choices().get();
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < choices.size(); i++) {
            String choice = choices.get(i);
            Material material = ballot.icon(i, choices.size());
            entries.add(
                    new Entry(
                            viewer -> choiceIcon(queue, ballot, choice, material, viewer),
                            clicker -> vote(clicker, queue, ballot, choice, step)));
        }
        Entry any =
                new Entry(
                        viewer -> anyChoiceIcon(queue, ballot, viewer),
                        clicker -> vote(clicker, queue, ballot, null, step));
        Holder holder =
                show(
                        player,
                        I18n.tr(
                                "core.menu.vote_title",
                                ballot.titleComponent(),
                                plain(queue.displayName())),
                        entries,
                        backFrom(queue, step),
                        any);
        holder.queue = queue;
    }

    private void vote(
            Player player, QueueService.Queue queue, Ballot ballot, String choice, int step)
            throws CommandFailure {
        requireQueued(player, queue);
        if (!Objects.equals(queue.vote(ballot.key(), player.getUniqueId()), choice)) {
            queues.pick(player, ballot.key(), choice);
        }
        openPick(player, queue, step + 1);
    }

    /** The colour menu of the queue the player is in; picks last only while they stay queued. */
    public void openTeams(Player player, QueueService.Queue queue) {
        List<Entry> entries = new ArrayList<>();
        int slots = queue.lineup == null ? queue.teamColors().size() : queue.lineup.slots();
        for (int i = 0; i < slots; i++) {
            int slot = i;
            TeamColor color =
                    queue.lineup == null ? queue.teamColors().get(slot) : queue.lineup.color(slot);
            entries.add(
                    new Entry(
                            viewer -> teamIcon(queue, slot, color, viewer),
                            clicker -> {
                                requireQueued(clicker, queue);
                                if (queue.lineup == null) queues.pickTeam(clicker, color);
                                else queues.pickSlot(clicker, slot);
                            }));
        }
        if (queue.game() instanceof QueueSettings settings) {
            entries.add(queueSettingsEntry(queue, settings));
        }
        Entry back = backFrom(queue, queue.ballots().size());
        Entry auto =
                new Entry(
                        viewer -> autoTeamIcon(queue, viewer),
                        clicker -> {
                            requireQueued(clicker, queue);
                            queues.clearTeamPick(clicker);
                        });
        Holder holder =
                show(
                        player,
                        I18n.tr("core.menu.team_title", plain(queue.displayName())),
                        entries,
                        back,
                        auto);
        holder.queue = queue;
    }

    /** Queued with a vote or team to pick. */
    private static boolean hasPicks(Player player, QueueService.Queue queue) {
        return queue.contains(player.getUniqueId())
                && (queue.game() instanceof QueueSettings
                        || !queue.ballots().isEmpty()
                        || !queue.teamColors().isEmpty());
    }

    private static void requireQueued(Player player, QueueService.Queue queue)
            throws CommandFailure {
        if (!queue.contains(player.getUniqueId())) {
            player.closeInventory();
            throw new CommandFailure(I18n.tr("core.queue.no_longer_queued"));
        }
    }

    /**
     * Lays the icons out centred on the middle rows, with optional back and extra buttons below.
     */
    private Holder show(
            Player player, Component title, List<Entry> entries, Entry back, Entry extra) {
        return show(player, title, entries, back, extra, 0);
    }

    private Holder show(
            Player player,
            Component title,
            List<Entry> entries,
            Entry back,
            Entry extra,
            int page) {
        int offset = page * 28;
        int count = Math.min(28, entries.size() - offset);
        int perRow = 7;
        int contentRows = Math.max(1, (count + perRow - 1) / perRow);
        int rows = Math.min(6, contentRows + 2);
        Holder holder = new Holder();
        int pages = Math.max(1, (entries.size() + 27) / 28);
        holder.inventory =
                Bukkit.createInventory(
                        holder,
                        rows * 9,
                        I18n.render(
                                pages > 1
                                        ? I18n.tr("core.menu.page_title", title, page + 1, pages)
                                        : title,
                                player));
        for (int i = 0; i < count; i++) {
            int row = 1 + i / perRow;
            int inRow = Math.min(perRow, count - (row - 1) * perRow);
            // Centre each row; with an even count the icons sit one slot apart.
            int index = i % perRow;
            int column;
            if (inRow <= 4) {
                column = 4 - (inRow - 1) + index * 2;
            } else {
                column = 1 + (perRow - inRow) / 2 + index;
            }
            holder.entries.put(row * 9 + column, entries.get(offset + i));
        }
        int bottom = (rows - 1) * 9;
        if (back != null) {
            holder.entries.put(bottom + (extra != null ? 3 : 4), back);
        }
        if (extra != null) {
            holder.entries.put(bottom + (back != null ? 5 : 4), extra);
        }
        if (page > 0) {
            holder.entries.put(
                    bottom,
                    new Entry(
                            viewer -> navigationIcon(I18n.tr("core.menu.previous_page")),
                            clicker -> {
                                Holder previous =
                                        show(clicker, title, entries, back, extra, page - 1);
                                previous.queue = holder.queue;
                            }));
        }
        if (page + 1 < pages) {
            holder.entries.put(
                    bottom + 8,
                    new Entry(
                            viewer -> navigationIcon(I18n.tr("core.menu.next_page")),
                            clicker -> {
                                Holder next = show(clicker, title, entries, back, extra, page + 1);
                                next.queue = holder.queue;
                            }));
        }
        render(holder, player);
        player.openInventory(holder.inventory);
        return holder;
    }

    private void render(Holder holder, Player viewer) {
        if (holder.board != null) {
            populateParty(holder, viewer);
            // Removed queues and conditional actions must also disappear from the view.
            for (int slot = 0; slot < holder.inventory.getSize(); slot++) {
                if (!holder.entries.containsKey(slot)) holder.inventory.setItem(slot, null);
            }
        }
        holder.entries.forEach(
                (slot, entry) ->
                        holder.inventory.setItem(
                                slot, I18n.item(entry.icon().apply(viewer), viewer)));
    }

    private void populateParty(Holder holder, Player player) {
        holder.entries.clear();
        Minigame game = sessions.game("party");
        String mode = holder.board == Board.PVP ? "pvp" : "party_games";
        Optional<ActiveSession> running = sessions.sessionOf(game, mode);
        Map<String, QueueService.Queue> available = new LinkedHashMap<>();
        for (QueueService.Queue queue : queues.queuesOf(game)) available.put(queue.mode(), queue);

        if (running.isPresent()) {
            var lore = modeLore(game.experimental(running.get().mode()));
            lore.add(I18n.tr("core.menu.click_spectate").color(NamedTextColor.AQUA));
            holder.entries.put(
                    4,
                    new Entry(
                            viewer ->
                                    infoIcon(
                                            Material.ENDER_EYE,
                                            I18n.tr(
                                                            "core.menu.party.spectate",
                                                            running.get().displayName())
                                                    .color(NamedTextColor.AQUA),
                                            lore),
                            clicker -> {
                                clicker.closeInventory();
                                queues.spectate(clicker, game, mode);
                            }));
        } else if (holder.board == Board.ARCADE && available.containsKey("party_games")) {
            holder.entries.put(
                    4,
                    partyEntry(
                            available.get("party_games"),
                            "tournament",
                            NamedTextColor.LIGHT_PURPLE));
        }

        switch (holder.board) {
            case ROUNDS -> populateRounds(holder, game, available);
            case PVP -> {
                var modes = game.modeGroups().getFirst().modes();
                for (int i = 0; i < modes.size(); i++) {
                    var queue = available.get(modes.get(i));
                    if (queue != null)
                        holder.entries.put(
                                10 + 2 * i,
                                partyEntry(
                                        queue, i == 0 ? "duels" : "combat", NamedTextColor.GOLD));
                }
            }
            case ARCADE -> populateArcade(holder, game, available);
        }
        int footer = holder.inventory.getSize() - 9;
        holder.entries.put(
                footer,
                new Entry(
                        viewer -> backIcon(),
                        clicker -> {
                            if (holder.board == Board.ROUNDS) openBoard(clicker, Board.ARCADE);
                            else open(clicker);
                        }));
        holder.entries.put(
                footer + 4,
                new Entry(
                        this::currentQueueIcon,
                        clicker -> {
                            Optional<QueueService.Queue> current = queues.queueOf(clicker);
                            if (current.isPresent()) openPicks(clicker, current.get());
                        }));
        if (queues.queueOf(player).isPresent()) {
            holder.entries.put(
                    footer + 8,
                    new Entry(
                            viewer -> {
                                Optional<QueueService.Queue> current = queues.queueOf(viewer);
                                return infoIcon(
                                        Material.BARRIER,
                                        I18n.tr("core.menu.party.leave_queue")
                                                .color(NamedTextColor.RED),
                                        current.map(
                                                        queue ->
                                                                List.<Component>of(
                                                                        I18n.tr(
                                                                                        "core.menu.party.leave_hint",
                                                                                        queue
                                                                                                .displayName())
                                                                                .color(
                                                                                        NamedTextColor
                                                                                                .GRAY)))
                                                .orElseGet(List::of));
                            },
                            clicker -> {
                                // QueueService.leave also leaves active games: never call it for a
                                // stale queue view.
                                if (queues.queueOf(clicker).isPresent()) queues.leave(clicker);
                            }));
        }
    }

    private void populateArcade(
            Holder holder, Minigame game, Map<String, QueueService.Queue> available) {
        if (PARTY_GROUPS.stream()
                        .flatMap(group -> group.modes().stream())
                        .anyMatch(available::containsKey)
                || game instanceof PresetGame presets && !presets.presets().isEmpty())
            holder.entries.put(
                    5,
                    new Entry(
                            viewer ->
                                    infoIcon(
                                            Material.BOOKSHELF,
                                            I18n.tr("core.menu.party.rounds")
                                                    .color(NamedTextColor.AQUA),
                                            List.of(
                                                    I18n.tr("core.menu.party.rounds_hint")
                                                            .color(NamedTextColor.GRAY),
                                                    I18n.tr("core.menu.click_mode")
                                                            .color(NamedTextColor.AQUA))),
                            clicker -> openBoard(clicker, Board.ROUNDS)));
        if (available.containsKey("sumo_ffa"))
            holder.entries.put(
                    12, partyEntry(available.get("sumo_ffa"), "combat", NamedTextColor.GOLD));
        if (available.containsKey("gartic_phone"))
            holder.entries.put(
                    14,
                    partyEntry(
                            available.get("gartic_phone"),
                            "creative",
                            NamedTextColor.LIGHT_PURPLE));
        var duo = sessions.game("duo");
        if (duo == null) return;
        arcadeRow(
                holder,
                duo,
                List.of("cut", "hotline"),
                18,
                Material.GOLDEN_SWORD,
                "duo.menu.duels",
                NamedTextColor.GOLD);
        arcadeRow(
                holder,
                duo,
                List.of("kitchen", "mechanic"),
                27,
                Material.TOTEM_OF_UNDYING,
                "duo.menu.coop",
                NamedTextColor.GREEN);
    }

    private void arcadeRow(
            Holder holder,
            Minigame game,
            List<String> groups,
            int row,
            Material marker,
            String label,
            NamedTextColor color) {
        for (int i = 0; i < groups.size(); i++) {
            var queue = queues.find(game, groups.get(i)).filter(QueueService.Queue::enabled);
            if (queue.isEmpty()) continue;
            holder.entries.putIfAbsent(
                    row,
                    new Entry(
                            viewer ->
                                    infoIcon(
                                            marker,
                                            I18n.tr(label).color(color),
                                            List.of(
                                                    I18n.tr("core.menu.party.group_hint")
                                                            .color(NamedTextColor.GRAY))),
                            clicker -> {}));
            int slot = row + 5 - groups.size() + 2 * i;
            holder.entries.put(slot, queueEntry(queue.get(), false));
        }
    }

    private void populateRounds(
            Holder holder, Minigame game, Map<String, QueueService.Queue> available) {
        if (game instanceof PresetGame presets) {
            holder.entries.put(0, presetEditorEntry(presets));
            holder.entries.put(1, presetBrowserEntry(presets, true));
            holder.entries.put(2, presetBrowserEntry(presets, false));
        }

        for (PartyGroup group : PARTY_GROUPS) {
            if (group.modes().stream().noneMatch(available::containsKey)) continue;
            holder.entries.put(
                    group.markerSlot(),
                    new Entry(
                            viewer ->
                                    infoIcon(
                                            group.marker(),
                                            I18n.tr("core.menu.party.group." + group.key())
                                                    .color(group.color()),
                                            List.of(
                                                    I18n.tr("core.menu.party.group_hint")
                                                            .color(NamedTextColor.GRAY))),
                            clicker -> {}));
            for (int index = 0; index < group.modes().size(); index++) {
                QueueService.Queue queue = available.get(group.modes().get(index));
                if (queue != null)
                    holder.entries.put(
                            group.firstModeSlot() + index,
                            partyEntry(queue, group.key(), group.color()));
            }
        }
    }

    private Entry partyEntry(QueueService.Queue queue, String group, NamedTextColor color) {
        return new Entry(
                viewer -> partyQueueIcon(queue, group, color, viewer),
                clicker -> {
                    if (!queue.enabled() || queue.running().isPresent()) return;
                    if (!queue.contains(clicker.getUniqueId())) queues.join(clicker, queue);
                    openPicks(clicker, queue);
                });
    }

    private ItemStack partyQueueIcon(
            QueueService.Queue queue, String group, NamedTextColor color, Player viewer) {
        List<Component> lore = modeLore(queue.experimental());
        addDescription(lore, queue.game().description(queue.mode()));
        lore.add(plain(I18n.tr("core.menu.party.format." + group).color(NamedTextColor.DARK_GRAY)));
        lore.add(Component.empty());
        if (queue.running().isPresent()) {
            lore.add(I18n.tr("core.menu.party.match_running").color(NamedTextColor.YELLOW));
            lore.add(I18n.tr("core.menu.party.spectate_above").color(NamedTextColor.GRAY));
        } else {
            partyQueueStatus(lore, queue);
            lore.add(Component.empty());
            if (hasPicks(viewer, queue)) {
                pickStatus(lore, queue, viewer);
            } else {
                lore.add(
                        I18n.tr(
                                        queue.contains(viewer.getUniqueId())
                                                ? "core.menu.in_this_queue"
                                                : "core.menu.click_join")
                                .color(
                                        queue.contains(viewer.getUniqueId())
                                                ? NamedTextColor.GREEN
                                                : NamedTextColor.AQUA));
            }
        }
        Component title = queue.game().modeTitle(queue.mode());
        ItemStack item = infoIcon(queue.game().icon(queue.mode()), title.color(color), lore);
        item.editMeta(
                meta -> meta.setEnchantmentGlintOverride(queue.contains(viewer.getUniqueId())));
        return item;
    }

    private ItemStack currentQueueIcon(Player viewer) {
        Optional<QueueService.Queue> current = queues.queueOf(viewer);
        if (current.isEmpty()) {
            return infoIcon(
                    Material.COMPASS,
                    I18n.tr("core.menu.party.no_queue").color(NamedTextColor.GRAY),
                    List.of(I18n.tr("core.menu.party.choose_game").color(NamedTextColor.GRAY)));
        }
        QueueService.Queue queue = current.get();
        List<Component> lore = modeLore(queue.experimental());
        partyQueueStatus(lore, queue);
        if (hasPicks(viewer, queue)) pickStatus(lore, queue, viewer);
        ItemStack item =
                infoIcon(
                        Material.COMPASS,
                        I18n.tr("core.menu.party.current_queue", queue.displayName())
                                .color(NamedTextColor.GREEN),
                        lore);
        item.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        return item;
    }

    private static void partyQueueStatus(List<Component> lore, QueueService.Queue queue) {
        lore.add(
                I18n.tr(
                                "core.menu.party.queue_status",
                                queue.countText(),
                                Math.max(0, queue.minPlayers() - queue.size()))
                        .color(NamedTextColor.GRAY));
        for (Ballot ballot : queue.ballots()) {
            lore.add(
                    I18n.tr(
                                    "core.menu.ballot_status",
                                    ballot.titleComponent(),
                                    queue.leadingComponent(ballot).color(NamedTextColor.GOLD))
                            .color(NamedTextColor.GRAY));
        }
        if (queue.countdown() != null) {
            lore.add(I18n.tr("core.menu.starts_in", queue.countdown()).color(NamedTextColor.GREEN));
        }
    }

    private static ItemStack infoIcon(Material material, Component title, List<Component> lore) {
        ItemStack item = new ItemStack(material);
        item.editMeta(
                meta -> {
                    meta.displayName(plain(title).decorate(TextDecoration.BOLD));
                    meta.lore(lore.stream().map(QueueMenu::plain).toList());
                });
        return item;
    }

    private ItemStack gameIcon(Minigame game, Player viewer) {
        ItemStack item = new ItemStack(game.icon());
        Optional<ActiveSession> running = sessions.sessionOf(game, game.defaultMode());
        List<QueueService.Queue> gameQueues = queues.queuesOf(game);
        boolean mine = gameQueues.stream().anyMatch(queue -> queue.contains(viewer.getUniqueId()));
        item.editMeta(
                meta -> {
                    meta.displayName(plain(game.displayName()).decorate(TextDecoration.BOLD));
                    boolean allExperimental = allExperimental(gameQueues);
                    List<Component> lore =
                            modeLore(
                                    running.map(match -> game.experimental(match.mode()))
                                            .orElse(allExperimental));
                    addDescription(
                            lore,
                            game instanceof RankedGame
                                    ? I18n.tr("core.duels.description")
                                    : game.description(game.defaultMode()));
                    lore.add(Component.empty());
                    if (running.isPresent()) {
                        lore.add(
                                plain(
                                        I18n.tr("core.menu.being_played")
                                                .color(NamedTextColor.YELLOW)));
                        lore.add(
                                plain(
                                        I18n.tr("core.menu.click_spectate")
                                                .color(NamedTextColor.AQUA)));
                    } else {
                        if (game.showModes()) {
                            List<String> classic =
                                    game instanceof PresetGame presets
                                            ? presets.classicModes()
                                            : game.modes();
                            for (QueueService.Queue queue : gameQueues) {
                                if (!classic.contains(queue.mode())) continue;
                                lore.add(
                                        plain(
                                                I18n.tr(
                                                        "core.menu.mode_status",
                                                        listedMode(
                                                                queue,
                                                                game.modeTitle(queue.mode())
                                                                        .colorIfAbsent(
                                                                                NamedTextColor
                                                                                        .GRAY),
                                                                allExperimental),
                                                        Component.text(
                                                                queue.countText(),
                                                                NamedTextColor.WHITE),
                                                        leadingSummary(queue)
                                                                .color(NamedTextColor.DARK_GRAY))));
                            }
                        } else if (!game.showModes() && !gameQueues.isEmpty()) {
                            queueStatus(lore, gameQueues.getFirst());
                        }
                        lore.add(Component.empty());
                        Optional<QueueService.Queue> queued = queues.queueOf(viewer);
                        if (mine && queued.isPresent() && hasPicks(viewer, queued.get())) {
                            pickStatus(lore, queued.get(), viewer);
                        } else {
                            lore.add(
                                    plain(
                                            mine
                                                    ? I18n.tr("core.menu.you_queued")
                                                            .color(NamedTextColor.GREEN)
                                                    : I18n.tr(
                                                                    game.showModes()
                                                                            ? "core.menu.click_mode"
                                                                            : "core.menu.click_join")
                                                            .color(NamedTextColor.AQUA)));
                        }
                    }
                    meta.lore(lore);
                    meta.setEnchantmentGlintOverride(mine);
                });
        return item;
    }

    private ItemStack queueIcon(QueueService.Queue queue, Player viewer) {
        return queueIcon(
                queue,
                viewer,
                queue.game() instanceof RankedGame
                        ? queue.game().modeTitle(queue.mode())
                        : queue.displayName());
    }

    private ItemStack queueIcon(QueueService.Queue queue, Player viewer, Component title) {
        ItemStack item = new ItemStack(queue.game().icon(queue.mode()));
        Optional<ActiveSession> running = queue.running();
        boolean mine = queue.contains(viewer.getUniqueId());
        item.editMeta(
                meta -> {
                    meta.displayName(plain(title).decorate(TextDecoration.BOLD));
                    List<Component> lore = modeLore(queue.experimental());
                    addDescription(lore, queue.game().description(queue.mode()));
                    if (queue.game() instanceof RankedGame ranked) {
                        var record = ranked.ratings().get(queue.mode(), viewer.getUniqueId());
                        lore.add(plain(I18n.tr("core.duels.rating", record.elo())));
                        lore.add(
                                plain(
                                        I18n.tr(
                                                "core.duels.stats",
                                                record.wins(),
                                                record.draws(),
                                                record.losses())));
                        lore.add(plain(I18n.tr("core.duels.warning")));
                    }
                    if (queue.lineup != null)
                        addDescription(
                                lore,
                                I18n.tr(
                                        queue.lineup.pairs()
                                                ? "core.menu.pair_auto"
                                                : "core.menu.spread_auto"));
                    lore.add(Component.empty());
                    if (running.isPresent()) {
                        lore.add(
                                plain(
                                        I18n.tr(
                                                        "core.menu.session_played",
                                                        running.get().displayName())
                                                .color(NamedTextColor.YELLOW)));
                        lore.add(
                                plain(
                                        I18n.tr("core.menu.click_spectate")
                                                .color(NamedTextColor.AQUA)));
                    } else {
                        queueStatus(lore, queue);
                        lore.add(Component.empty());
                        if (hasPicks(viewer, queue)) {
                            pickStatus(lore, queue, viewer);
                        } else {
                            lore.add(
                                    plain(
                                            mine
                                                    ? I18n.tr("core.menu.in_this_queue")
                                                            .color(NamedTextColor.GREEN)
                                                    : I18n.tr("core.menu.click_join")
                                                            .color(NamedTextColor.AQUA)));
                        }
                    }
                    meta.lore(lore);
                    meta.setEnchantmentGlintOverride(mine);
                });
        return item;
    }

    /** " (hard, mibc)": what each ballot would pick now; "" without ballots. */
    private static Component leadingSummary(QueueService.Queue queue) {
        List<Component> leading = queue.ballots().stream().map(queue::leadingComponent).toList();
        return leading.isEmpty()
                ? Component.empty()
                : I18n.tr(
                        "core.menu.leading_summary",
                        Component.join(JoinConfiguration.separator(Component.text(", ")), leading));
    }

    /** Their votes and team, and where a click takes them. */
    private static void pickStatus(List<Component> lore, QueueService.Queue queue, Player viewer) {
        List<Component> what = new ArrayList<>();
        for (Ballot ballot : queue.ballots()) {
            String vote = queue.vote(ballot.key(), viewer.getUniqueId());
            lore.add(
                    plain(
                            I18n.tr(
                                            "core.menu.your_ballot",
                                            ballot.titleComponent(),
                                            ballot.choiceComponent(vote)
                                                    .color(NamedTextColor.WHITE))
                                    .color(NamedTextColor.GRAY)));
            what.add(ballot.titleComponent());
        }
        if (!queue.teamColors().isEmpty()) {
            TeamColor pick = queue.teamPick(viewer.getUniqueId());
            lore.add(
                    plain(
                            I18n.tr(
                                            "core.menu.your_team",
                                            queue.lineup != null && pick != null
                                                    ? queue.lineup.label(
                                                            queue.lineup.slot(viewer.getUniqueId()))
                                                    : pick != null
                                                            ? pick.displayNameComponent()
                                                            : I18n.tr("core.menu.auto")
                                                                    .color(NamedTextColor.WHITE))
                                    .color(NamedTextColor.GRAY)));
            what.add(I18n.tr("core.menu.team"));
        }
        lore.add(
                plain(
                        I18n.tr(
                                        "core.menu.click_picks",
                                        Component.join(
                                                JoinConfiguration.separator(Component.text(", ")),
                                                what))
                                .color(NamedTextColor.AQUA)));
    }

    private ItemStack choiceIcon(
            QueueService.Queue queue,
            Ballot ballot,
            String choice,
            Material material,
            Player viewer) {
        ItemStack item = new ItemStack(material);
        boolean mine = choice.equals(queue.vote(ballot.key(), viewer.getUniqueId()));
        List<Player> voters = queue.votedFor(ballot.key(), choice);
        item.editMeta(
                meta -> {
                    meta.displayName(
                            plain(ballot.choiceComponent(choice).color(NamedTextColor.WHITE))
                                    .decorate(TextDecoration.BOLD));
                    List<Component> lore = new ArrayList<>();
                    if (choice.equals(queue.leading(ballot))) {
                        lore.add(plain(I18n.tr("core.menu.leading").color(NamedTextColor.GOLD)));
                    }
                    String fallback = ballot.fallback() == null ? null : ballot.fallback().get();
                    if (choice.equals(fallback)) {
                        lore.add(
                                plain(
                                        I18n.tr("core.menu.default_ties")
                                                .color(NamedTextColor.DARK_GRAY)));
                    }
                    if (voters.isEmpty()) {
                        lore.add(
                                plain(
                                        I18n.tr("core.menu.no_votes")
                                                .color(NamedTextColor.DARK_GRAY)));
                    } else {
                        lore.add(
                                plain(
                                        I18n.tr("core.menu.votes", voters.size())
                                                .color(NamedTextColor.GRAY)));
                        for (Player voter : voters) {
                            lore.add(
                                    plain(
                                            Component.text()
                                                    .append(
                                                            Component.text(
                                                                    " • ",
                                                                    NamedTextColor.DARK_GRAY))
                                                    .append(
                                                            Component.text(
                                                                    voter.getName(),
                                                                    NamedTextColor.WHITE))
                                                    .build()));
                        }
                    }
                    lore.add(Component.empty());
                    lore.add(
                            plain(
                                    mine
                                            ? I18n.tr("core.menu.your_vote")
                                                    .color(NamedTextColor.GREEN)
                                            : I18n.tr("core.menu.click_vote")
                                                    .color(NamedTextColor.AQUA)));
                    meta.lore(lore);
                    meta.setEnchantmentGlintOverride(mine);
                });
        return item;
    }

    private ItemStack anyChoiceIcon(QueueService.Queue queue, Ballot ballot, Player viewer) {
        ItemStack item = new ItemStack(Material.GLASS);
        boolean mine = queue.vote(ballot.key(), viewer.getUniqueId()) == null;
        item.editMeta(
                meta -> {
                    meta.displayName(
                            plain(I18n.tr("core.ballot.any").color(NamedTextColor.WHITE))
                                    .decorate(TextDecoration.BOLD));
                    List<Component> lore = new ArrayList<>();
                    lore.add(plain(I18n.tr("core.menu.leave_votes").color(NamedTextColor.GRAY)));
                    lore.add(
                            plain(
                                    I18n.tr(
                                                    "core.menu.leading_value",
                                                    queue.leadingComponent(ballot)
                                                            .color(NamedTextColor.GOLD))
                                            .color(NamedTextColor.GRAY)));
                    lore.add(Component.empty());
                    lore.add(
                            plain(
                                    mine
                                            ? I18n.tr("core.menu.your_choice")
                                                    .color(NamedTextColor.GREEN)
                                            : I18n.tr("core.menu.clear_vote")
                                                    .color(NamedTextColor.AQUA)));
                    meta.lore(lore);
                    meta.setEnchantmentGlintOverride(mine);
                });
        return item;
    }

    private ItemStack teamIcon(QueueService.Queue queue, int slot, TeamColor color, Player viewer) {
        ItemStack item = new ItemStack(color.woolMaterial());
        var lineup = queue.lineup;
        boolean mine =
                lineup == null
                        ? queue.teamPick(viewer.getUniqueId()) == color
                        : lineup.slot(viewer.getUniqueId()) == slot;
        List<Player> pickers =
                lineup == null
                        ? queue.pickedBy(color)
                        : lineup.members(slot).stream()
                                .map(Bukkit::getPlayer)
                                .filter(Objects::nonNull)
                                .toList();
        boolean full = lineup != null && lineup.pairs() && pickers.size() >= 2;
        if (lineup != null) item.setAmount(Math.clamp(pickers.size(), 1, 64));
        item.editMeta(
                meta -> {
                    meta.displayName(
                            plain(
                                            lineup == null
                                                    ? color.displayNameComponent()
                                                    : lineup.label(slot))
                                    .decorate(TextDecoration.BOLD));
                    List<Component> lore = new ArrayList<>();
                    if (pickers.isEmpty()) {
                        lore.add(
                                plain(I18n.tr("core.menu.nobody").color(NamedTextColor.DARK_GRAY)));
                    } else {
                        lore.add(plain(I18n.tr("core.menu.picked_by").color(NamedTextColor.GRAY)));
                        for (Player picker : pickers) {
                            lore.add(
                                    plain(
                                            Component.text()
                                                    .append(
                                                            Component.text(
                                                                    " • ",
                                                                    NamedTextColor.DARK_GRAY))
                                                    .append(
                                                            Component.text(
                                                                    picker.getName(),
                                                                    NamedTextColor.WHITE))
                                                    .build()));
                        }
                    }
                    lore.add(Component.empty());
                    lore.add(
                            plain(
                                    full && !mine
                                            ? I18n.tr("core.menu.team_full")
                                                    .color(NamedTextColor.RED)
                                            : mine
                                                    ? I18n.tr("core.menu.team_picked")
                                                            .color(NamedTextColor.GREEN)
                                                    : I18n.tr("core.menu.click_pick")
                                                            .color(NamedTextColor.AQUA)));
                    meta.lore(lore);
                    meta.setEnchantmentGlintOverride(mine);
                });
        return item;
    }

    private ItemStack autoTeamIcon(QueueService.Queue queue, Player viewer) {
        ItemStack item = new ItemStack(Material.GLASS);
        boolean mine = queue.teamPick(viewer.getUniqueId()) == null;
        item.editMeta(
                meta -> {
                    meta.displayName(
                            plain(I18n.tr("core.menu.auto").color(NamedTextColor.WHITE))
                                    .decorate(TextDecoration.BOLD));
                    List<Component> lore = new ArrayList<>();
                    lore.add(
                            plain(
                                    I18n.tr(
                                                    queue.lineup == null
                                                            ? "core.menu.auto_description"
                                                            : queue.lineup.pairs()
                                                                    ? "core.menu.pair_auto"
                                                                    : "core.menu.spread_auto")
                                            .color(NamedTextColor.GRAY)));
                    lore.add(Component.empty());
                    lore.add(
                            plain(
                                    mine
                                            ? I18n.tr("core.menu.your_choice")
                                                    .color(NamedTextColor.GREEN)
                                            : I18n.tr("core.menu.clear_pick")
                                                    .color(NamedTextColor.AQUA)));
                    meta.lore(lore);
                    meta.setEnchantmentGlintOverride(mine);
                });
        return item;
    }

    private static void queueStatus(List<Component> lore, QueueService.Queue queue) {
        if (queue.game() instanceof RankedGame) {
            lore.add(plain(I18n.tr("core.duels.waiting", queue.size()).color(NamedTextColor.GRAY)));
            return;
        }
        lore.add(
                plain(
                        I18n.tr(
                                        "core.menu.queue_status",
                                        Component.text(queue.countText(), NamedTextColor.WHITE),
                                        queue.minPlayers())
                                .color(NamedTextColor.GRAY)));
        for (Ballot ballot : queue.ballots()) {
            lore.add(
                    plain(
                            I18n.tr(
                                            "core.menu.ballot_status",
                                            ballot.titleComponent(),
                                            queue.leadingComponent(ballot)
                                                    .color(NamedTextColor.GOLD))
                                    .color(NamedTextColor.GRAY)));
        }
        if (queue.countdown() != null) {
            lore.add(
                    plain(
                            I18n.tr("core.menu.starts_in", queue.countdown())
                                    .color(NamedTextColor.GREEN)));
        }
    }

    private static boolean allExperimental(List<QueueService.Queue> modes) {
        return !modes.isEmpty() && modes.stream().allMatch(QueueService.Queue::experimental);
    }

    private static Component listedMode(
            QueueService.Queue queue, Component title, boolean allExperimental) {
        return !allExperimental && queue.experimental()
                ? I18n.tr("core.menu.experimental.entry", title)
                : title;
    }

    private static List<Component> modeLore(boolean experimental) {
        List<Component> lore = new ArrayList<>();
        if (experimental) {
            lore.add(
                    plain(I18n.tr("core.menu.experimental.title"))
                            .color(NamedTextColor.GOLD)
                            .decorate(TextDecoration.BOLD));
            lore.add(plain(I18n.tr("core.menu.experimental.hint")).color(NamedTextColor.YELLOW));
            lore.add(Component.empty());
        }
        return lore;
    }

    private static void addDescription(List<Component> lore, Component description) {
        if (!description.equals(Component.empty())) {
            lore.add(plain(description).color(NamedTextColor.GRAY));
        }
    }

    private static ItemStack backIcon() {
        return navigationIcon(I18n.tr("core.menu.back"));
    }

    private static ItemStack navigationIcon(Component label) {
        ItemStack item = new ItemStack(Material.ARROW);
        item.editMeta(meta -> meta.displayName(plain(label.color(NamedTextColor.GRAY))));
        return item;
    }

    private static Component plain(Component component) {
        return component.decoration(TextDecoration.ITALIC, false);
    }

    private void refreshOpen() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Holder holder) {
                boolean startedPlaying =
                        holder.board != null
                                && sessions.sessionOf(player)
                                        .map(session -> session.isParticipant(player))
                                        .orElse(false);
                if (startedPlaying
                        || holder.queue != null && !holder.queue.contains(player.getUniqueId())) {
                    player.closeInventory();
                } else {
                    render(holder, player);
                }
            }
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) {
            return;
        }
        event.setCancelled(true);
        if (holder.board != null && event.getWhoClicked() instanceof Player viewer) {
            render(holder, viewer);
        }
        // Raw slots past the menu size are the player's inventory.
        Entry entry = holder.entries.get(event.getRawSlot());
        if (!(event.getWhoClicked() instanceof Player player) || entry == null) {
            return;
        }
        try {
            entry.action().click(player);
        } catch (CommandFailure failure) {
            player.sendMessage(failure.text());
        }
        // Show a pick straight away, not on the next refresh.
        if (player.getOpenInventory().getTopInventory() == holder.inventory) {
            render(holder, player);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }
}
