package me.petr1furious.potatominigames.core.queue;

import me.petr1furious.potatominigames.core.config.ConfigRegistry;
import me.petr1furious.potatominigames.core.game.GameSession;
import me.petr1furious.potatominigames.core.game.Minigame;
import me.petr1furious.potatominigames.core.game.SessionServices;
import me.petr1furious.potatominigames.core.lobby.LobbyService;
import me.petr1furious.potatominigames.core.player.PlayerStateService;
import me.petr1furious.potatominigames.core.score.DuelRatings;
import me.petr1furious.potatominigames.core.session.ActiveSession;
import me.petr1furious.potatominigames.core.session.GamePhase;
import me.petr1furious.potatominigames.core.session.SessionManager;
import me.petr1furious.potatominigames.games.duels.DuelsGame;
import me.petr1furious.potatominigames.games.duo.DuoGame;
import me.petr1furious.potatominigames.games.party.PartyGame;
import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;

import org.bukkit.Material;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

/** Real queue membership and menu actions, using the optional Paper registry fixture. */
public final class PartyMenuMockCheck {
    public static void main(String[] args) throws Exception {
        var server = MockBukkit.mock();
        try {
            var plugin = MockBukkit.createMockPlugin();
            var configs = new ConfigRegistry(plugin);
            var states = new PlayerStateService(plugin);
            var sessions = new SessionManager(plugin, states, null, null, null, null, null);
            var lobby = new LobbyService(plugin, states, sessions);
            var game = new PartyGame(configs);
            sessions.registerGame(game);
            var duo = new DuoGame(configs);
            sessions.registerGame(duo);
            var sample = new SampleGame();
            sessions.registerGame(sample);
            var ranked =
                    new DuelsGame(
                            sessions,
                            new DuelRatings(
                                    plugin.getDataFolder().toPath().resolve("data/duels.yml")));
            sessions.registerGame(ranked);
            var queues = new QueueService(plugin, sessions, lobby);
            queues.createQueues(configs);
            var menu = new QueueMenu(plugin, sessions, queues);
            var player = server.addPlayer("MenuPlayer");

            menu.open(player);
            var main = player.getOpenInventory().getTopInventory();
            check(
                    main.contains(Material.JUKEBOX)
                            && main.contains(Material.BLAZE_ROD)
                            && main.contains(Material.IRON_SWORD)
                            && main.contains(duo.icon("bridges"))
                            && !main.contains(Material.CHERRY_BOAT),
                    "Main navigation");
            checkBadge(main.getItem(main.first(Material.BLAZE_ROD)), player, true);
            checkBadge(main.getItem(main.first(Material.IRON_SWORD)), player, false);
            checkExperimental(menu, player, configs);
            for (String mode : ranked.modes()) {
                menu.open(player);
                var root = player.getOpenInventory().getTopInventory();
                click(menu, player, root.first(ranked.icon()));
                var duels = player.getOpenInventory().getTopInventory();
                int slot = duels.first(ranked.icon(mode));
                check(slot >= 0, "Missing duel " + mode);
                checkBadge(duels.getItem(slot), player, mode.equals("rounds"));
                check(
                        lore(duels.getItem(slot), player)
                                .contains(
                                        I18n.plain(
                                                I18n.tr("core.duels.rating", 1200),
                                                player.locale())),
                        "Personal rating " + mode);
                if (mode.equals("bridges"))
                    check(
                            lore(duels.getItem(slot), player)
                                    .contains(
                                            I18n.plain(
                                                    I18n.tr("core.duels.rules.bridges"),
                                                    player.locale())),
                            "Ranked Classic description");
                click(menu, player, slot);
                var queue = queues.queueOf(player).orElseThrow();
                check(
                        queue.game() == ranked
                                && queue.mode().equals(mode)
                                && queue.minPlayers() == 2
                                && queue.maxPlayers() == 2
                                && queue.teamColors().isEmpty(),
                        "Fixed ranked roster " + mode);
                if (mode.equals("bridges"))
                    check(queue.ballots().isEmpty(), "Ranked Bridges skips variant voting");
                queues.leave(player);
            }
            menu.open(player);
            click(menu, player, main.first(Material.IRON_SWORD));
            for (int i = 0; i < 4; i++) {
                checkBadge(
                        player.getOpenInventory().getTopInventory().getItem(10 + 2 * i),
                        player,
                        game.modeGroups().getFirst().modes().get(i).equals("pvp_ffa_plus"));
                click(menu, player, 10 + 2 * i);
                check(
                        queues.queueOf(player)
                                .orElseThrow()
                                .mode()
                                .equals(game.modeGroups().getFirst().modes().get(i)),
                        "PvP variant");
            }
            configs.set("queues.party.pvp", "enabled", "false");
            server.getScheduler().performTicks(20);
            check(
                    player.getOpenInventory().getTopInventory().getItem(10) == null,
                    "Disabled PvP removed");
            click(menu, player, 12);
            check(
                    queues.queueOf(player).orElseThrow().mode().equals("pvp_ffa"),
                    "Fixed variant slot");
            click(menu, player, 18);
            check(queues.queueOf(player).isPresent(), "Back keeps queue");
            click(menu, player, main.first(Material.BLAZE_ROD));
            check(
                    queues.queueOf(player).orElseThrow().mode().equals("magic_battle"),
                    "Standalone magic");
            menu.open(player, game);
            var arcade = player.getOpenInventory().getTopInventory();
            check(
                    arcade.contains(Material.STICK)
                            && arcade.contains(Material.BRUSH)
                            && !arcade.contains(duo.icon("bridges"))
                            && !arcade.contains(Material.BLAZE_ROD),
                    "Arcade exclusives");
            click(menu, player, 44);
            check(
                    queues.queueOf(player).isEmpty() && arcade.getItem(44) == null,
                    "Leave action disappears");
            var second = server.addPlayer("Second");
            var third = server.addPlayer("Third");
            check(queues.queuesOf(duo).size() == 5, "One queue per game");
            for (var mode : duo.modes()) {
                if (mode.equals("bridges")) menu.open(player);
                else menu.open(player, duo);
                var origin = player.getOpenInventory().getTopInventory();
                boolean experimental = List.of("hotline", "kitchen", "mechanic").contains(mode);
                checkBadge(origin.getItem(origin.first(duo.icon(mode))), player, experimental);
                click(menu, player, origin.first(duo.icon(mode)));
                var picker = player.getOpenInventory().getTopInventory();
                var queue = queues.queueOf(player).orElseThrow();
                if (mode.equals("bridges")) {
                    check(
                            picker.contains(Material.SMOOTH_QUARTZ)
                                    && picker.contains(Material.BRICKS)
                                    && picker.contains(Material.RED_WOOL),
                            "Bridges variant vote");
                    check(
                            queue.decide(queue.ballot("variant")).equals("classic"),
                            "Casual without votes");
                    click(menu, player, picker.getSize() - 6);
                    var root = player.getOpenInventory().getTopInventory();
                    check(
                            root.contains(Material.JUKEBOX) && root.contains(duo.icon(mode)),
                            "Back from Bridges returns to main menu");
                    check(
                            !root.getItem(root.first(Material.JUKEBOX))
                                    .getItemMeta()
                                    .getEnchantmentGlintOverride(),
                            "Bridges does not highlight Arcade");
                    click(menu, player, root.first(duo.icon(mode)));
                    picker = player.getOpenInventory().getTopInventory();
                    click(menu, player, picker.first(Material.RED_WOOL));
                    check(
                            queue.decide(queue.ballot("variant")).equals("straight"),
                            "Classic straight bridge picked");
                    picker = player.getOpenInventory().getTopInventory();
                }
                check(
                        queue.mode().equals(mode)
                                && picker.contains(Material.RED_WOOL)
                                && picker.contains(Material.BLUE_WOOL),
                        "Direct team picker");
                queues.join(second, queue);
                queues.join(third, queue);
                if (mode.equals("bridges")) {
                    queues.pick(second, "variant", "classic");
                    check(
                            queue.decide(queue.ballot("variant")).equals("classic"),
                            "Tie keeps Casual");
                    queues.pick(third, "variant", "straight");
                    check(
                            queue.decide(queue.ballot("variant")).equals("straight"),
                            "Majority picks Classic");
                    queues.pick(second, "variant", "persistent");
                    queues.pick(third, "variant", "persistent");
                    check(
                            queue.decide(queue.ballot("variant")).equals("persistent"),
                            "Majority picks persistent");
                }
                boolean pair = List.of("kitchen", "mechanic").contains(mode);
                check(queue.lineup.slot(second.getUniqueId()) == (pair ? 0 : 1), "Default pick");
                check(
                        queue.lineup.slot(third.getUniqueId())
                                == (pair ? 1 : mode.equals("bridges") ? 0 : 2),
                        "Third pick");
                click(menu, player, picker.first(Material.BLUE_WOOL));
                check(queue.lineup.slot(player.getUniqueId()) == 1, "Manual change");
                queues.leave(player);
                queues.leave(second);
                queues.leave(third);
            }
            // MockBukkit gives closed views a null top inventory during menu refresh.
            menu.open(second);
            menu.open(third);
            menu.open(player, game);
            click(menu, player, 5);
            var allModes = player.getOpenInventory().getTopInventory();
            for (var mode : game.classicModes()) {
                boolean separate =
                        mode.equals("party_games")
                                || game.modeGroups().getFirst().modes().contains(mode)
                                || java.util.List.of("magic_battle", "gartic_phone", "sumo_ffa")
                                        .contains(mode);
                check(
                        allModes.contains(game.icon(mode)) != separate,
                        "Tournament membership: " + mode);
            }
            click(menu, player, 12);
            check(queues.queueOf(player).orElseThrow().mode().equals("sumo"), "Direct Sumo");
            click(menu, player, 45);
            check(
                    player.getOpenInventory().getTopInventory().contains(Material.BRUSH),
                    "Back to Arcade");
            check(
                    player.getOpenInventory().getTopInventory().getItem(4).getType()
                                    == Material.FIREWORK_ROCKET
                            && player.getOpenInventory().getTopInventory().getItem(5).getType()
                                    == Material.BOOKSHELF,
                    "Party Games and the round browser are adjacent in Arcade");
            click(menu, player, 4);
            check(
                    queues.queueOf(player).orElseThrow().mode().equals("party_games"),
                    "Featured tournament joins the tournament queue");
            var tournament = queues.queueOf(player).orElseThrow();
            check(
                    !tournament.ballots().isEmpty(),
                    "Tournament joining opens match-length selection");
            var length = tournament.ballot("length");
            check(tournament.decide(length).equals("medium"), "No votes select Medium");
            click(menu, player, 16); // Content row, fourth choice: Marathon.
            check(
                    "marathon".equals(tournament.vote("length", player.getUniqueId()))
                            && tournament.decide(length).equals("marathon"),
                    "Marathon click records the vote used by the queue's start decision");
            menu.open(player, game);
            click(menu, player, 5);
            queues.leave(player); // The view still contains an old Leave action.
            click(menu, player, 53);
            check(queues.queueOf(player).isEmpty(), "Stale leave actions tolerate lost membership");

            var board = player.getOpenInventory().getTopInventory();
            check(board.getItem(6) == null, "No shortcut to a second Party board");
            var direct =
                    Map.of(
                            15, "drop_tower",
                            17, "wait_for_it",
                            22, "dubki_vpn",
                            33, "hot_potato",
                            34, "jump_rope",
                            40, "less_is_better",
                            43, "chicken_shooter",
                            44, "furry_quest");
            for (var entry : direct.entrySet()) {
                int slot = entry.getKey();
                String mode = entry.getValue();
                check(
                        board.getItem(slot) != null
                                && board.getItem(slot).getType() == game.icon(mode),
                        "Missing direct Party icon for " + mode);
                click(menu, player, slot);
                check(
                        queues.queueOf(player).orElseThrow().mode().equals(mode),
                        "Direct click joins " + mode);
                check(
                        player.getOpenInventory().getTopInventory() == board,
                        "Joining " + mode + " keeps the same Party board open");
            }
            click(menu, player, 53);
            configs.set("queues.party.chicken_shooter", "enabled", "false");
            server.getScheduler().performTicks(20);
            check(board.getItem(43) == null, "Disabled shooting game disappears");
            click(menu, player, 44);
            check(
                    queues.queueOf(player).orElseThrow().mode().equals("furry_quest"),
                    "The final slot stays bound to Furry Quest");
            queues.leave(player);

            var ctor = ActiveSession.class.getDeclaredConstructors()[0];
            ctor.setAccessible(true);
            var active =
                    (ActiveSession)
                            ctor.newInstance(
                                    plugin, sessions, game, "sumo", Map.of(), states, lobby, null,
                                    null);
            @SuppressWarnings("unchecked")
            var running = (Map<String, ActiveSession>) field(sessions, "sessions");
            var pvp =
                    (ActiveSession)
                            ctor.newInstance(
                                    plugin, sessions, game, "pvp_ffa", Map.of(), states, lobby,
                                    null, null);
            running.put(game.sessionKey("pvp_ffa"), pvp);
            menu.open(player, game);
            check(
                    player.getOpenInventory().getTopInventory().getItem(4).getType()
                            == Material.FIREWORK_ROCKET,
                    "PvP leaves the tournament available");
            click(menu, player, 4);
            check(
                    queues.queueOf(player).orElseThrow().mode().equals("party_games"),
                    "Join tournament during PvP");
            menu.open(player, game);
            click(menu, player, 5);
            click(menu, player, 12);
            check(
                    queues.queueOf(player).orElseThrow().mode().equals("sumo"),
                    "Standalone round during PvP");
            check(
                    queues.find(game, "pvp_select").orElseThrow().running().orElseThrow() == pvp
                            && queues.find(game, "magic_battle").orElseThrow().running().isEmpty(),
                    "PvP variants share only the PvP match");
            menu.open(player);
            click(
                    menu,
                    player,
                    player.getOpenInventory().getTopInventory().first(Material.BLAZE_ROD));
            check(
                    queues.queueOf(player).orElseThrow().mode().equals("magic_battle"),
                    "Magic Battle join during PvP");
            queues.leave(player);
            menu.open(player, game);
            click(menu, player, 5);
            running.put("party", active);
            server.getScheduler().performTicks(20);
            check(
                    player.getOpenInventory().getTopInventory().getItem(4).getType()
                            == Material.ENDER_EYE,
                    "Starting a shared match replaces the featured action in the open menu");
            click(menu, player, 12);
            check(
                    queues.queueOf(player).isEmpty() && sessions.sessionOf(player).isEmpty(),
                    "A different mode cannot silently join or spectate the running match");
            running.clear();
            server.getScheduler().performTicks(20);
            click(menu, player, 12);
            check(
                    queues.queueOf(player).orElseThrow().mode().equals("sumo"),
                    "Ending a match restores mode joining without reopening the menu");

            queues.leave(player);
            running.put("party", active);
            set(active, "phase", GamePhase.RUNNING);
            set(active, "session", (GameSession) () -> {});
            for (String mode : game.modes())
                configs.set("queues.party." + mode, "enabled", "false");
            menu.open(player, game);
            click(menu, player, 4);
            check(
                    active.isSpectator(player)
                            && sessions.sessionOf(player).orElseThrow() == active,
                    "Disabling all queues must not block spectating the active match");
            // MockBukkit represents a closed view with a null top inventory.
            menu.open(player, game);

            var participant = server.addPlayer("Participant");
            active.participants().add(participant);
            @SuppressWarnings("unchecked")
            var indexed = (Map<java.util.UUID, ActiveSession>) field(sessions, "byPlayer");
            indexed.put(participant.getUniqueId(), active);
            menu.open(participant, game);
            server.getScheduler().performTicks(20);
            var participantView = participant.getOpenInventory().getTopInventory();
            check(
                    participantView == null || participantView.getSize() != 45,
                    "The browsing inventory closes when its viewer becomes an active participant");
            System.out.println(
                    "Party menu: direct joins, Back, leave, stale membership, disabled slots"
                            + " and live session transitions passed");
        } finally {
            MockBukkit.unmock();
        }
    }

