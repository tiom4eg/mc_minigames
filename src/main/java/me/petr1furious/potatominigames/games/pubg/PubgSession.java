package me.petr1furious.potatominigames.games.pubg;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;

import me.petr1furious.potatominigames.core.command.CommandFailure;
import me.petr1furious.potatominigames.core.game.EndReason;
import me.petr1furious.potatominigames.core.game.GameSession;
import me.petr1furious.potatominigames.core.game.SessionServices;
import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.ShulkerBox;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

final class PubgSession implements GameSession {
    private final PubgConfig config;
    private static final List<String> BEARINGS = List.of("↑", "↗", "→", "↘", "↓", "↙", "←", "↖");
    private boolean compact;
    private int finalSeconds;
    private static final int FINAL_WIDTH = 8;
    private final SessionServices services;
    private final PubgEquipment equipment;
    private final Set<UUID> alive = new HashSet<>();
    private final Set<UUID> parachuting = new HashSet<>();
    private final Set<UUID> sawLootGuide = new HashSet<>();
    private final Map<UUID, Integer> kills = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final Random random = new Random();
    private int flightTicks;
    private int lootTicks;
    private int shrinkTicks;
    private World world;
    private PubgArena.Builder builder;
    private PubgArena arena;
    private PubgPlane plane;
    private Location finalCenter;
    private Location supply;
    private BukkitTask clock;
    private int tick;
    private boolean closed;
    private Component result;

    PubgSession(SessionServices services, PubgConfig config) {
        this.services = services;
        this.equipment = new PubgEquipment(services.plugin());
        this.config = config;
    }

    @Override
    public void onStart() throws CommandFailure {
        List<Player> players = services.participants().onlinePlayers();
        if (players.size() < (services.isTest() ? 1 : 2) || players.size() > 16)
            throw new CommandFailure(I18n.tr("pubg.roster"));
        compact = players.size() <= 4;
        flightTicks = (compact ? config.compactDropSeconds : config.dropSeconds).get() * 20;
        lootTicks = (compact ? config.compactLootSeconds : config.lootSeconds).get() * 20;
        shrinkTicks = (compact ? config.compactShrinkSeconds : config.shrinkSeconds).get() * 20;
        finalSeconds = compact ? 12 : 20;
        world = services.worlds().createVoid("pubg");
        services.arena().applyStandardGameRules(world);
        world.setDifficulty(Difficulty.NORMAL);
        world.setTime(3000);
        world.setStorm(false);
        world.setViewDistance(compact ? 5 : 7);
        world.setGameRule(GameRules.PVP, true);
        world.setGameRule(GameRules.ADVANCE_TIME, false);
        world.setGameRule(GameRules.ADVANCE_WEATHER, false);
        world.setGameRule(GameRules.LOCATOR_BAR, false);
        world.setGameRule(GameRules.KEEP_INVENTORY, false);
        world.setGameRule(GameRules.IMMEDIATE_RESPAWN, true);
        world.setGameRule(GameRules.NATURAL_HEALTH_REGENERATION, false);
        world.setGameRule(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, 0);
        builder = new PubgArena.Builder(world, world.getSeed(), compact);
        for (Player p : players) {
            alive.add(p.getUniqueId());
            names.put(p.getUniqueId(), p.getName());
            services.playerState().resetForRound(p, GameMode.SPECTATOR);
            if (!p.teleport(spectatorLocation(p)))
                throw new CommandFailure(I18n.tr("pubg.transport_failed"));
        }
        services.sidebar().setHiddenNonCollidingPlayers(names.values());
        services.messages().broadcast(I18n.tr("pubg.preparing"));
        clock =
                Bukkit.getScheduler()
                        .runTaskTimer(
                                services.plugin(),
                                () -> {
                                    try {
                                        advance();
                                    } catch (RuntimeException e) {
                                        services.plugin()
                                                .getLogger()
                                                .log(Level.SEVERE, "PUBG tick failed", e);
                                        services.session().endGame(EndReason.ABORTED);
                                    }
                                },
                                1L,
                                1L);
    }

