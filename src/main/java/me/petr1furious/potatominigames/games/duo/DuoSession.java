package me.petr1furious.potatominigames.games.duo;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;

import io.papermc.paper.event.player.AsyncChatEvent;

import me.petr1furious.potatominigames.core.command.CommandFailure;
import me.petr1furious.potatominigames.core.game.*;
import me.petr1furious.potatominigames.core.team.TeamColor;
import me.petr1furious.potatominigames.games.party.CountdownFreeze;
import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.*;
import java.util.logging.Level;

/** Shared arena lifecycle for the five Arcade team queues. */
abstract class DuoSession implements GameSession, Listener {
    static final int UNTIMED = 0;
    private List<UUID> roster = List.of();
    private List<List<UUID>> teams = List.of();
    private List<TeamColor> colors = List.of();
    private volatile Map<UUID, Integer> membership = Map.of();

    final int side(UUID id) {
        return membership.getOrDefault(id, -1);
    }

    final int teamCount() {
        return teams.size();
    }

    final List<UUID> team(int side) {
        return teams.get(side);
    }

    final TeamColor colorOf(int side) {
        return colors.get(side);
    }

    final int[] sides() {
        return roster.stream().mapToInt(this::side).toArray();
    }

    final String teamNames(int side) {
        return String.join(" + ", team(side).stream().map(names::get).toList());
    }

    final Component standings(int[] scores) {
        var parts = new ArrayList<Component>();
        for (int i = 0; i < scores.length; i++)
            parts.add(
                    I18n.tr("duo.menu.score", teamNames(i), scores[i])
                            .color(colorOf(i).textColor()));
        return Component.join(
                net.kyori.adventure.text.JoinConfiguration.separator(Component.text(" • ")), parts);
    }

    final List<UUID> leaders(int[] scores) {
        int best = Arrays.stream(scores).max().orElseThrow();
        int winner = -1;
        for (int i = 0; i < scores.length; i++)
            if (scores[i] == best) {
                if (winner >= 0) return List.of();
                winner = i;
            }
        return team(winner);
    }