    private static final class SampleGame implements Minigame {
        public String id() {
            return "sample";
        }

        public Component displayName() {
            return Component.text("Sample");
        }

        public Material icon() {
            return Material.AMETHYST_SHARD;
        }

        public List<String> modes() {
            return List.of("preview", "stable");
        }

        public boolean experimental(String mode) {
            return mode.equals("preview");
        }

        public GameSession createSession(SessionServices services, String mode) {
            throw new AssertionError("Menu check started a match");
        }
    }

    private static void checkExperimental(QueueMenu menu, PlayerMock player, ConfigRegistry configs)
            throws Exception {
        var main = player.getOpenInventory().getTopInventory();
        int sample = main.first(Material.AMETHYST_SHARD);
        var title = I18n.plain(I18n.tr("core.menu.experimental.title"), player.locale());
        var mixed = lore(main.getItem(sample), player);
        check(
                !mixed.contains(title)
                        && mixed.stream()
                                .anyMatch(
                                        line ->
                                                line.contains(
                                                        I18n.plain(
                                                                I18n.tr(
                                                                        "core.menu.experimental.entry",
                                                                        "preview"),
                                                                player.locale()))),
                "Mixed menu flags only the preview row");
        click(menu, player, sample);
        var variants = player.getOpenInventory().getTopInventory();
        checkBadge(variants.getItem(12), player, true);
        checkBadge(variants.getItem(14), player, false);
        configs.set("queues.sample.stable", "enabled", "false");
        menu.open(player);
        checkBadge(player.getOpenInventory().getTopInventory().getItem(sample), player, true);
        configs.set("queues.sample.stable", "enabled", "true");
    }

    private static void checkBadge(ItemStack item, PlayerMock player, boolean expected) {
        var title = I18n.plain(I18n.tr("core.menu.experimental.title"), player.locale());
        var hint = I18n.plain(I18n.tr("core.menu.experimental.hint"), player.locale());
        var lines = lore(item, player);
        check(
                expected
                        ? lines.size() >= 2 && lines.subList(0, 2).equals(List.of(title, hint))
                        : !lines.contains(title) && !lines.contains(hint),
                "Unexpected experimental badge for " + item.getType() + ": " + lines);
    }

    private static List<String> lore(ItemStack item, PlayerMock player) {
        return item.getItemMeta().lore().stream()
                .map(line -> I18n.plain(line, player.locale()))
                .toList();
    }

    private static void click(QueueMenu menu, PlayerMock player, int slot) {
        menu.onClick(
                new InventoryClickEvent(
                        player.getOpenInventory(),
                        InventoryType.SlotType.CONTAINER,
                        slot,
                        ClickType.LEFT,
                        InventoryAction.PICKUP_ALL));
    }

    private static Object field(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