    private void beginFlight() {
        arena = builder.finish();
        builder = null;
        for (Location spot : arena.lootSpots()) {
            if (!(spot.getBlock().getState() instanceof Chest chest))
                throw new IllegalStateException("Missing PUBG loot chest at " + spot);
            equipment.populate(chest.getBlockInventory(), random);
        }
        Location center = arena.center();
        int offset = Math.max(1, arena.radius() / 3);
        finalCenter =
                center.clone()
                        .add(
                                random.nextInt(-offset, offset + 1),
                                0,
                                random.nextInt(-offset, offset + 1));
        WorldBorder border = world.getWorldBorder();
        border.setCenter(center);
        border.setSize(arena.radius() * 2);
        border.setDamageAmount(0);
        border.setWarningDistance(4);
        plane = new PubgPlane(center, arena.radius(), compact ? 26 : 44, random.nextBoolean());
        int index = 0;
        for (Player p : services.participants().onlinePlayers()) {
            if (!alive.contains(p.getUniqueId())) continue;
            services.playerState().resetForRound(p, GameMode.ADVENTURE);
            plane.board(p, index++);
        }
        services.messages().broadcast(I18n.tr("pubg.flight"));
        updateHud();
    }

    private void advance() {
        if (alive.isEmpty() || (!services.isTest() && alive.size() == 1)) {
            finish();
            return;
        }
        if (builder != null) {
            if (builder.step()) beginFlight();
            return;
        }
        tick++;
        if (plane != null && tick % 2 == 0) {
            for (Player p : services.participants().onlinePlayers()) {
                if (tick >= flightTicks || !plane.aboard(p)) jump(p);
            }
            if (tick >= flightTicks) {
                plane.close();
                plane = null;
            } else plane.move((double) tick / flightTicks);
        }
        if (tick % 20 != 0) return;
        for (Player p : services.participants().onlinePlayers()) {
            if (parachuting.contains(p.getUniqueId()) && (p.isOnGround() || p.isInWater())) {
                parachuting.remove(p.getUniqueId());
                p.removePotionEffect(PotionEffectType.SLOW_FALLING);
                p.setFallDistance(0);
            }
        }
        int shrinking = tick - flightTicks - lootTicks;
        WorldBorder border = world.getWorldBorder();
        if (shrinking >= 0) {
            double progress = Math.min(1, (double) shrinking / shrinkTicks);
            Location origin = arena.center();
            border.setCenter(
                    origin.getX() + (finalCenter.getX() - origin.getX()) * progress,
                    origin.getZ() + (finalCenter.getZ() - origin.getZ()) * progress);
            if (shrinking == 0) {
                border.changeSize(FINAL_WIDTH, shrinkTicks);
                services.messages()
                        .broadcast(
                                I18n.tr(
                                        "pubg.zone_start",
                                        finalCenter.getBlockX(),
                                        finalCenter.getBlockZ()));
                deliverSupply();
            }
            if (supply != null && shrinking < shrinkTicks / 2) {
                world.spawnParticle(
                        Particle.DUST,
                        supply,
                        28,
                        .45,
                        2.8,
                        .45,
                        0,
                        new Particle.DustOptions(Color.RED, 2.5f));
                world.spawnParticle(Particle.CAMPFIRE_SIGNAL_SMOKE, supply, 5, .15, .55, .15, .015);
            }
            if (shrinking == shrinkTicks)
                services.messages().broadcast(I18n.tr("pubg.final", finalSeconds));
            boolean suddenDeath = shrinking >= shrinkTicks + finalSeconds * 20;
            for (Player p : services.participants().onlinePlayers()) {
                if (fighter(p) && (suddenDeath || !border.isInside(p.getLocation()))) {
                    p.damage(
                            suddenDeath ? 8 : 2 + 4 * progress,
                            DamageSource.builder(DamageType.OUTSIDE_BORDER).build());
                }
            }
        }
        updateHud();
    }

    private void deliverSupply() {
        // Use an open patch near the future zone; avoid trees, water and inaccessible roofs.
        Block site = null;
        int scatter = compact ? 9 : 24;
        for (int attempt = 0; attempt < 96 && site == null; attempt++) {
            int x = finalCenter.getBlockX() + random.nextInt(-scatter, scatter + 1);
            int z = finalCenter.getBlockZ() + random.nextInt(-scatter, scatter + 1);
            Block ground = world.getHighestBlockAt(x, z);
            if (ground.getType() != Material.GRASS_BLOCK
                    && ground.getType() != Material.SAND
                    && ground.getType() != Material.STONE) continue;
            Block block = ground.getRelative(BlockFace.UP);
            if (block.isEmpty() && block.getRelative(BlockFace.UP).isEmpty()) site = block;
        }
        // Every house has a clear interior. Retain its ordinary chest even on a flooded seed.
        if (site == null) {
            Location nearest =
                    arena.lootSpots().stream()
                            .min(java.util.Comparator.comparingDouble(finalCenter::distanceSquared))
                            .orElseThrow();
            site = nearest.getBlock().getRelative(BlockFace.EAST);
        }
        site.setType(Material.RED_SHULKER_BOX, false);
        ShulkerBox crate = (ShulkerBox) site.getState();
        equipment.populateSupply(crate.getInventory(), random);
        supply = site.getLocation().add(.5, 3, .5);
        services.messages().broadcast(I18n.tr("pubg.supply", site.getX(), site.getZ()));
    }

