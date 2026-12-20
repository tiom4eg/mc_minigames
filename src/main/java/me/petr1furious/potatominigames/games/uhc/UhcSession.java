package me.petr1furious.potatominigames.games.uhc;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent;
import com.destroystokyo.paper.profile.PlayerProfile;

import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;

import me.petr1furious.potatominigames.core.command.CommandFailure;
import me.petr1furious.potatominigames.core.game.EndReason;
import me.petr1furious.potatominigames.core.game.GameSession;
import me.petr1furious.potatominigames.core.game.SessionServices;
import me.petr1furious.potatominigames.core.player.Participant;
import me.petr1furious.potatominigames.core.team.TeamColor;
import me.petr1furious.potatominigames.core.text.TimeFormat;
import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Piglin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.event.world.PortalCreateEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectTypeCategory;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

final class UhcSession implements GameSession {
    private static final int BODY_SECONDS = 90;
    private static final EquipmentSlot[] BODY_EQUIPMENT = {
        EquipmentSlot.HAND,
        EquipmentSlot.OFF_HAND,
        EquipmentSlot.FEET,
        EquipmentSlot.LEGS,
        EquipmentSlot.CHEST,
        EquipmentSlot.HEAD
    };

    private static final class Fighter {
        final UUID id;
        final String name;
        final TeamColor team;
        boolean alive = true;
        Body body;

        Fighter(Participant participant, boolean teams) {
            id = participant.id();
            name = participant.name();
            team = teams ? participant.team() : null;
        }

        Component displayName() {
            return Component.text(name, team == null ? NamedTextColor.AQUA : team.textColor());
        }
    }

    /** Gear held or worn by the proxy belongs to the proxy, not this storage array. */
    private static final class Body {
        final Piglin mob;
        final ItemStack[] storage;
        final PlayerProfile profile;
        final int slot;
        final int food;
        final float saturation;
        final float exhaustion;
        final int level;
        final float exp;
        final int totalExp;
        BukkitTask expiry;
        BodyChunk chunk;

        Body(Piglin mob, Player player) {
            this.mob = mob;
            profile = player.getPlayerProfile();
            var inventory = player.getInventory();
            storage = inventory.getStorageContents();
            slot = inventory.getHeldItemSlot();
            storage[slot] = null;
            food = player.getFoodLevel();
            saturation = player.getSaturation();
            exhaustion = player.getExhaustion();
            level = player.getLevel();
            exp = player.getExp();
            totalExp = player.getTotalExperience();
        }

        int droppedExp() {
            return droppedExperience(level);
        }
    }

    private record BodyChunk(World world, int x, int z) {
        static BodyChunk at(Location location) {
            return new BodyChunk(
                    location.getWorld(), location.getBlockX() >> 4, location.getBlockZ() >> 4);
        }
    }

    private final SessionServices services;
    private final UhcSettings settings;
    private final boolean teams;
    private final UhcItems items;

    /** Squad members are consecutive so their initial and deathmatch positions are adjacent. */
    private final Map<UUID, Fighter> roster = new LinkedHashMap<>();

    private final Map<UUID, Fighter> bodyOwners = new HashMap<>();
    private final Map<BodyChunk, Integer> bodyTickets = new HashMap<>();
    private final List<BodyChunk> spawnTickets = new ArrayList<>();
    private final Set<UUID> observerChat = ConcurrentHashMap.newKeySet();
    private final ExtraEvents extraEvents = new ExtraEvents();
    private World survival;
    private World combatWorld;
    private World arena;
    private List<Location> arenaSpawns = List.of();
    private Location observerSpawn;
    private UhcZone zone;
    private UhcZone.Frame lastFrame;
    private BossBar bar;
    private BukkitTask borderTicker;
    private long arenaAt;
    private long startedAt;
    private boolean preparing = true;
    private boolean grace;
    private boolean finishScheduled;
    private Component result;

    UhcSession(SessionServices services, String mode, UhcSettings settings) {
        this.services = services;
        this.settings = settings;
        teams = "teams".equals(mode);
        items =
                new UhcItems(
                        settings,
                        new NamespacedKey(services.plugin(), "uhc_golden_head"),
                        services.plugin(),
                        this::playing);
    }

