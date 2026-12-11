package me.petr1furious.potatominigames.games.pillars;

import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/** Match-local terrain and trap perks driven by the owning perk ticker. */
final class PerkTerrainPack implements Listener, AutoCloseable {
    private static final class BridgeTask {
        final UUID owner;
        final Block start;
        final BlockFace dir;
        int placed;

        BridgeTask(UUID owner, Block start, BlockFace dir) {
            this.owner = owner;
            this.start = start;
            this.dir = dir;
        }
    }

    private static final class Launchpad {
        final Block block;
        final Location center;
        final Vector dir;
        final long until;
        int usesLeft = 3;

        Launchpad(Block block, Vector dir, long until) {
            this.block = block;
            this.center = block.getLocation().add(.5, .5, .5);
            this.dir = dir;
            this.until = until;
        }
    }

    private record IceRestore(Block block, BlockData original, BlockData placed, long until) {}

    private record Oasis(Block block, Location center, long until) {}

    private record BearTrap(UUID owner, Block block, long until) {}

    private record Tether(Location anchor, long until) {}

    private static final BlockFace[] CARDINALS = {
        BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST
    };

    private static final BlockFace[] FACES = {
        BlockFace.NORTH,
        BlockFace.SOUTH,
        BlockFace.EAST,
        BlockFace.WEST,
        BlockFace.UP,
        BlockFace.DOWN
    };

    private final PillarsPerks perks;
    private final Plugin plugin;
    private final World world;
    private final Supplier<List<Player>> players;
    private final PerkTerrain terrain;

    private final List<BridgeTask> bridges = new ArrayList<>();
    private final Map<PerkTerrain.Pos, Launchpad> launchpads = new HashMap<>();
    private final Map<UUID, Long> padCooldowns = new HashMap<>();
    private final Map<PerkTerrain.Pos, IceRestore> iceRestores = new HashMap<>();
    private final Set<PerkTerrain.Pos> elevatorWater = new HashSet<>();
    private final Map<PerkTerrain.Pos, Long> elevatorWaterExpiry = new HashMap<>();
    private final List<Oasis> oases = new ArrayList<>();
    private final Set<UUID> webBalls = new HashSet<>();
    private final List<BearTrap> traps = new ArrayList<>();
    private final Map<UUID, Tether> tethers = new HashMap<>();

    private long tick;
    private boolean closed;