    private void jump(Player p) {
        if (!plane.removeSeat(p.getUniqueId())) return;
        parachuting.add(p.getUniqueId());
        p.setFallDistance(0);
        p.addPotionEffect(
                new PotionEffect(PotionEffectType.SLOW_FALLING, 20 * 90, 0, false, false));
        p.sendActionBar(I18n.tr("pubg.parachute"));
    }

    private void updateHud() {
        int untilZone = flightTicks + lootTicks - tick;
        int untilFinal = untilZone + shrinkTicks;
        Component phase =
                tick < flightTicks
                        ? I18n.tr("pubg.hud.flight", (flightTicks - tick) / 20)
                        : untilZone > 0
                                ? I18n.tr("pubg.hud.looting", untilZone / 20)
                                : untilFinal > 0
                                        ? I18n.tr("pubg.hud.shrinking", untilFinal / 20)
                                        : I18n.tr("pubg.hud.final");
        for (Player p : services.participants().onlinePlayers()) {
            List<Component> lines = new ArrayList<>();
            lines.add(phase);
            lines.add(I18n.tr("pubg.hud.alive", alive.size()));
            lines.add(I18n.tr("pubg.hud.kills", kills.getOrDefault(p.getUniqueId(), 0)));
            if (untilZone <= 0) {
                lines.add(waypoint("pubg.hud.bearing", p.getLocation(), finalCenter));
                if (supply != null && untilZone > -20 * 20) {
                    lines.add(waypoint("pubg.hud.supply", p.getLocation(), supply));
                }
            }
            services.sidebar().update(p, I18n.tr("pubg.name"), lines);
            if (plane != null && plane.aboard(p)) p.sendActionBar(I18n.tr("pubg.jump"));
            else if (fighter(p)) {
                Component item = equipment.describe(p.getInventory().getItemInMainHand());
                if (item != null) p.sendActionBar(item);
            }
        }
    }

    private Component waypoint(String key, Location viewer, Location destination) {
        double dx = destination.getX() - viewer.getX();
        double dz = destination.getZ() - viewer.getZ();
        double turn = Math.toDegrees(Math.atan2(-dx, dz)) - viewer.getYaw();
        String arrow = BEARINGS.get(Math.floorMod((int) Math.round(turn / 45), 8));
        return I18n.tr(key, arrow, Math.round(Math.hypot(dx, dz)));
    }

    private boolean fighter(Player p) {
        return !closed
                && arena != null
                && p.getWorld() == world
                && alive.contains(p.getUniqueId())
                && (plane == null || !plane.aboard(p));
    }

    @Override
    public void onPlayerInteract(PlayerInteractEvent event) {
        Player p = event.getPlayer();
        if (!fighter(p) || !event.getAction().isRightClick()) return;
        if (event.getClickedBlock() != null
                && (event.getClickedBlock().getType() == Material.CHEST
                        || event.getClickedBlock().getType() == Material.RED_SHULKER_BOX)) {
            event.setUseInteractedBlock(Event.Result.ALLOW);
            event.setUseItemInHand(Event.Result.DENY);
            return;
        }
        if (event.getHand() == EquipmentSlot.HAND && equipment.use(p, this::fighter, tick)) {
            event.setCancelled(true);
        } else if (event.getHand() == EquipmentSlot.OFF_HAND
                && equipment.describe(p.getInventory().getItemInOffHand()) != null) {
            event.setUseItemInHand(Event.Result.DENY);
        }
    }