    @Override
    public void onStart() throws CommandFailure {
        List<List<Fighter>> squads = squads();
        String id = "uhc_" + UUID.randomUUID().toString().substring(0, 12);
        survival = services.worlds().create(id);
        combatWorld = survival;
        configureCombat(survival);
        survival.setViewDistance(Math.min(6, survival.getViewDistance()));
        survival.setSimulationDistance(Math.min(5, survival.getSimulationDistance()));
        grace = settings.graceSeconds() > 0;
        survival.setGameRule(GameRules.PVP, !grace);
        zone =
                UhcZone.plan(
                        settings.width(),
                        settings.graceSeconds(),
                        settings.limitSeconds(),
                        ThreadLocalRandom.current());
        applyFrame(zone.at(0));

        observerSpawn = buildObserverRoom(services.worlds().createVoid(id + "_watch"));
        if (settings.finalMode() == UhcSettings.FinalMode.ARENA) {
            arena = services.worlds().createVoid(id + "_arena");
            configureCombat(arena);
            arena.setGameRule(GameRules.SPAWN_MOBS, false);
            arenaSpawns = UhcArena.build(arena, Math.max(2, roster.size()));
            arena.getWorldBorder().setCenter(0, 0);
            arena.getWorldBorder().setSize(UhcArena.WIDTH);
            int minChunk = (-UhcArena.WIDTH / 2) >> 4;
            int maxChunk = (UhcArena.WIDTH / 2 - 1) >> 4;
            for (int x = minChunk; x <= maxChunk; x++) {
                for (int z = minChunk; z <= maxChunk; z++) arena.setChunkForceLoaded(x, z, true);
            }
            int combatSeconds = settings.limitSeconds() - settings.graceSeconds();
            arenaAt = settings.limitSeconds() - Math.max(1, combatSeconds / 4);
        }

        Bukkit.getPluginManager().registerEvents(extraEvents, services.plugin());
        for (Player player : services.participants().onlinePlayers()) {
            player.setGameMode(GameMode.SPECTATOR);
            if (!transfer(player, observerSpawn)) {
                throw new CommandFailure(I18n.tr("uhc.start.teleport_failed", player.getName()));
            }
        }
        bar =
                services.bossBars()
                        .create(
                                I18n.tr("uhc.announce.loading"),
                                BossBar.Color.GREEN,
                                BossBar.Overlay.PROGRESS);
        services.bossBars().showAll(bar);
        items.registerRecipe();
        Bukkit.getScheduler()
                .runTask(services.plugin(), () -> prepareSpawns(squads, new HashMap<>(), 0));
    }

    private void beginMatch(Map<UUID, Location> spawns) throws CommandFailure {
        preparing = false;
        startedAt = services.session().elapsedSeconds();
        var players = services.participants().onlinePlayers();
        if (players.isEmpty() || (!services.isTest() && players.size() < 2)) {
            services.session().endGame(EndReason.ALL_PLAYERS_LEFT);
            return;
        }
        survival.setSpawnLocation(spawns.get(players.getFirst().getUniqueId()));
        for (Fighter fighter : roster.values()) {
            Player player = Bukkit.getPlayer(fighter.id);
            if (player == null) {
                eliminate(fighter, "uhc.announce.eliminated");
                continue;
            }
            services.playerState().resetForRound(player, GameMode.SURVIVAL);
            player.setAbsorptionAmount(0);
            player.setLevel(0);
            player.setExp(0);
            player.setTotalExperience(0);
            player.setExhaustion(0);
            if (!transfer(player, spawns.get(fighter.id))) {
                throw new CommandFailure(
                        I18n.tr("uhc.start.teleport_failed", fighter.displayName()));
            }
        }
        releaseSpawnTickets();
        updateHud(0);
        borderTicker =
                Bukkit.getScheduler()
                        .runTaskTimer(
                                services.plugin(),
                                new Runnable() {
                                    private long ticks;

                                    @Override
                                    public void run() {
                                        ticks++;
                                        if (!grace && combatWorld == survival)
                                            applyFrame(zone.at(ticks / 20.0));
                                    }
                                },
                                1L,
                                1L);
        if (grace) announce("uhc.announce.preparation", TimeFormat.words(settings.graceSeconds()));
        else announce("uhc.announce.pvp");
        scheduleFinishCheck();
    }

    private List<List<Fighter>> squads() {
        List<List<Fighter>> squads = new ArrayList<>();
        Map<TeamColor, List<Fighter>> byColor = new LinkedHashMap<>();
        for (Participant participant : services.participants().all()) {
            Fighter fighter = new Fighter(participant, teams);
            if (fighter.team == null) squads.add(List.of(fighter));
            else byColor.computeIfAbsent(fighter.team, unused -> new ArrayList<>()).add(fighter);
        }
        squads.addAll(byColor.values());
        for (var squad : squads) for (Fighter fighter : squad) roster.put(fighter.id, fighter);
        return squads;
    }

    private static void configureCombat(World world) {
        world.setDifficulty(Difficulty.NORMAL);
        world.setGameRule(GameRules.NATURAL_HEALTH_REGENERATION, false);
        world.setGameRule(GameRules.PVP, true);
        world.setGameRule(GameRules.KEEP_INVENTORY, false);
        world.setGameRule(GameRules.IMMEDIATE_RESPAWN, true);
        world.getWorldBorder().setDamageBuffer(0);
        world.getWorldBorder().setWarningDistance(8);
    }

    private static Location buildObserverRoom(World world) {
        world.setGameRule(GameRules.SPAWN_MOBS, false);
        for (int x = 5; x <= 11; x++) {
            for (int z = 5; z <= 11; z++) {
                for (int y = 80; y <= 84; y++) {
                    if (y == 80 || y == 84 || x == 5 || x == 11 || z == 5 || z == 11) {
                        world.getBlockAt(x, y, z).setType(Material.OBSIDIAN, false);
                    }
                }
            }
        }
        world.getBlockAt(8, 84, 8).setType(Material.SEA_LANTERN, false);
        world.setChunkForceLoaded(0, 0, true);
        return new Location(world, 8.5, 81, 8.5);
    }