    PerkTerrainPack(
            PillarsPerks perks,
            Plugin plugin,
            World world,
            Supplier<List<Player>> players,
            PerkTerrain terrain) {
        this.perks = perks;
        this.plugin = plugin;
        this.world = world;
        this.players = players;
        this.terrain = terrain;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    boolean use(Player p, PerkType type, PlayerInteractEvent e) {
        return switch (type) {
            case BRIDGE -> bridge(p);
            case WALL -> wall(p);
            case LAUNCHPAD -> launchpad(p, e);
            case ICE_PATCH -> icePatch(p);
            case CRUMBLE -> crumble(p);
            case ELEVATOR -> elevator(p, e);
            case CAMPFIRE_OASIS -> campfireOasis(p, e);
            case WEB_GRENADE -> webGrenade(p);
            case BEAR_TRAP -> bearTrap(p, e);
            default -> false;
        };
    }

    void tick(long now) {
        this.tick = now;
        if (closed) return;

        if (now % 2 == 0) {
            tickBridges();
            tickLaunchpads(now);
        }
        tickIce(now);
        tickElevatorWater(now);
        tickOases(now);
        tickTraps(now);
        tickTethers(now);
        padCooldowns.values().removeIf(until -> now >= until);
        webBalls.removeIf(id -> world.getEntity(id) == null);
    }

    private void tickBridges() {
        for (Iterator<BridgeTask> it = bridges.iterator(); it.hasNext(); ) {
            BridgeTask task = it.next();
            Block b = task.start.getRelative(task.dir, task.placed);
            if (loadedInside(b) && PerkTerrain.air(b)) {
                b.setType(Material.SANDSTONE, false);
                world.playSound(b.getLocation(), Sound.BLOCK_STONE_PLACE, .8f, 1f);
            }
            task.placed++;
            if (task.placed >= 10) it.remove();
        }
    }

    private void tickLaunchpads(long now) {
        for (Iterator<Launchpad> it = launchpads.values().iterator(); it.hasNext(); ) {
            Launchpad pad = it.next();
            if (now >= pad.until || pad.block.getType() != Material.HEAVY_WEIGHTED_PRESSURE_PLATE) {
                it.remove();
                continue;
            }
            for (Player target : players.get()) {
                if (!perks.active(target)) continue;
                if (now < padCooldowns.getOrDefault(target.getUniqueId(), -100L)) continue;
                if (target.getLocation().distanceSquared(pad.center) > 0.85 * 0.85) continue;
                target.setVelocity(pad.dir.clone().multiply(1.35).setY(.95));
                perks.protectFall(target, 100);
                target.setFallDistance(0);
                padCooldowns.put(target.getUniqueId(), now + 15);
                world.playSound(pad.center, Sound.BLOCK_PISTON_EXTEND, 1f, 1.1f);
                pad.usesLeft--;
                if (pad.usesLeft <= 0) {
                    terrain.changed(pad.block);
                    pad.block.setType(Material.AIR, false);
                    it.remove();
                    break;
                }
            }
        }
    }

    private void tickIce(long now) {
        for (Iterator<IceRestore> it = iceRestores.values().iterator(); it.hasNext(); ) {
            IceRestore ice = it.next();
            if (ice.block().getType() != Material.BLUE_ICE) {
                it.remove();
                continue;
            }
            if (now >= ice.until()) {
                ice.block().setBlockData(ice.original(), false);
                it.remove();
            }
        }
    }

    private void tickElevatorWater(long now) {
        for (Iterator<Map.Entry<PerkTerrain.Pos, Long>> it =
                        elevatorWaterExpiry.entrySet().iterator();
                it.hasNext(); ) {
            Map.Entry<PerkTerrain.Pos, Long> entry = it.next();
            if (now >= entry.getValue()) {
                elevatorWater.remove(entry.getKey());
                it.remove();
            }
        }
    }

    private void tickOases(long now) {
        oases.removeIf(o -> now >= o.until() || o.block().getType() != Material.CAMPFIRE);
        if (now % 20 != 0) return;
        for (Oasis oasis : oases) {
            world.spawnParticle(
                    Particle.HEART, oasis.center().clone().add(0, .5, 0), 4, .8, .4, .8, 0);
            for (Player target : players.get()) {
                if (perks.active(target)
                        && target.getLocation().distanceSquared(oasis.center()) <= 3.5 * 3.5) {
                    target.addPotionEffect(
                            new PotionEffect(PotionEffectType.REGENERATION, 40, 0, false, false));
                }
            }
        }
    }

    private void tickTraps(long now) {
        for (Iterator<BearTrap> it = traps.iterator(); it.hasNext(); ) {
            BearTrap trap = it.next();
            if (now >= trap.until() || trap.block().getType() != Material.IRON_TRAPDOOR) {
                it.remove();
                continue;
            }
            Location center = trap.block().getLocation().add(.5, .5, .5);
            if (now % 10 == 0) {
                Player owner = Bukkit.getPlayer(trap.owner());
                if (owner != null && perks.alive(owner)) {
                    owner.spawnParticle(
                            Particle.CRIT,
                            trap.block().getLocation().add(.5, .25, .5),
                            3,
                            .15,
                            .05,
                            .15,
                            0);
                }
            }
            for (Player victim : players.get()) {
                if (victim.getUniqueId().equals(trap.owner()) || !perks.active(victim)) continue;
                if (victim.getLocation().distanceSquared(center) > 0.85 * 0.85) continue;
                it.remove();
                terrain.changed(trap.block());
                trap.block().setType(Material.AIR, false);
                Player owner = Bukkit.getPlayer(trap.owner());
                if (!perks.invulnerable(victim)) {
                    if (owner != null) victim.damage(4.0, owner);
                    else victim.damage(4.0);
                }
                world.playSound(center, Sound.ENTITY_IRON_GOLEM_HURT, 1f, 1.2f);
                PillarsPerks.message(victim, "trap_caught");
                tethers.put(victim.getUniqueId(), new Tether(center.clone(), now + 60));
                break;
            }
        }
    }

    private void tickTethers(long now) {
        for (Iterator<Map.Entry<UUID, Tether>> it = tethers.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Tether> entry = it.next();
            Player victim = Bukkit.getPlayer(entry.getKey());
            Tether tether = entry.getValue();
            if (victim == null || !perks.active(victim) || now >= tether.until()) {
                it.remove();
                continue;
            }
            Location loc = victim.getLocation();
            double dx = tether.anchor().getX() - loc.getX();
            double dz = tether.anchor().getZ() - loc.getZ();
            double distSq = dx * dx + dz * dz;
            if (distSq > 1.0) {
                double dist = Math.sqrt(distSq);
                double pull = 0.25 + 0.2 * Math.min(dist - 1.0, 2.0);
                Vector velocity = victim.getVelocity();
                velocity.setX((dx / dist) * pull);
                velocity.setZ((dz / dist) * pull);
                victim.setVelocity(velocity);
            }
        }
    }

    private boolean bridge(Player p) {
        BlockFace dir = cardinalFacing(p);
        Location loc = p.getLocation();
        Block start =
                world.getBlockAt(loc.getBlockX(), loc.getBlockY() - 1, loc.getBlockZ())
                        .getRelative(dir);
        bridges.add(new BridgeTask(p.getUniqueId(), start, dir));
        world.playSound(loc, Sound.BLOCK_STONE_PLACE, .8f, 1f);
        return true;
    }

    private boolean wall(Player p) {
        BlockFace forward = lookCardinal(p.getLocation().getDirection());
        int rx = -forward.getModZ();
        int rz = forward.getModX();
        Block center = p.getLocation().getBlock().getRelative(forward, 2);
        int placed = 0;
        for (int w = -2; w <= 2; w++) {
            for (int h = 0; h <= 2; h++) {
                Block b = center.getRelative(rx * w, h, rz * w);
                if (terrain.put(b, Material.COBBLESTONE, tick + 240, false)) placed++;
            }
        }
        if (placed == 0) {
            PillarsPerks.message(p, "structure_space");
            return false;
        }
        world.playSound(center.getLocation(), Sound.BLOCK_STONE_PLACE, 1f, 1f);
        return true;
    }

    private boolean launchpad(Player p, PlayerInteractEvent e) {
        if (e.getClickedBlock() == null) {
            PillarsPerks.message(p, "expansion_target");
            return false;
        }
        Block b = e.getClickedBlock().getRelative(e.getBlockFace());
        PerkTerrain.Pos pos = PerkTerrain.Pos.of(b);
        if (launchpads.containsKey(pos)
                || !terrain.put(b, Material.HEAVY_WEIGHTED_PRESSURE_PLATE, tick + 900, false)) {
            PillarsPerks.message(p, "structure_space");
            return false;
        }
        Vector dir = p.getLocation().getDirection().setY(0);
        if (dir.lengthSquared() < 1e-6) dir = new Vector(1, 0, 0);
        else dir.normalize();
        launchpads.put(pos, new Launchpad(b, dir, tick + 900));
        world.playSound(b.getLocation(), Sound.BLOCK_STONE_PLACE, .8f, 1.2f);
        return true;
    }

    private boolean icePatch(Player p) {
        RayTraceResult hit = p.rayTraceBlocks(24, FluidCollisionMode.NEVER);
        if (hit == null || hit.getHitBlock() == null) {
            PillarsPerks.message(p, "expansion_target");
            return false;
        }
        Block center = hit.getHitBlock();
        int converted = 0;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (dx * dx + dz * dz > 9) continue;
                for (int dy = -1; dy <= 1; dy++) {
                    Block b = center.getRelative(dx, dy, dz);
                    if (!loadedInside(b)
                            || PerkTerrain.air(b)
                            || !b.getType().isSolid()
                            || b.getType() == Material.BEDROCK
                            || b.isLiquid()
                            || terrain.locked(b, tick)
                            || !PerkTerrain.air(b.getRelative(BlockFace.UP))) {
                        continue;
                    }
                    PerkTerrain.Pos pos = PerkTerrain.Pos.of(b);
                    IceRestore existing = iceRestores.get(pos);
                    if (existing != null && b.getType() == Material.BLUE_ICE) {
                        iceRestores.put(
                                pos,
                                new IceRestore(
                                        b,
                                        existing.original(),
                                        existing.placed(),
                                        Math.max(existing.until(), tick + 240)));
                    } else {
                        BlockData original = b.getBlockData().clone();
                        b.setType(Material.BLUE_ICE, false);
                        iceRestores.put(
                                pos,
                                new IceRestore(b, original, b.getBlockData().clone(), tick + 240));
                    }
                    converted++;
                }
            }
        }
        if (converted == 0) {
            PillarsPerks.message(p, "block_protected");
            return false;
        }
        world.playSound(center.getLocation(), Sound.BLOCK_GLASS_PLACE, 1f, 1f);
        return true;
    }

    private boolean crumble(Player p) {
        RayTraceResult hit = p.rayTraceBlocks(18, FluidCollisionMode.NEVER);
        if (hit == null || hit.getHitBlock() == null) {
            PillarsPerks.message(p, "expansion_target");
            return false;
        }
        Block start = hit.getHitBlock();
        ArrayDeque<Block> queue = new ArrayDeque<>();
        Set<PerkTerrain.Pos> seen = new HashSet<>();
        List<Block> blocks = new ArrayList<>(7);
        queue.add(start);
        seen.add(PerkTerrain.Pos.of(start));
        while (!queue.isEmpty() && blocks.size() < 7) {
            Block b = queue.removeFirst();
            if (!loadedInside(b)
                    || PerkTerrain.air(b)
                    || !b.getType().isSolid()
                    || b.isLiquid()
                    || b.getType() == Material.BEDROCK
                    || terrain.locked(b, tick)) {
                continue;
            }
            blocks.add(b);
            if (blocks.size() >= 7) break;
            for (BlockFace face : FACES) {
                Block next = b.getRelative(face);
                if (seen.add(PerkTerrain.Pos.of(next))) queue.addLast(next);
            }
        }
        if (blocks.isEmpty()) {
            PillarsPerks.message(p, "block_protected");
            return false;
        }
        for (Block b : blocks) {
            terrain.changed(b);
            b.setType(Material.AIR, false);
            FallingBlock fb =
                    world.spawnFallingBlock(
                            b.getLocation().add(.5, 0, .5), Material.SAND.createBlockData());
            fb.setDropItem(false);
            perks.track(fb, p, 120);
        }
        world.playSound(start.getLocation(), Sound.BLOCK_SAND_BREAK, 1f, 1f);
        return true;
    }

    private boolean elevator(Player p, PlayerInteractEvent e) {
        Block base =
                e.getClickedBlock() != null
                        ? e.getClickedBlock().getRelative(e.getBlockFace())
                        : p.getLocation().getBlock();
        long until = tick + 400;
        boolean hadBase = terrain.leased(base);
        if (!terrain.put(base, Material.SOUL_SAND, until, false)) {
            PillarsPerks.message(p, "structure_space");
            return false;
        }
        int placed = 1;
        List<PerkTerrain.Pos> waterCells = new ArrayList<>();
        for (int dy = 1; dy <= 12; dy++) {
            Block b = base.getRelative(0, dy, 0);
            if (!terrain.put(b, Material.WATER, until, false)) break;
            waterCells.add(PerkTerrain.Pos.of(b));
            placed++;
        }
        if (placed < 2) {
            if (!hadBase) {
                terrain.changed(base);
                base.setType(Material.AIR, false);
            }
            PillarsPerks.message(p, "structure_space");
            return false;
        }
        for (PerkTerrain.Pos pos : waterCells) {
            elevatorWater.add(pos);
            elevatorWaterExpiry.merge(pos, until, Math::max);
        }
        world.playSound(base.getLocation(), Sound.ITEM_BUCKET_EMPTY, 1f, 1f);
        return true;
    }

    private boolean campfireOasis(Player p, PlayerInteractEvent e) {
        Block base =
                e.getClickedBlock() != null
                        ? e.getClickedBlock().getRelative(e.getBlockFace())
                        : p.getLocation().getBlock();
        long until = tick + 300;
        if (!terrain.put(base, Material.CAMPFIRE, until, false)) {
            PillarsPerks.message(p, "structure_space");
            return false;
        }
        for (int[] offset : new int[][] {{2, 0}, {-2, 0}, {0, 2}, {0, -2}}) {
            terrain.put(base.getRelative(offset[0], 0, offset[1]), Material.OAK_LOG, until, false);
        }
        oases.add(new Oasis(base, base.getLocation().add(.5, .5, .5), until));
        world.playSound(base.getLocation(), Sound.ITEM_FLINTANDSTEEL_USE, 1f, 1f);
        return true;
    }

    private boolean webGrenade(Player p) {
        Location eye = p.getEyeLocation();
        if (!eye.getBlock().isPassable()) {
            PillarsPerks.message(p, "projectile_space");
            return false;
        }
        Snowball ball =
                world.spawn(
                        eye,
                        Snowball.class,
                        b -> {
                            b.setShooter(p);
                            b.setItem(new ItemStack(Material.COBWEB));
                            b.setVelocity(eye.getDirection().multiply(1.3));
                        });
        if (!ball.isValid()) return false;
        webBalls.add(ball.getUniqueId());
        perks.track(ball, p, 120);
        world.playSound(eye, Sound.ENTITY_SNOWBALL_THROW, 1f, .9f);
        return true;
    }

    private boolean bearTrap(Player p, PlayerInteractEvent e) {
        if (e.getClickedBlock() == null) {
            PillarsPerks.message(p, "expansion_target");
            return false;
        }
        long activeTraps = traps.stream().filter(t -> t.owner().equals(p.getUniqueId())).count();
        if (activeTraps >= 2) {
            PillarsPerks.message(p, "trap_limit");
            return false;
        }
        Block b = e.getClickedBlock().getRelative(e.getBlockFace());
        if (traps.stream().anyMatch(t -> t.block().equals(b))
                || !terrain.put(b, Material.IRON_TRAPDOOR, tick + 1200, false)) {
            PillarsPerks.message(p, "structure_space");
            return false;
        }
        traps.add(new BearTrap(p.getUniqueId(), b, tick + 1200));
        world.playSound(b.getLocation(), Sound.BLOCK_IRON_TRAPDOOR_CLOSE, .8f, 1f);
        return true;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void waterFlow(BlockFromToEvent e) {
        if (!closed
                && e.getBlock().getWorld().equals(world)
                && elevatorWater.contains(PerkTerrain.Pos.of(e.getBlock()))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void projectileHit(ProjectileHitEvent e) {
        if (closed || !e.getEntity().getWorld().equals(world) || perks.paused()) return;
        if (!webBalls.remove(e.getEntity().getUniqueId())) return;
        Block center = null;
        if (e.getHitEntity() != null) {
            center = e.getHitEntity().getLocation().getBlock();
        } else if (e.getHitBlock() != null) {
            BlockFace face = e.getHitBlockFace();
            center = face != null ? e.getHitBlock().getRelative(face) : e.getHitBlock();
        }
        if (center == null) center = e.getEntity().getLocation().getBlock();
        long until = tick + 120;
        terrain.put(center, Material.COBWEB, until, false);
        for (BlockFace face : CARDINALS) {
            terrain.put(center.getRelative(face), Material.COBWEB, until, false);
        }
        world.playSound(center.getLocation(), Sound.BLOCK_COBWEB_PLACE, 1f, 1f);
        e.getEntity().remove();
    }

    private boolean loadedInside(Block b) {
        return terrain.inside(b) && world.isChunkLoaded(b.getX() >> 4, b.getZ() >> 4);
    }

    private static BlockFace cardinalFacing(Player p) {
        BlockFace face = p.getFacing();
        if (face == BlockFace.NORTH
                || face == BlockFace.SOUTH
                || face == BlockFace.EAST
                || face == BlockFace.WEST) {
            return face;
        }
        return lookCardinal(p.getLocation().getDirection());
    }

    private static BlockFace lookCardinal(Vector dir) {
        return Math.abs(dir.getX()) >= Math.abs(dir.getZ())
                ? (dir.getX() >= 0 ? BlockFace.EAST : BlockFace.WEST)
                : (dir.getZ() >= 0 ? BlockFace.SOUTH : BlockFace.NORTH);
    }

    void playerGone(Player p) {
        UUID id = p.getUniqueId();
        bridges.removeIf(b -> b.owner.equals(id));
        padCooldowns.remove(id);
        tethers.remove(id);
        traps.removeIf(
                t -> {
                    if (!t.owner().equals(id)) return false;
                    if (t.block().getType() == Material.IRON_TRAPDOOR) {
                        terrain.changed(t.block());
                        t.block().setType(Material.AIR, false);
                    }
                    return true;
                });
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        HandlerList.unregisterAll(this);
        for (IceRestore ice : iceRestores.values()) {
            if (ice.block().getType() == Material.BLUE_ICE) {
                ice.block().setBlockData(ice.original(), false);
            }
        }
        iceRestores.clear();
        bridges.clear();
        launchpads.clear();
        padCooldowns.clear();
        elevatorWater.clear();
        elevatorWaterExpiry.clear();
        oases.clear();
        webBalls.clear();
        traps.clear();
        tethers.clear();
    }
}