    private boolean teamChat() {
        return teamCount() > 1 && teams.stream().anyMatch(team -> team.size() > 1);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void teamChat(AsyncChatEvent event) {
        var members = membership;
        Integer sender = members.get(event.getPlayer().getUniqueId());
        if (sender != null && teamChat() && team(sender).size() > 1)
            event.viewers()
                    .removeIf(
                            viewer ->
                                    viewer instanceof Player p
                                            && !sender.equals(members.get(p.getUniqueId())));
    }

    final SessionServices services;
    final Random random = new Random();
    final Map<UUID, String> names = new LinkedHashMap<>();
    final Component title;
    World world;
    private final String id;
    private final boolean coop;
    private final int countdown;
    private final CountdownFreeze freeze = new CountdownFreeze();
    private long clock;
    private BukkitTask ticker;
    private BossBar bar;
    private boolean stopped, teleporting;
    private List<Component> results = List.of();

    DuoSession(SessionServices s, DuoConfig c, String mode, boolean coop) {
        services = s;
        id = mode;
        this.coop = coop;
        title = I18n.tr("duo.menu.title." + mode).color(NamedTextColor.AQUA);
        countdown = c.countdownSeconds.get() * 20;
    }

    // Non-persistent displays are lost if an arena chunk unloads between building and arrival.
    final void keepDisplaysLoaded(int centerX, int radiusX, int radiusZ) {
        for (int x = (centerX - radiusX) >> 4; x <= (centerX + radiusX) >> 4; x++)
            for (int z = (-radiusZ) >> 4; z <= radiusZ >> 4; z++)
                world.addPluginChunkTicket(x, z, services.plugin());
    }

    abstract void buildArena();

    abstract Location spawn(int index, int count);

    abstract Location viewpoint();

    abstract double outHeight();

    abstract int durationSeconds();

    abstract Component instructions();

    abstract void playTick(long elapsed);

    abstract Component status();

    abstract List<Component> sidebarLines(Player player, Component line);

    abstract List<UUID> winners();

    abstract Component scoreLine();

    List<Component> resultLines(Component outcome) {
        return List.of(outcome, scoreLine());
    }

    void preparePlayer(Player p) {}

    void beginPlay() {}

    void cleanup() {}

    long arenaTime() {
        return 6000;
    }

    final long elapsed() {
        return Math.max(0, clock - countdown);
    }

    final long remainingRoundTicks() {
        return Math.max(0, durationSeconds() * 20L - elapsed());
    }

    final boolean timedOut(long playedTicks) {
        int limit = durationSeconds();
        return limit != UNTIMED && playedTicks >= limit * 20L;
    }

    float roundProgress() {
        int limit = durationSeconds();
        return limit == UNTIMED ? 1f : (float) remainingRoundTicks() / (limit * 20L);
    }

    final boolean playing() {
        return !stopped && clock >= countdown;
    }

    final boolean alive(Player p) {
        return !stopped && names.containsKey(p.getUniqueId()) && p.isOnline() && !p.isDead();
    }

    final List<Player> alivePlayers() {
        return services.participants().onlinePlayers().stream().filter(this::alive).toList();
    }

    final void freezeMovement(Player p) {
        freeze.freeze(p);
    }

    final void releaseMovement() {
        freeze.releaseAll();
    }

    final void say(Component line) {
        services.messages().broadcast(line.colorIfAbsent(NamedTextColor.GOLD));
    }

    final void announceTitle(Component main, Component sub, int seconds) {
        var message =
                Title.title(
                        main,
                        sub,
                        Title.Times.times(
                                Duration.ZERO,
                                Duration.ofSeconds(seconds),
                                Duration.ofMillis(100)));
        for (Player p : services.session().audiencePlayers()) p.showTitle(message);
    }

    final void teleport(Player p, Location location) {
        teleporting = true;
        try {
            if (!p.teleport(location)) throw new IllegalStateException("Arena teleport failed");
        } finally {
            teleporting = false;
        }
        p.setFallDistance(0);
        p.setVelocity(new org.bukkit.util.Vector());
    }

    public final void onStart() throws CommandFailure {
        var players = services.participants().onlinePlayers();
        int size = players.size();
        if (size < 2 || services.participants().size() != size)
            throw new CommandFailure(I18n.tr("duo.menu.pair", 2));
        var grouped = new TreeMap<Integer, List<UUID>>();
        for (Player p : players) {
            UUID id = p.getUniqueId();
            names.put(id, p.getName());
            grouped.computeIfAbsent(services.teams().slot(id), ignored -> new ArrayList<>())
                    .add(id);
        }
        roster = List.copyOf(names.keySet());
        teams = grouped.values().stream().map(List::copyOf).toList();
        if (coop ? teams.stream().anyMatch(pair -> pair.size() != 2) : teamCount() < 2)
            throw new CommandFailure(
                    I18n.tr(coop ? "core.queue.need_pair" : "core.queue.need_sides"));
        var byId = new HashMap<UUID, Integer>();
        var palette = new ArrayList<TeamColor>();
        for (int i = 0; i < teamCount(); i++) {
            for (var member : team(i)) byId.put(member, i);
            palette.add(services.participants().find(team(i).getFirst()).orElseThrow().team());
        }
        colors = List.copyOf(palette);
        membership = Map.copyOf(byId);
        world =
                services.worlds()
                        .createVoid(
                                "duo_" + id + "_" + UUID.randomUUID().toString().replace("-", ""));
        services.arena().applyStandardGameRules(world);
        world.setTime(arenaTime());
        world.setStorm(false);
        world.setThundering(false);
        world.setGameRule(GameRules.PVP, false);
        world.setGameRule(GameRules.ADVANCE_TIME, false);
        world.setGameRule(GameRules.ADVANCE_WEATHER, false);
        world.setGameRule(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, 0);
        try {
            buildArena();
            bar =
                    services.bossBars()
                            .create(
                                    title,
                                    coop ? BossBar.Color.GREEN : BossBar.Color.BLUE,
                                    BossBar.Overlay.PROGRESS);
            int index = 0;
            for (Player p : players) {
                if (p.isDead()) p.spigot().respawn();
                p.closeInventory();
                p.setItemOnCursor(null);
                services.playerState().resetForRound(p, GameMode.SURVIVAL);
                p.setAbsorptionAmount(0);
                preparePlayer(p);
                if (!coop) {
                    var shirt = new ItemStack(Material.LEATHER_CHESTPLATE);
                    Color color =
                            DyeColor.valueOf(colorOf(side(p.getUniqueId())).name()).getColor();
                    shirt.editMeta(LeatherArmorMeta.class, meta -> meta.setColor(color));
                    p.getInventory().setChestplate(shirt);
                }
                teleport(p, spawn(index++, size));
                freezeMovement(p);
            }
            services.bossBars().showAll(bar);
            if (teamCount() > 1) {
                for (int i = 0; i < teamCount(); i++)
                    say(
                            I18n.tr("duo.menu.roster", i + 1, teamNames(i))
                                    .color(colorOf(i).textColor()));
                if (teamChat()) say(I18n.tr("duo.menu.chat"));
            }
            Bukkit.getPluginManager().registerEvents(this, services.plugin());
            say(instructions());
            hud();
            ticker = Bukkit.getScheduler().runTaskTimer(services.plugin(), this::tick, 1L, 1L);
        } catch (RuntimeException failure) {
            onEnd(EndReason.ABORTED);
            throw failure;
        }
    }

    private void tick() {
        if (stopped || !services.session().isRunning()) return;
        try {
            clock++;
            if (clock < countdown) {
                if (clock % 20 == 0) hud();
                return;
            }
            if (clock == countdown) {
                releaseMovement();
                for (Player p : alivePlayers())
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, .7f, 1.6f);
                beginPlay();
            }
            playTick(elapsed());
            if (stopped) return;
            if (timedOut(elapsed())) {
                finish(winners());
                return;
            }
            for (Player p : alivePlayers()) {
                if (!world.equals(p.getWorld()) || p.getLocation().getY() < outHeight())
                    teleport(p, spawn(roster.indexOf(p.getUniqueId()), roster.size()));
            }
            if (clock % 20 == 0) hud();
        } catch (RuntimeException failure) {
            services.plugin().getLogger().log(Level.SEVERE, "Duo round failed: " + id, failure);
            services.session().endGame(EndReason.ABORTED);
        }
    }