    private void prepareSpawns(List<List<Fighter>> squads, Map<UUID, Location> spawns, int index) {
        if (!services.session().isRunning()) return;
        if (index == squads.size()) {
            try {
                beginMatch(spawns);
            } catch (CommandFailure failure) {
                services.messages().broadcast(failure.text());
                services.session().endGame(EndReason.ABORTED);
            } catch (RuntimeException failure) {
                abortSpawnPreparation(failure);
            }
            return;
        }
        int columns = (int) Math.ceil(Math.sqrt(squads.size()));
        int rows = (squads.size() + columns - 1) / columns;
        double cellWidth = (double) settings.width() / columns;
        double cellDepth = (double) settings.width() / rows;
        int cx =
                ((int) Math.floor((index % columns + 0.5) * cellWidth - settings.width() / 2.0))
                        >> 4;
        int cz =
                ((int) Math.floor((index / columns + 0.5) * cellDepth - settings.width() / 2.0))
                        >> 4;
        // Bound world generation to one spawn chunk per squad, with at most one request in flight.
        // Paper completes chunk futures on the server thread.
        survival.getChunkAtAsync(cx, cz, true)
                .whenComplete(
                        (chunk, failure) -> {
                            if (!services.session().isRunning()) return;
                            if (failure != null) {
                                abortSpawnPreparation(failure);
                                return;
                            }
                            try {
                                chunk.addPluginChunkTicket(services.plugin());
                                spawnTickets.add(new BodyChunk(survival, cx, cz));
                                List<Fighter> squad = squads.get(index);
                                List<Location> positions =
                                        squadSpawns(cx * 16 + 8, cz * 16 + 8, squad.size());
                                for (int slot = 0; slot < squad.size(); slot++) {
                                    spawns.put(squad.get(slot).id, positions.get(slot));
                                }
                                Bukkit.getScheduler()
                                        .runTask(
                                                services.plugin(),
                                                () -> prepareSpawns(squads, spawns, index + 1));
                            } catch (RuntimeException spawnFailure) {
                                abortSpawnPreparation(spawnFailure);
                            }
                        });
    }

    private void abortSpawnPreparation(Throwable failure) {
        announce("uhc.start.generation_failed");
        services.plugin()
                .getLogger()
                .log(java.util.logging.Level.WARNING, "UHC spawn generation failed", failure);
        services.session().endGame(EndReason.ABORTED);
    }

    private void releaseSpawnTickets() {
        for (BodyChunk chunk : spawnTickets) {
            chunk.world.removePluginChunkTicket(chunk.x, chunk.z, services.plugin());
        }
        spawnTickets.clear();
    }