    @Override
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player p
                && fighter(p)
                && (event.getInventory().getHolder() instanceof Chest
                        || event.getInventory().getHolder() instanceof ShulkerBox)
                && sawLootGuide.add(p.getUniqueId())) {
            p.sendMessage(I18n.tr("pubg.guide"));
        }
    }

    @Override
    public void onPrePlayerAttackEntity(PrePlayerAttackEntityEvent event) {
        Player p = event.getPlayer();
        if (fighter(p) && equipment.isGun(p.getInventory().getItemInMainHand()))
            event.setCancelled(true);
    }

    @Override
    public void onEntityDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p && p.getWorld() == world && !fighter(p))
            event.setCancelled(true);
    }

    @Override
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player victim
                && victim.getWorld() == world
                && event.getDamager() instanceof Player attacker
                && (!fighter(attacker) || !fighter(victim))) event.setCancelled(true);
    }

    @Override
    public void onBlockBreak(BlockBreakEvent event) {
        if (event.getBlock().getWorld() == world) event.setCancelled(true);
    }

    @Override
    public void onBlockPlace(BlockPlaceEvent event) {
        if (event.getBlock().getWorld() == world) event.setCancelled(true);
    }

    @Override
    public void onFoodLevelChange(FoodLevelChangeEvent event) {
        if (event.getEntity().getWorld() == world) event.setCancelled(true);
    }

    @Override
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player p = event.getPlayer();
        if (p.getWorld() != world || !alive.remove(p.getUniqueId())) return;
        clearFighter(p);
        event.deathMessage(null);
        Player killer = p.getKiller();
        if (killer != null && !killer.equals(p) && names.containsKey(killer.getUniqueId())) {
            kills.merge(killer.getUniqueId(), 1, Integer::sum);
            services.award("pubg", killer.getUniqueId(), 1);
            services.messages().broadcast(I18n.tr("pubg.kill", killer.getName(), p.getName()));
        } else services.messages().broadcast(I18n.tr("pubg.eliminated", p.getName()));
    }

    @Override
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        if (!closed
                && names.containsKey(event.getPlayer().getUniqueId())
                && !isInGame(event.getPlayer()))
            event.setRespawnLocation(spectatorLocation(event.getPlayer()));
    }

    @Override
    public void onPlayerPostRespawn(PlayerPostRespawnEvent event) {
        if (!closed
                && names.containsKey(event.getPlayer().getUniqueId())
                && !isInGame(event.getPlayer()))
            services.playerState().makeSpectator(event.getPlayer(), 0);
    }

    @Override
    public Location spectatorLocation(Player viewer) {
        return arena == null ? new Location(world, .5, 145, .5) : arena.center().add(0, 20, 0);
    }

    @Override
    public boolean isInGame(Player player) {
        return alive.contains(player.getUniqueId());
    }

    private void clearFighter(Player p) {
        UUID id = p.getUniqueId();
        if (plane != null) plane.removeSeat(id);
        parachuting.remove(id);
        equipment.clear(id);
    }

    private void withdraw(Player p) {
        if (closed || !alive.remove(p.getUniqueId())) return;
        clearFighter(p);
        if (p.getWorld() == world && !p.isDead()) {
            for (ItemStack item : p.getInventory().getContents())
                if (item != null && !item.isEmpty()) world.dropItemNaturally(p.getLocation(), item);
            p.getInventory().clear();
        }
        services.messages().broadcast(I18n.tr("pubg.eliminated", p.getName()));
    }

    @Override
    public void onParticipantQuit(Player p) {
        withdraw(p);
    }

    @Override
    public void onParticipantLeave(Player p) {
        withdraw(p);
    }

    @Override
    public void onParticipantRejoin(Player p) {
        services.playerState().resetForRound(p, GameMode.SPECTATOR);
        p.teleport(spectatorLocation(p));
    }

    private void finish() {
        if (alive.isEmpty()) result = I18n.tr("pubg.draw");
        else {
            UUID id = alive.iterator().next();
            result = I18n.tr("pubg.winner", names.get(id), kills.getOrDefault(id, 0));
            services.award("pubg", id, 3);
        }
        services.session().endGame(EndReason.FINISHED);
    }

    @Override
    public void onEnd(EndReason reason) {
        closed = true;
        if (clock != null) clock.cancel();
        if (plane != null) plane.close();
        builder = null;
    }

    @Override
    public Component globalResult() {
        return result;
    }

    @Override
    public List<Component> summary() {
        return result == null ? List.of() : List.of(result);
    }
}