    private void hud() {
        Component line =
                playing() ? status() : I18n.tr("duo.menu.countdown", (countdown - clock) / 20);
        bar.name(title.append(Component.space()).append(line.colorIfAbsent(NamedTextColor.WHITE)));
        bar.progress(playing() ? roundProgress() : 1f - (float) clock / countdown);
        for (Player p : services.session().audiencePlayers())
            services.sidebar().update(p, title, sidebarLines(p, line));
    }

    final void finish(List<UUID> winners) {
        if (!playing()) return;
        Component outcome;
        if (coop && teamCount() == 1)
            outcome = I18n.tr(winners.isEmpty() ? "duo.menu.failure" : "duo.menu.success");
        else if (winners.isEmpty()) outcome = I18n.tr("duo.menu.draw");
        else if (winners.size() == 1)
            outcome = I18n.tr("duo.menu.winner", names.get(winners.getFirst()));
        else outcome = I18n.tr("duo.menu.team_win", teamNames(side(winners.getFirst())));
        results = resultLines(outcome);
        for (UUID winner : winners) services.award("duo", winner, 3);
        services.session().finishGame(winners.size() == 1 ? winners.getFirst() : null);
    }

    public final List<Component> summary() {
        return results;
    }

    public final Component globalResult() {
        return results.isEmpty()
                ? null
                : title.append(Component.space()).append(results.getFirst());
    }

    public final Location spectatorLocation(Player viewer) {
        return viewpoint();
    }

    public final boolean isInGame(Player p) {
        return alive(p);
    }

    public final boolean arePlayersFriendly(Player a, Player b) {
        if (membership.isEmpty()) return coop;
        int first = side(a.getUniqueId());
        return first >= 0 && first == side(b.getUniqueId());
    }

    public final void onEnd(EndReason reason) {
        if (stopped) return;
        stopped = true;
        membership = Map.of();
        HandlerList.unregisterAll(this);
        if (ticker != null) ticker.cancel();
        releaseMovement();
        services.bossBars().hideAll();
        try {
            cleanup();
        } finally {
            if (world != null && coop) world.removePluginChunkTickets(services.plugin());
        }
    }

    private void interrupt() {
        if (stopped) return;
        say(I18n.tr("duo.menu.interrupted"));
        services.session().endGame(EndReason.ABORTED);
    }

    public final void onParticipantQuit(Player p) {
        interrupt();
    }

    public final void onParticipantLeave(Player p) {
        interrupt();
    }

    public final void onPlayerDeath(PlayerDeathEvent e) {
        if (names.containsKey(e.getPlayer().getUniqueId())) interrupt();
    }

    public final void onPlayerMove(PlayerMoveEvent e) {
        if (!teleporting && alive(e.getPlayer()) && !freeze.hold(e)) handleMove(e);
    }

    protected void handleMove(PlayerMoveEvent e) {}

    public final void onPlayerJump(PlayerJumpEvent e) {
        freeze.onJump(e);
    }

    public final void onPlayerTeleport(PlayerTeleportEvent e) {
        if (!teleporting && alive(e.getPlayer())) e.setCancelled(true);
    }

    public final void onEntityDamage(EntityDamageEvent e) {
        if (world != null && world.equals(e.getEntity().getWorld())) handleDamage(e);
    }

    protected void handleDamage(EntityDamageEvent e) {
        e.setCancelled(true);
    }

    public final void onBlockPlace(BlockPlaceEvent e) {
        handleBlockPlace(e);
    }

    public final void onBlockBreak(BlockBreakEvent e) {
        handleBlockBreak(e);
    }

    protected void handleBlockPlace(BlockPlaceEvent e) {
        e.setCancelled(true);
    }

    protected void handleBlockBreak(BlockBreakEvent e) {
        e.setCancelled(true);
    }

    public void onPlayerInteract(PlayerInteractEvent e) {
        e.setCancelled(true);
    }

    public final void onFoodLevelChange(FoodLevelChangeEvent e) {
        e.setCancelled(true);
    }

    public final void onDropItem(PlayerDropItemEvent e) {
        e.setCancelled(true);
    }

    public final void onPickupItem(EntityPickupItemEvent e) {
        e.setCancelled(true);
    }

    public final void onSwapHandItems(PlayerSwapHandItemsEvent e) {
        e.setCancelled(true);
    }

    public final void onInventoryClick(InventoryClickEvent e) {
        e.setCancelled(true);
    }

    public final void onInventoryDrag(InventoryDragEvent e) {
        e.setCancelled(true);
    }
}