    private List<Location> squadSpawns(int x, int z, int count) {
        var random = ThreadLocalRandom.current();
        List<Location> locations = new ArrayList<>(count);
        for (int attempt = 0; attempt < 4; attempt++) {
            int ax = attempt == 0 ? x : x + random.nextInt(-1, 2);
            int az = attempt == 0 ? z : z + random.nextInt(-1, 2);
            Location center = surface(ax, az);
            if (center == null) continue;
            locations.clear();
            locations.add(center);
            for (int ring = 2; ring <= 6 && locations.size() < count; ring += 2) {
                for (int dx = -ring; dx <= ring && locations.size() < count; dx += 2) {
                    for (int dz = -ring; dz <= ring && locations.size() < count; dz += 2) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
                        Location candidate = surface(ax + dx, az + dz);
                        if (candidate != null && Math.abs(candidate.getY() - center.getY()) <= 4) {
                            locations.add(candidate);
                        }
                    }
                }
            }
            if (locations.size() == count) return locations;
        }
        // An ocean cell can have no dry ground. Give that squad a safe, separated surface island.
        return islandSpawns(x, z, count);
    }

    private Location surface(int x, int z) {
        Block floor = survival.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        if (!floor.getType().isOccluding()
                || floor.getType() == Material.MAGMA_BLOCK
                || floor.getY() + 2 >= survival.getMaxHeight()) return null;
        if (!safeAir(survival.getBlockAt(x, floor.getY() + 1, z))
                || !safeAir(survival.getBlockAt(x, floor.getY() + 2, z))) return null;
        return new Location(survival, x + 0.5, floor.getY() + 1, z + 0.5);
    }

    private static boolean safeAir(Block block) {
        return block.isPassable() && !block.isLiquid() && block.getType() != Material.POWDER_SNOW;
    }

    private List<Location> islandSpawns(int x, int z, int count) {
        int span = 2 * (int) Math.ceil(Math.sqrt(count)) + 1;
        int minX = x - span / 2;
        int minZ = z - span / 2;
        int y = survival.getSeaLevel();
        for (int dx = 0; dx < span; dx++) {
            for (int dz = 0; dz < span; dz++) {
                y = Math.max(y, survival.getHighestBlockYAt(minX + dx, minZ + dz));
            }
        }
        y = Math.min(y + 1, survival.getMaxHeight() - 3);
        for (int dx = 0; dx < span; dx++) {
            for (int dz = 0; dz < span; dz++) {
                survival.getBlockAt(minX + dx, y, minZ + dz).setType(Material.GRASS_BLOCK, false);
                survival.getBlockAt(minX + dx, y + 1, minZ + dz).setType(Material.AIR, false);
                survival.getBlockAt(minX + dx, y + 2, minZ + dz).setType(Material.AIR, false);
            }
        }
        List<Location> spawns = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int columns = span / 2;
            spawns.add(
                    new Location(
                            survival,
                            minX + 1.5 + 2 * (i % columns),
                            y + 1,
                            minZ + 1.5 + 2 * (i / columns)));
        }
        return spawns;
    }

    @Override
    public void onSecondTick(long seconds) {
        if (preparing) return;
        seconds -= startedAt;
        if (grace && seconds >= settings.graceSeconds()) {
            grace = false;
            survival.setGameRule(GameRules.PVP, true);
            announce("uhc.announce.pvp");
            services.messages()
                    .playSound(
                            services.session().audiencePlayers(),
                            Sound.ENTITY_EXPERIENCE_ORB_PICKUP,
                            1.0f,
                            1.0f);
        }
        if (arena != null && combatWorld == survival && seconds >= arenaAt) enterArena();
        for (Fighter fighter : roster.values()) {
            Body body = fighter.body;
            if (body == null) continue;
            if (!body.mob.isValid()) {
                expireBody(fighter);
            } else {
                Location location = body.mob.getLocation();
                trackBodyChunk(body, location);
                WorldBorder border = location.getWorld().getWorldBorder();
                Location center = border.getCenter();
                double outside =
                        Math.max(
                                        Math.abs(location.getX() - center.getX()),
                                        Math.abs(location.getZ() - center.getZ()))
                                - border.getSize() / 2;
                // Vanilla applies world-border damage only to real players.
                if (outside > 0)
                    body.mob.damage(
                            Math.max(1, Math.floor(outside * border.getDamageAmount())),
                            DamageSource.builder(DamageType.OUTSIDE_BORDER).build());
            }
        }
        updateHud(seconds);
        if (seconds >= settings.limitSeconds()) scheduleFinishCheck();
    }

    private void applyFrame(UhcZone.Frame frame) {
        if (frame.equals(lastFrame)) return;
        WorldBorder border = survival.getWorldBorder();
        border.setCenter(frame.x(), frame.z());
        border.setSize(frame.width());
        boolean reachedOne = lastFrame != null && lastFrame.width() > 1 && frame.width() == 1;
        lastFrame = frame;
        if (reachedOne) announce("uhc.announce.one_block");
    }

    private void enterArena() {
        combatWorld = arena;
        borderTicker.cancel();
        borderTicker = null;
        int alive = aliveCount();
        int index = 0;
        for (Fighter fighter : roster.values()) {
            if (!fighter.alive) continue;
            Location destination = arenaSpawns.get(index++ * arenaSpawns.size() / alive);
            if (fighter.body != null) {
                Body body = fighter.body;
                if (transfer(body.mob, destination)) trackBodyChunk(body, destination);
                else expireBody(fighter);
            } else {
                Player player = Bukkit.getPlayer(fighter.id);
                if (player != null && !transfer(player, destination)) {
                    dropPlayerLoot(player);
                    eliminate(fighter, "uhc.announce.eliminated");
                    observe(player);
                }
            }
        }
        announce("uhc.announce.arena");
        services.messages()
                .playSound(
                        services.session().audiencePlayers(),
                        Sound.BLOCK_NOTE_BLOCK_PLING,
                        1.0f,
                        0.7f);
    }

    private static boolean transfer(Entity entity, Location destination) {
        entity.leaveVehicle();
        if (!entity.teleport(destination)) return false;
        entity.setFallDistance(0);
        return true;
    }

    private int aliveCount() {
        int count = 0;
        for (Fighter fighter : roster.values()) if (fighter.alive) count++;
        return count;
    }

    private void updateHud(long seconds) {
        String key;
        long until;
        long duration;
        int width;
        if (grace) {
            key = "uhc.hud.preparation";
            until = duration = settings.graceSeconds();
            width = settings.width();
            bar.color(BossBar.Color.GREEN);
        } else if (combatWorld == arena) {
            key = "uhc.hud.arena";
            until = settings.limitSeconds();
            duration = until - arenaAt;
            width = UhcArena.WIDTH;
            bar.color(BossBar.Color.RED);
        } else {
            key = "uhc.hud.survival";
            until = arena == null ? settings.limitSeconds() : arenaAt;
            duration = until - settings.graceSeconds();
            width = (int) Math.ceil(lastFrame.width());
            bar.color(BossBar.Color.YELLOW);
        }
        long remaining = Math.max(0, until - seconds);
        bar.name(I18n.tr(key, TimeFormat.clock(remaining), aliveCount(), width));
        bar.progress(Math.clamp((float) remaining / duration, 0, 1));
    }

    private void announce(String key, Object... args) {
        services.messages().broadcast(I18n.tr(key, args));
    }

    private boolean ownsCombat(World world) {
        return world != null && (world.equals(survival) || world.equals(arena));
    }

    private boolean playing(Player player) {
        Fighter fighter = roster.get(player.getUniqueId());
        return services.session().isRunning()
                && !preparing
                && fighter != null
                && fighter.alive
                && fighter.body == null
                && combatWorld.equals(player.getWorld())
                && player.getGameMode() == GameMode.SURVIVAL;
    }

    @Override
    public boolean isInGame(Player player) {
        Fighter fighter = roster.get(player.getUniqueId());
        return fighter != null && fighter.alive;
    }

    @Override
    public boolean arePlayersFriendly(Player a, Player b) {
        Fighter first = roster.get(a.getUniqueId());
        Fighter second = roster.get(b.getUniqueId());
        return first != null && second != null && sameSquad(first, second);
    }

    private static boolean sameSquad(Fighter a, Fighter b) {
        return a == b || a.team != null && a.team == b.team;
    }

    @Override
    public boolean allowPortals() {
        return false;
    }

    @Override
    public Location spectatorLocation(Player viewer) {
        return observerSpawn.clone();
    }

    private boolean observing(Player player) {
        if (services.session().isSpectator(player)) return true;
        Fighter fighter = roster.get(player.getUniqueId());
        return fighter != null && (preparing || !fighter.alive);
    }

    private void observe(Player player) {
        player.setGameMode(GameMode.SPECTATOR);
        player.setSpectatorTarget(null);
        if (!player.getLocation().equals(observerSpawn)) transfer(player, observerSpawn);
        observerChat.add(player.getUniqueId());
    }

    @Override
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (services.session().isRunning()
                && observing(player)
                && player.getSpectatorTarget() == null) {
            Location from = event.getFrom();
            Location to = event.getTo();
            if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) {
                event.setTo(from);
            }
        }
    }

    @Override
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        if (!services.session().isRunning() || observerSpawn == null) return;
        if (observing(event.getPlayer())) {
            Location to = event.getTo();
            if (!observerSpawn.equals(to) && (preparing || !combatWorld.equals(to.getWorld()))) {
                event.setCancelled(true);
            }
        }
        if (ownsCombat(event.getFrom().getWorld())) {
            switch (event.getCause()) {
                case NETHER_PORTAL, END_PORTAL, END_GATEWAY -> event.setCancelled(true);
                default -> {}
            }
        }
    }

    @Override
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        if (services.session().isRunning() && observing(event.getPlayer())) {
            event.setRespawnLocation(observerSpawn);
        }
    }

    @Override
    public void onPlayerPostRespawn(PlayerPostRespawnEvent event) {
        if (services.session().isRunning() && observing(event.getPlayer()))
            observe(event.getPlayer());
    }

    @Override
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (!ownsCombat(player.getWorld()) || !services.session().isRunning()) return;
        Fighter fighter = roster.get(player.getUniqueId());
        if (fighter == null || !fighter.alive || fighter.body != null) return;
        event.deathMessage(null);
        event.setKeepInventory(false);
        event.setKeepLevel(false);
        items.onPlayerDeath(event, enemyKill(fighter, event));
        eliminate(fighter, "uhc.announce.eliminated");
    }

    @Override
    public void onEntityDeath(EntityDeathEvent event) {
        if (!ownsCombat(event.getEntity().getWorld()) || !services.session().isRunning()) return;
        Fighter fighter = bodyOwners.get(event.getEntity().getUniqueId());
        if (fighter == null) {
            if (!(event instanceof PlayerDeathEvent)) items.onEntityDeath(event);
            return;
        }
        Body body = detachBody(fighter);
        // Native guaranteed equipment drops include the proxy's current armor and hands.
        for (ItemStack stack : body.storage) if (droppable(stack)) event.getDrops().add(stack);
        if (enemyKill(fighter, event)) event.getDrops().add(items.playerHead(body.profile));
        event.setDroppedExp(body.droppedExp());
        eliminate(fighter, "uhc.announce.eliminated");
    }

    private boolean enemyKill(Fighter victim, EntityDeathEvent event) {
        if (grace) return false;
        Fighter attacker = fighterSource(event.getDamageSource().getCausingEntity());
        if (attacker == null) attacker = fighterSource(event.getEntity().getKiller());
        return attacker != null && !sameSquad(attacker, victim);
    }

    @Override
    public void onParticipantQuit(Player player) {
        if (!services.session().isRunning()
                || Bukkit.isStopping()
                || player.isDead()
                || !playing(player)) return;
        Fighter fighter = roster.get(player.getUniqueId());
        player.closeInventory();
        Piglin mob =
                player.getWorld()
                        .spawn(
                                player.getLocation(),
                                Piglin.class,
                                proxy -> {
                                    proxy.setAdult();
                                    proxy.setImmuneToZombification(true);
                                    proxy.setAware(false);
                                    proxy.setSilent(true);
                                    proxy.setCanPickupItems(false);
                                    proxy.setRemoveWhenFarAway(false);
                                    proxy.customName(fighter.displayName());
                                    proxy.setCustomNameVisible(true);
                                    proxy.setLootTable(
                                            Bukkit.getLootTable(NamespacedKey.minecraft("empty")));
                                    var equipment = proxy.getEquipment();
                                    equipment.clear();
                                    var inventory = player.getInventory();
                                    equipment.setArmorContents(inventory.getArmorContents());
                                    equipment.setItemInMainHand(inventory.getItemInMainHand());
                                    equipment.setItemInOffHand(inventory.getItemInOffHand());
                                    for (EquipmentSlot slot : BODY_EQUIPMENT)
                                        equipment.setDropChance(slot, 2.0f);
                                    proxy.getAttribute(Attribute.MAX_HEALTH)
                                            .setBaseValue(
                                                    player.getAttribute(Attribute.MAX_HEALTH)
                                                            .getBaseValue());
                                    proxy.addPotionEffects(player.getActivePotionEffects());
                                    proxy.setHealth(
                                            Math.min(
                                                    player.getHealth(),
                                                    proxy.getAttribute(Attribute.MAX_HEALTH)
                                                            .getValue()));
                                    proxy.setAbsorptionAmount(player.getAbsorptionAmount());
                                    proxy.setFireTicks(player.getFireTicks());
                                    proxy.setFreezeTicks(player.getFreezeTicks());
                                    proxy.setRemainingAir(player.getRemainingAir());
                                    proxy.setVelocity(player.getVelocity());
                                    proxy.setFallDistance(player.getFallDistance());
                                });
        if (!mob.isValid()) {
            dropPlayerLoot(player);
            eliminate(fighter, "uhc.announce.eliminated");
            return;
        }
        Body body = new Body(mob, player);
        fighter.body = body;
        bodyOwners.put(mob.getUniqueId(), fighter);
        trackBodyChunk(body, mob.getLocation());
        body.expiry =
                Bukkit.getScheduler()
                        .runTaskLater(
                                services.plugin(), () -> expireBody(fighter), BODY_SECONDS * 20L);
        clearRoundLoot(player);
        announce("uhc.announce.body", fighter.displayName(), TimeFormat.words(BODY_SECONDS));
    }

    @Override
    public void onParticipantRejoin(Player player) {
        if (!services.session().isRunning()) return;
        Fighter fighter = roster.get(player.getUniqueId());
        if (fighter != null && (preparing || fighter.body != null || !fighter.alive)) {
            player.setGameMode(GameMode.SPECTATOR);
            // Login teleports can be overwritten by Paper's join handling on the same tick.
            Bukkit.getScheduler().runTask(services.plugin(), () -> resume(player));
        }
    }

    private void resume(Player player) {
        if (!services.session().isRunning() || !player.isOnline()) return;
        Fighter fighter = roster.get(player.getUniqueId());
        if (fighter == null || !services.session().isParticipant(player)) return;
        if (player.isDead()) player.spigot().respawn();
        Body body = fighter.body;
        if (body != null && !body.mob.isValid()) {
            expireBody(fighter);
            body = null;
        }
        if (preparing || !fighter.alive) {
            observe(player);
        } else if (body != null && transfer(player, body.mob.getLocation())) {
            detachBody(fighter);
            var mob = body.mob;
            var gear = mob.getEquipment();
            var inventory = player.getInventory();
            body.storage[body.slot] = gear.getItemInMainHand();
            inventory.setStorageContents(body.storage);
            inventory.setHeldItemSlot(body.slot);
            inventory.setArmorContents(gear.getArmorContents());
            inventory.setItemInOffHand(gear.getItemInOffHand());
            player.setGameMode(GameMode.SURVIVAL);
            player.getActivePotionEffects()
                    .forEach(effect -> player.removePotionEffect(effect.getType()));
            player.addPotionEffects(mob.getActivePotionEffects());
            player.setHealth(
                    Math.min(
                            mob.getHealth(), player.getAttribute(Attribute.MAX_HEALTH).getValue()));
            player.setAbsorptionAmount(mob.getAbsorptionAmount());
            player.setFireTicks(mob.getFireTicks());
            player.setFreezeTicks(mob.getFreezeTicks());
            player.setRemainingAir(mob.getRemainingAir());
            player.setVelocity(mob.getVelocity());
            player.setFallDistance(mob.getFallDistance());
            player.setFoodLevel(body.food);
            player.setSaturation(body.saturation);
            player.setExhaustion(body.exhaustion);
            player.setLevel(body.level);
            player.setExp(body.exp);
            player.setTotalExperience(body.totalExp);
            mob.remove();
            announce("uhc.announce.rejoined", fighter.displayName());
        } else if (body != null) {
            expireBody(fighter);
            observe(player);
        }
        services.bossBars().sync(player);
    }

    @Override
    public void onParticipantLeave(Player player) {
        observerChat.remove(player.getUniqueId());
        Fighter fighter = roster.get(player.getUniqueId());
        if (!services.session().isRunning() || fighter == null || !fighter.alive) return;
        if (fighter.body != null) {
            expireBody(fighter);
        } else {
            if (!player.isDead() && ownsCombat(player.getWorld())) dropPlayerLoot(player);
            eliminate(fighter, "uhc.announce.eliminated");
        }
    }

    private static void dropPlayerLoot(Player player) {
        player.closeInventory();
        Location where = player.getLocation();
        for (ItemStack stack : player.getInventory().getContents()) drop(where, stack);
        dropExp(where, droppedExperience(player.getLevel()));
        clearRoundLoot(player);
    }

    private static void clearRoundLoot(Player player) {
        var inventory = player.getInventory();
        inventory.clear();
        inventory.setArmorContents(null);
        inventory.setItemInOffHand(null);
        player.setLevel(0);
        player.setExp(0);
        player.setTotalExperience(0);
    }

    private void expireBody(Fighter fighter) {
        Body body = detachBody(fighter);
        Location where = body.mob.getLocation();
        for (ItemStack stack : body.storage) drop(where, stack);
        var equipment = body.mob.getEquipment();
        for (EquipmentSlot slot : BODY_EQUIPMENT) drop(where, equipment.getItem(slot));
        dropExp(where, body.droppedExp());
        body.mob.remove();
        eliminate(fighter, "uhc.announce.body_expired");
    }

    private static boolean droppable(ItemStack stack) {
        return stack != null
                && !stack.isEmpty()
                && !stack.containsEnchantment(Enchantment.VANISHING_CURSE);
    }

    private static void drop(Location where, ItemStack stack) {
        if (droppable(stack)) where.getWorld().dropItemNaturally(where, stack);
    }

    private static int droppedExperience(int level) {
        return Math.min(level * 7, 100);
    }

    private static void dropExp(Location where, int exp) {
        if (exp > 0)
            where.getWorld().spawn(where, ExperienceOrb.class, orb -> orb.setExperience(exp));
    }

    private void trackBodyChunk(Body body, Location location) {
        BodyChunk next = BodyChunk.at(location);
        if (next.equals(body.chunk)) return;
        if (body.chunk != null) releaseTicket(body.chunk);
        if (bodyTickets.merge(next, 1, Integer::sum) == 1) {
            next.world.addPluginChunkTicket(next.x, next.z, services.plugin());
        }
        body.chunk = next;
    }

    private void releaseTicket(BodyChunk chunk) {
        if (bodyTickets.computeIfPresent(chunk, (key, count) -> count == 1 ? null : count - 1)
                == null) {
            chunk.world.removePluginChunkTicket(chunk.x, chunk.z, services.plugin());
        }
    }

    private Body detachBody(Fighter fighter) {
        Body body = fighter.body;
        fighter.body = null;
        bodyOwners.remove(body.mob.getUniqueId());
        body.expiry.cancel();
        releaseTicket(body.chunk);
        return body;
    }

    private void eliminate(Fighter fighter, String key) {
        if (!fighter.alive) return;
        fighter.alive = false;
        announce(key, fighter.displayName());
        scheduleFinishCheck();
    }

    private void scheduleFinishCheck() {
        if (finishScheduled) return;
        finishScheduled = true;
        Bukkit.getScheduler()
                .runTask(
                        services.plugin(),
                        () -> {
                            finishScheduled = false;
                            if (!services.session().isRunning()) return;
                            // Resolve at the next tick so deaths during the same tick cannot award
                            // an early win.
                            Fighter standing = null;
                            boolean contested = false;
                            for (Fighter fighter : roster.values()) {
                                if (!fighter.alive) continue;
                                if (standing == null) standing = fighter;
                                else if (!sameSquad(standing, fighter)) {
                                    contested = true;
                                    break;
                                }
                            }
                            boolean timedOut =
                                    !preparing
                                            && services.session().elapsedSeconds() - startedAt
                                                    >= settings.limitSeconds();
                            if (standing == null || timedOut && contested) {
                                result = I18n.tr("uhc.result.draw").color(NamedTextColor.YELLOW);
                                services.session().finishGame(null);
                            } else if (!contested && (timedOut || !services.isTest())) {
                                result =
                                        standing.team == null
                                                ? I18n.tr(
                                                                "uhc.result.winner",
                                                                standing.displayName())
                                                        .color(NamedTextColor.GREEN)
                                                : I18n.tr(
                                                                "uhc.result.team",
                                                                standing.team
                                                                        .displayNameComponent())
                                                        .color(NamedTextColor.GREEN);
                                services.session().finishGame(standing.id);
                            }
                        });
    }

    @Override
    public void onEnd(EndReason reason) {
        releaseSpawnTickets();
        items.unregisterRecipe();
        HandlerList.unregisterAll(extraEvents);
        observerChat.clear();
        if (borderTicker != null) borderTicker.cancel();
        for (Fighter fighter : roster.values()) {
            if (fighter.body != null) detachBody(fighter).mob.remove();
        }
    }

    @Override
    public Component globalResult() {
        return result == null ? null : services.messages().prefixed(result);
    }

    @Override
    public List<Component> summary() {
        return result == null ? List.of() : List.of(result);
    }

    @Override
    public void onPrePlayerAttackEntity(PrePlayerAttackEntityEvent event) {
        if (blockedAttack(roster.get(event.getPlayer().getUniqueId()), event.getAttacked())) {
            event.setCancelled(true);
        }
    }

    @Override
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        var source = event.getDamageSource();
        Fighter attacker = fighterSource(source.getCausingEntity());
        if (attacker == null) attacker = fighterSource(event.getDamager());
        if (blockedAttack(attacker, event.getEntity())) event.setCancelled(true);
    }

    private boolean blockedAttack(Fighter attacker, Entity target) {
        if (attacker == null || !services.session().isRunning() || !ownsCombat(target.getWorld()))
            return false;
        Fighter victim =
                target instanceof Player
                        ? roster.get(target.getUniqueId())
                        : bodyOwners.get(target.getUniqueId());
        return victim != null && attacker != victim && (grace || sameSquad(attacker, victim));
    }

    private Fighter fighterSource(Entity source) {
        if (source == null) return null;
        if (source instanceof Player) return roster.get(source.getUniqueId());
        if (source instanceof Projectile projectile
                && projectile.getShooter() instanceof Entity shooter) {
            return fighterSource(shooter);
        }
        if (source instanceof TNTPrimed tnt) return fighterSource(tnt.getSource());
        if (source instanceof Tameable pet) return roster.get(pet.getOwnerUniqueId());
        return bodyOwners.get(source.getUniqueId());
    }

    @Override
    public void onEntityRegainHealth(EntityRegainHealthEvent event) {
        if (ownsCombat(event.getEntity().getWorld())
                && (event.getRegainReason() == EntityRegainHealthEvent.RegainReason.SATIATED
                        || event.getRegainReason() == EntityRegainHealthEvent.RegainReason.REGEN)) {
            event.setCancelled(true);
        }
    }

    @Override
    public void onPotionSplash(PotionSplashEvent event) {
        if (!(event.getPotion().getShooter() instanceof Entity source)) return;
        Fighter attacker = fighterSource(source);
        if (attacker == null
                || event.getPotion().getEffects().stream().noneMatch(UhcSession::harmful)) return;
        for (var target : event.getAffectedEntities()) {
            if (blockedAttack(attacker, target)) event.setIntensity(target, 0);
        }
    }

    @Override
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
        if (!ownsCombat(event.getRightClicked().getWorld())) return;
        if (bodyOwners.containsKey(event.getRightClicked().getUniqueId())) event.setCancelled(true);
        if (playing(event.getPlayer()) && event.getRightClicked() instanceof AbstractVillager) {
            event.setCancelled(true);
            tradeDenied(event.getPlayer());
        }
    }

    @Override
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        Location inventory = event.getInventory().getLocation();
        if (observing(player) && inventory != null && ownsCombat(inventory.getWorld())) {
            event.setCancelled(true);
        } else if (playing(player) && event.getInventory() instanceof MerchantInventory) {
            event.setCancelled(true);
            tradeDenied(player);
        }
    }

    private static boolean harmful(PotionEffect effect) {
        return effect.getType().getCategory() == PotionEffectTypeCategory.HARMFUL;
    }

    private void tradeDenied(Player player) {
        player.sendActionBar(I18n.tr("uhc.rule.no_trading").color(NamedTextColor.RED));
    }

    @Override
    public void onBlockBreak(BlockBreakEvent event) {
        if (event.getBlock().getWorld().equals(arena) && playing(event.getPlayer()))
            event.setCancelled(true);
    }

    @Override
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!playing(event.getPlayer())) return;
        if (event.getBlock().getWorld().equals(arena)) event.setCancelled(true);
        else items.onBlockPlace(event);
    }

    @Override
    public void onBlockDrops(BlockDropItemEvent event) {
        if (playing(event.getPlayer())) items.onBlockDrops(event);
    }

    @Override
    public void onBlockExplode(BlockExplodeEvent event) {
        if (event.getBlock().getWorld().equals(arena)) event.blockList().clear();
    }

    @Override
    public void onEntityExplode(EntityExplodeEvent event) {
        if (event.getLocation().getWorld().equals(arena)) event.blockList().clear();
    }

    @Override
    public void onLootGenerate(LootGenerateEvent event) {
        if (ownsCombat(event.getWorld())) items.onLootGenerate(event);
    }

    @Override
    public void onPickupItem(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && playing(player)) items.onPickup(event);
    }

    @Override
    public void onPlayerItemConsume(PlayerItemConsumeEvent event) {
        if (playing(event.getPlayer())) items.onConsume(event);
    }

    private final class ExtraEvents implements Listener {
        @EventHandler(priority = EventPriority.HIGHEST)
        public void onPrepareCraft(PrepareItemCraftEvent event) {
            if (items.isGoldenHeadRecipe(event.getRecipe())
                    && (!(event.getView().getPlayer() instanceof Player player)
                            || !items.mayCraft(player, event.getInventory().getMatrix()))) {
                event.getInventory().setResult(null);
            }
        }

        @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
        public void onCraft(CraftItemEvent event) {
            if (items.isGoldenHeadRecipe(event.getRecipe())
                    && (!(event.getWhoClicked() instanceof Player player)
                            || !items.mayCraft(player, event.getInventory().getMatrix()))) {
                event.setCancelled(true);
            }
        }

        @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
        public void onCrafter(CrafterCraftEvent event) {
            if (items.isGoldenHeadRecipe(event.getRecipe())) event.setCancelled(true);
        }

        @EventHandler(ignoreCancelled = true)
        public void onStartSpectating(PlayerStartSpectatingEntityEvent event) {
            if (observing(event.getPlayer())
                    && (!(event.getNewSpectatorTarget() instanceof Player target)
                            || !playing(target))) {
                event.setCancelled(true);
            }
        }

        @EventHandler
        public void onChangeWorld(PlayerChangedWorldEvent event) {
            Player player = event.getPlayer();
            if (observing(player) && services.session().owns(player.getWorld())) {
                observerChat.add(player.getUniqueId());
            } else {
                observerChat.remove(player.getUniqueId());
            }
        }

        @EventHandler
        public void onQuit(PlayerQuitEvent event) {
            observerChat.remove(event.getPlayer().getUniqueId());
        }

        @EventHandler(ignoreCancelled = true)
        public void onChat(AsyncChatEvent event) {
            if (observerChat.contains(event.getPlayer().getUniqueId())) {
                event.setCancelled(true);
                event.getPlayer()
                        .sendMessage(I18n.tr("uhc.rule.observer_chat").color(NamedTextColor.GRAY));
            }
        }

        @EventHandler(ignoreCancelled = true)
        public void onFishing(PlayerFishEvent event) {
            if (event.getCaught() != null
                    && blockedAttack(
                            roster.get(event.getPlayer().getUniqueId()), event.getCaught())) {
                event.setCancelled(true);
            }
        }

        @EventHandler(ignoreCancelled = true)
        public void onCombust(EntityCombustByEntityEvent event) {
            if (blockedAttack(fighterSource(event.getCombuster()), event.getEntity()))
                event.setCancelled(true);
        }

        @EventHandler(ignoreCancelled = true)
        public void onLingering(AreaEffectCloudApplyEvent event) {
            var cloud = event.getEntity();
            if (!ownsCombat(cloud.getWorld())) return;
            Fighter attacker =
                    cloud.getSource() instanceof Entity source
                            ? fighterSource(source)
                            : roster.get(cloud.getOwnerUniqueId());
            var potion = cloud.getBasePotionType();
            if (attacker != null
                    && (cloud.getCustomEffects().stream().anyMatch(UhcSession::harmful)
                            || potion != null
                                    && potion.getPotionEffects().stream()
                                            .anyMatch(UhcSession::harmful))) {
                event.getAffectedEntities().removeIf(target -> blockedAttack(attacker, target));
            }
        }

        @EventHandler(ignoreCancelled = true)
        public void onPortalCreate(PortalCreateEvent event) {
            if (ownsCombat(event.getWorld())) event.setCancelled(true);
        }

        @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
        public void onBucket(PlayerBucketEmptyEvent event) {
            if (event.getBlock().getWorld().equals(arena) && playing(event.getPlayer()))
                event.setCancelled(true);
        }
    }
}
