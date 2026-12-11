package me.petr1furious.potatominigames.games.rounds;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Projectile;
import org.bukkit.util.Vector;

import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Multi-layout 49x49 arena for ROUNDS with jump pads, tracked wool decay, temporary terrain
 * overrides, and world-border-safe coordinate utilities.
 */
final class RoundsArena {
    static final int FLOOR = 80;
    static final int HALF = 24;
    static final int BORDER_SIZE = 49;
    static final int MAX_BUILD_Y = FLOOR + 5;
    static final int WALL_HEIGHT = 11;

    private static final int MAX_MINES_PER_OWNER = 4;
    private static final double SPAWN_RADIUS = 18.5;

    enum Layout {
        SKY_CITADEL("sky_citadel"),
        FROST_COLISEUM("frost_coliseum"),
        OBSIDIAN_FOUNDRY("obsidian_foundry"),
        BAMBOO_GARDENS("bamboo_gardens"),
        VOID_ISLANDS("void_islands");

        private final String id;

        Layout(String id) {
            this.id = id;
        }

        String id() {
            return id;
        }

        static Layout pick(RandomGenerator random) {
            Layout[] pool = values();
            return pool[random.nextInt(pool.length)];
        }

        Component title() {
            return I18n.tr("rounds.arena." + id);
        }
    }

    record BlockPos(int x, int y, int z) {
        static BlockPos of(Block block) {
            return new BlockPos(block.getX(), block.getY(), block.getZ());
        }
    }

    record PlacedWool(BlockPos pos, UUID owner, long placedAtMs, boolean armedMine) {}

    private record TempBlock(
            BlockPos pos,
            UUID owner,
            Material tempMaterial,
            BlockData originalData,
            long expiresAtMs) {}

    private final World world;
    private Layout layout = Layout.SKY_CITADEL;
    private final Set<BlockPos> jumpPads = new HashSet<>();
    private final Map<BlockPos, PlacedWool> placedWool = new LinkedHashMap<>();
    private final Map<BlockPos, TempBlock> tempBlocks = new LinkedHashMap<>();

    RoundsArena(World world) {
        this.world = Objects.requireNonNull(world, "world");
    }

    void build(Layout layout, RoundsMutator mutator) {
        this.layout = Objects.requireNonNull(layout, "layout");
        clearAllPlacedBlocks();
        jumpPads.clear();

        // Clean full volume so rotating arenas across rounds never leaves stale blocks.
        for (int x = -26; x <= 26; x++) {
            for (int z = -26; z <= 26; z++) {
                for (int y = FLOOR - 4; y <= FLOOR + WALL_HEIGHT + 2; y++) {
                    set(x, y, z, Material.AIR);
                }
            }
        }

        buildOuterBoundary(layout);

        switch (layout) {
            case SKY_CITADEL -> buildSkyCitadel();
            case FROST_COLISEUM -> buildFrostColiseum();
            case OBSIDIAN_FOUNDRY -> buildObsidianFoundry();
            case BAMBOO_GARDENS -> buildBambooGardens();
            case VOID_ISLANDS -> buildVoidIslands();
        }

        if (mutator == RoundsMutator.SLIPPERY_FLOOR) {
            applySlipperyFloor();
        }

        world.setSpawnLocation(0, FLOOR + 1, 0);
    }

    Layout layout() {
        return layout;
    }

    Location center() {
        return new Location(world, 0.5, FLOOR + 1, 0.5);
    }

    Location spectator() {
        return new Location(world, 0.5, FLOOR + 10, 0.5, 0, 60);
    }

    Location spawn(int index, int count) {
        if (count < 1 || index < 0 || index >= count) {
            throw new IllegalArgumentException("Invalid spawn index: " + index + "/" + count);
        }
        double angle = Math.PI * 2.0 * index / count;
        double targetX = 0.5 + Math.cos(angle) * SPAWN_RADIUS;
        double targetZ = 0.5 + Math.sin(angle) * SPAWN_RADIUS;
        int bx = (int) Math.floor(targetX);
        int bz = (int) Math.floor(targetZ);

        Location found = findClearSpawnAt(bx, bz, targetX, targetZ);
        if (found == null) {
            // Search inward toward center and nearby offsets if exact angle hits a gap or wall.
            outer:
            for (int r = 1; r <= 6; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        int nx = Math.clamp(bx + dx, -HALF + 1, HALF - 1);
                        int nz = Math.clamp(bz + dz, -HALF + 1, HALF - 1);
                        found = findClearSpawnAt(nx, nz, nx + 0.5, nz + 0.5);
                        if (found != null) break outer;
                    }
                }
            }
        }
        if (found == null) found = center();
        Vector toCenter = new Vector(0.5 - found.getX(), 0.0, 0.5 - found.getZ());
        if (toCenter.lengthSquared() > 1e-6) {
            found.setDirection(toCenter);
        }
        found.setPitch(0.0f);
        return found;
    }

    boolean isJumpPad(Block block) {
        if (block == null || !world.equals(block.getWorld())) return false;
        BlockPos pos = BlockPos.of(block);
        if (jumpPads.contains(pos)) return true;
        TempBlock temp = tempBlocks.get(pos);
        return temp != null && temp.tempMaterial() == Material.SLIME_BLOCK;
    }

    boolean canPlace(Block block) {
        return block != null
                && block.getWorld().equals(world)
                && Math.abs(block.getX()) <= HALF
                && Math.abs(block.getZ()) <= HALF
                && block.getY() > FLOOR
                && block.getY() <= MAX_BUILD_Y;
    }

    void trackWool(Block block, UUID owner, long nowMs, boolean mineCapable) {
        if (block == null || !world.equals(block.getWorld())) return;
        BlockPos pos = BlockPos.of(block);
        boolean armed = false;
        if (mineCapable && owner != null) {
            int liveMines = 0;
            for (PlacedWool wool : placedWool.values()) {
                if (owner.equals(wool.owner()) && wool.armedMine()) {
                    liveMines++;
                }
            }
            while (liveMines >= MAX_MINES_PER_OWNER) {
                BlockPos oldestKey = null;
                PlacedWool oldestWool = null;
                for (var entry : placedWool.entrySet()) {
                    PlacedWool wool = entry.getValue();
                    if (owner.equals(wool.owner()) && wool.armedMine()) {
                        if (oldestWool == null || wool.placedAtMs() < oldestWool.placedAtMs()) {
                            oldestWool = wool;
                            oldestKey = entry.getKey();
                        }
                    }
                }
                if (oldestKey == null) break;
                placedWool.put(
                        oldestKey,
                        new PlacedWool(
                                oldestWool.pos(),
                                oldestWool.owner(),
                                oldestWool.placedAtMs(),
                                false));
                liveMines--;
            }
            armed = true;
        }
        placedWool.put(pos, new PlacedWool(pos, owner, nowMs, armed));
    }

    PlacedWool placedWool(Block block) {
        if (block == null || !world.equals(block.getWorld())) return null;
        return placedWool.get(BlockPos.of(block));
    }

    Collection<PlacedWool> allPlacedWool() {
        return List.copyOf(placedWool.values());
    }

    void removeWool(BlockPos pos) {
        if (pos == null) return;
        PlacedWool removed = placedWool.remove(pos);
        if (removed != null) {
            Block block = world.getBlockAt(pos.x(), pos.y(), pos.z());
            if (block.getType() != Material.AIR) {
                block.setType(Material.AIR, false);
            }
        }
    }

    void tickWoolDecay(long nowMs) {
        long decayMs = RoundsBalance.WOOL_DECAY_SECONDS * 1000L;
        Iterator<Map.Entry<BlockPos, PlacedWool>> it = placedWool.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, PlacedWool> entry = it.next();
            if (nowMs - entry.getValue().placedAtMs() >= decayMs) {
                BlockPos pos = entry.getKey();
                world.getBlockAt(pos.x(), pos.y(), pos.z()).setType(Material.AIR, false);
                it.remove();
            }
        }
    }

    void clearAllPlacedBlocks() {
        for (TempBlock temp : tempBlocks.values()) {
            BlockPos pos = temp.pos();
            world.getBlockAt(pos.x(), pos.y(), pos.z()).setBlockData(temp.originalData(), false);
        }
        tempBlocks.clear();

        for (BlockPos pos : placedWool.keySet()) {
            world.getBlockAt(pos.x(), pos.y(), pos.z()).setType(Material.AIR, false);
        }
        placedWool.clear();

        for (Entity entity : world.getEntities()) {
            if (entity instanceof Projectile || entity instanceof Item) {
                entity.remove();
            }
        }
    }

    void addTempBlock(Block block, Material tempMat, long expiresAtMs) {
        addTempBlock(null, block, tempMat, expiresAtMs, Integer.MAX_VALUE);
    }

    void addTempBlock(
            UUID owner, Block block, Material tempMat, long expiresAtMs, int maxPerOwner) {
        if (block == null || tempMat == null || !world.equals(block.getWorld())) return;
        BlockPos pos = BlockPos.of(block);
        TempBlock existing = tempBlocks.get(pos);
        if (existing != null) {
            // Preserve the initial pre-override BlockData across refreshes.
            tempBlocks.put(
                    pos,
                    new TempBlock(
                            pos,
                            owner != null ? owner : existing.owner(),
                            tempMat,
                            existing.originalData(),
                            expiresAtMs));
            if (block.getType() != tempMat) {
                block.setType(tempMat, false);
            }
            return;
        }

        if (owner != null && maxPerOwner > 0) {
            int ownedCount = 0;
            for (TempBlock tb : tempBlocks.values()) {
                if (owner.equals(tb.owner()) && tb.tempMaterial() == tempMat) {
                    ownedCount++;
                }
            }
            while (ownedCount >= maxPerOwner) {
                BlockPos oldestKey = null;
                TempBlock oldest = null;
                for (var entry : tempBlocks.entrySet()) {
                    TempBlock tb = entry.getValue();
                    if (owner.equals(tb.owner()) && tb.tempMaterial() == tempMat) {
                        oldestKey = entry.getKey();
                        oldest = tb;
                        break;
                    }
                }
                if (oldestKey == null) break;
                world.getBlockAt(oldestKey.x(), oldestKey.y(), oldestKey.z())
                        .setBlockData(oldest.originalData(), false);
                tempBlocks.remove(oldestKey);
                ownedCount--;
            }
        }

        BlockData snapshot = block.getBlockData().clone();
        tempBlocks.put(pos, new TempBlock(pos, owner, tempMat, snapshot, expiresAtMs));
        block.setType(tempMat, false);
    }

    void tickTempBlocks(long nowMs) {
        Iterator<Map.Entry<BlockPos, TempBlock>> it = tempBlocks.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, TempBlock> entry = it.next();
            TempBlock tb = entry.getValue();
            if (nowMs >= tb.expiresAtMs()) {
                BlockPos pos = entry.getKey();
                world.getBlockAt(pos.x(), pos.y(), pos.z()).setBlockData(tb.originalData(), false);
                it.remove();
            }
        }
    }

    boolean contains(Location loc) {
        return loc != null
                && world.equals(loc.getWorld())
                && loc.getX() >= -HALF
                && loc.getX() <= HALF + 1.0
                && loc.getZ() >= -HALF
                && loc.getZ() <= HALF + 1.0
                && loc.getY() >= FLOOR - 4
                && loc.getY() <= FLOOR + WALL_HEIGHT + 2;
    }

    double distanceToEdge(Location loc) {
        if (loc == null || !world.equals(loc.getWorld())) return 0.0;
        double x = loc.getX();
        double z = loc.getZ();
        double arenaDist =
                Math.min(
                        Math.min(x - (-HALF), (HALF + 1.0) - x),
                        Math.min(z - (-HALF), (HALF + 1.0) - z));

        WorldBorder border = world.getWorldBorder();
        Location borderCenter = border.getCenter();
        double borderHalf = border.getSize() / 2.0;
        double borderDist =
                Math.min(
                        borderHalf - Math.abs(x - borderCenter.getX()),
                        borderHalf - Math.abs(z - borderCenter.getZ()));
        return Math.max(0.0, Math.min(arenaDist, borderDist));
    }

    double heightAboveGround(Location loc) {
        if (loc == null || !world.equals(loc.getWorld())) return 0.0;
        double minHeight = 8.0;
        double y = loc.getY();
        int startY = (int) Math.floor(y - 0.01);
        double[] offsets = {0.0, -0.25, 0.25};
        for (double ox : offsets) {
            for (double oz : offsets) {
                if ((ox == 0.0) != (oz == 0.0)) continue;
                int bx = (int) Math.floor(loc.getX() + ox);
                int bz = (int) Math.floor(loc.getZ() + oz);
                for (int by = startY; by >= startY - 8; by--) {
                    Block b = world.getBlockAt(bx, by, bz);
                    if (b.isSolid()) {
                        double h = Math.max(0.0, y - (by + 1.0));
                        if (h < minHeight) minHeight = h;
                        break;
                    }
                }
            }
        }
        return minHeight;
    }

    Location safeLocationInBorder(Location target) {
        if (target == null || !world.equals(target.getWorld())) return center();
        WorldBorder border = world.getWorldBorder();
        Location bc = border.getCenter();
        double borderHalf = Math.max(1.0, border.getSize() / 2.0 - 1.5);

        double minX = Math.max(-HALF + 1.0, bc.getX() - borderHalf);
        double maxX = Math.min(HALF - 1.0, bc.getX() + borderHalf);
        double minZ = Math.max(-HALF + 1.0, bc.getZ() - borderHalf);
        double maxZ = Math.min(HALF - 1.0, bc.getZ() + borderHalf);

        double x = minX <= maxX ? Math.clamp(target.getX(), minX, maxX) : bc.getX();
        double z = minZ <= maxZ ? Math.clamp(target.getZ(), minZ, maxZ) : bc.getZ();

        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        Location safe =
                findSafeStandingAt(bx, bz, x, z, target.getY(), target.getYaw(), target.getPitch());
        if (safe != null) return safe;

        for (int r = 1; r <= 4; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    int nx = bx + dx;
                    int nz = bz + dz;
                    if (nx < minX || nx > maxX || nz < minZ || nz > maxZ) continue;
                    safe =
                            findSafeStandingAt(
                                    nx,
                                    nz,
                                    nx + 0.5,
                                    nz + 0.5,
                                    target.getY(),
                                    target.getYaw(),
                                    target.getPitch());
                    if (safe != null) return safe;
                }
            }
        }
        return center();
    }

    private Location findClearSpawnAt(int bx, int bz, double x, double z) {
        for (int y = MAX_BUILD_Y; y >= FLOOR; y--) {
            Block floor = world.getBlockAt(bx, y, bz);
            if (!floor.isSolid()
                    || floor.getType() == Material.BARRIER
                    || floor.getType() == Material.SLIME_BLOCK) {
                continue;
            }
            Block feet = world.getBlockAt(bx, y + 1, bz);
            Block head = world.getBlockAt(bx, y + 2, bz);
            if (feet.isPassable() && !feet.isLiquid() && head.isPassable() && !head.isLiquid()) {
                return new Location(world, x, y + 1.0, z);
            }
        }
        return null;
    }

    private Location findSafeStandingAt(
            int bx, int bz, double x, double z, double preferredY, float yaw, float pitch) {
        int bestY = -1;
        double bestDist = Double.MAX_VALUE;
        for (int y = FLOOR + 1; y <= FLOOR + WALL_HEIGHT - 2; y++) {
            Block under = world.getBlockAt(bx, y - 1, bz);
            if (!under.isSolid() || under.getType() == Material.BARRIER) continue;
            Block feet = world.getBlockAt(bx, y, bz);
            Block head = world.getBlockAt(bx, y + 1, bz);
            if (feet.isPassable() && !feet.isLiquid() && head.isPassable() && !head.isLiquid()) {
                double dist = Math.abs(y - preferredY);
                if (dist < bestDist) {
                    bestDist = dist;
                    bestY = y;
                }
            }
        }
        return bestY >= 0 ? new Location(world, x, bestY, z, yaw, pitch) : null;
    }

    private void buildOuterBoundary(Layout layout) {
        Material rim =
                switch (layout) {
                    case SKY_CITADEL -> Material.CHISELED_STONE_BRICKS;
                    case FROST_COLISEUM -> Material.PACKED_ICE;
                    case OBSIDIAN_FOUNDRY -> Material.POLISHED_BLACKSTONE_BRICKS;
                    case BAMBOO_GARDENS -> Material.BAMBOO_MOSAIC;
                    case VOID_ISLANDS -> Material.PURPUR_BLOCK;
                };
        for (int x = -25; x <= 25; x++) {
            for (int z = -25; z <= 25; z++) {
                if (Math.abs(x) != 25 && Math.abs(z) != 25) continue;
                set(x, FLOOR, z, rim);
                set(x, FLOOR + 1, z, rim);
                for (int y = FLOOR + 2; y <= FLOOR + WALL_HEIGHT; y++) {
                    set(x, y, z, Material.BARRIER);
                }
            }
        }
    }

    private void buildSkyCitadel() {
        for (int x = -HALF; x <= HALF; x++) {
            for (int z = -HALF; z <= HALF; z++) {
                int ax = Math.abs(x);
                int az = Math.abs(z);
                // Shallow corner bounce-pits (non-lethal).
                if (ax >= 18 && ax <= 23 && az >= 18 && az <= 23) {
                    set(x, FLOOR - 3, z, Material.SEA_LANTERN);
                    set(x, FLOOR - 2, z, Material.LIGHT_BLUE_STAINED_GLASS);
                    continue;
                }
                Material mat = Material.STONE_BRICKS;
                if (ax <= 2 || az <= 2) {
                    mat = Material.SMOOTH_QUARTZ;
                } else if (ax <= 6 && az <= 6) {
                    mat =
                            (ax == 6 || az == 6)
                                    ? Material.CHISELED_STONE_BRICKS
                                    : Material.QUARTZ_BRICKS;
                } else if (Math.max(ax, az) == 14) {
                    mat = Material.CHISELED_STONE_BRICKS;
                }
                set(x, FLOOR, z, mat);
            }
        }

        // Corner bounce-pit slime pads and 4 corner surface jump pads.
        for (int sx : new int[] {-1, 1}) {
            for (int sz : new int[] {-1, 1}) {
                placeJumpPad(sx * 20, FLOOR - 2, sz * 20);
                placeJumpPad(sx * 21, FLOOR - 2, sz * 20);
                placeJumpPad(sx * 20, FLOOR - 2, sz * 21);
                placeJumpPad(sx * 21, FLOOR - 2, sz * 21);

                placeJumpPad(sx * 15, FLOOR, sz * 15);
                placeJumpPad(sx * 16, FLOOR, sz * 15);
                placeJumpPad(sx * 15, FLOOR, sz * 16);
                placeJumpPad(sx * 16, FLOOR, sz * 16);

                // Low cover walls around mid quadrants.
                for (int d = 6; d <= 8; d++) {
                    set(sx * 12, FLOOR + 1, sz * d, Material.STONE_BRICKS);
                    set(sx * 12, FLOOR + 2, sz * d, Material.MOSSY_STONE_BRICKS);
                }
            }
        }

        // 4 mid arches spanning cardinal lanes.
        for (int side : new int[] {-1, 1}) {
            for (int y = 1; y <= 4; y++) {
                set(side * 9, FLOOR + y, -3, Material.QUARTZ_PILLAR);
                set(side * 9, FLOOR + y, 3, Material.QUARTZ_PILLAR);
                set(-3, FLOOR + y, side * 9, Material.QUARTZ_PILLAR);
                set(3, FLOOR + y, side * 9, Material.QUARTZ_PILLAR);
            }
            for (int span = -3; span <= 3; span++) {
                set(side * 9, FLOOR + 5, span, Material.QUARTZ_BRICKS);
                set(span, FLOOR + 5, side * 9, Material.QUARTZ_BRICKS);
            }
        }
    }

    private void buildFrostColiseum() {
        for (int x = -HALF; x <= HALF; x++) {
            for (int z = -HALF; z <= HALF; z++) {
                int ax = Math.abs(x);
                int az = Math.abs(z);
                int ring = Math.max(ax, az);
                Material mat;
                if (ring >= 15) {
                    mat = Material.PACKED_ICE;
                } else if (ax == az || ax == 0 || az == 0) {
                    mat = Material.BLUE_ICE;
                } else {
                    mat = (x + z) % 2 == 0 ? Material.SNOW_BLOCK : Material.SMOOTH_QUARTZ;
                }
                set(x, FLOOR, z, mat);
            }
        }

        // Raised center ring.
        for (int x = -5; x <= 5; x++) {
            for (int z = -5; z <= 5; z++) {
                if (Math.abs(x) == 5 && Math.abs(z) == 5) continue;
                Material top =
                        (Math.abs(x) <= 2 && Math.abs(z) <= 2)
                                ? Material.SNOW_BLOCK
                                : Material.SMOOTH_QUARTZ;
                set(x, FLOOR + 1, z, top);
            }
        }

        // 8 snow/quartz pillars and 4 jump pads.
        for (int sx : new int[] {-1, 1}) {
            for (int sz : new int[] {-1, 1}) {
                for (int y = 1; y <= 4; y++) {
                    Material m = y == 4 ? Material.SNOW_BLOCK : Material.QUARTZ_PILLAR;
                    set(sx * 10, FLOOR + y, sz * 5, m);
                    set(sx * 5, FLOOR + y, sz * 10, m);
                }
                placeJumpPad(sx * 14, FLOOR, sz * 14);
                placeJumpPad(sx * 15, FLOOR, sz * 14);
                placeJumpPad(sx * 14, FLOOR, sz * 15);
                placeJumpPad(sx * 15, FLOOR, sz * 15);
            }
        }
    }

    private void buildObsidianFoundry() {
        // Sub-floor glowing magma bed + stained-glass dry trench floor (safe, dramatic).
        for (int x = -HALF; x <= HALF; x++) {
            for (int z = -HALF; z <= HALF; z++) {
                int ax = Math.abs(x);
                int az = Math.abs(z);
                boolean centerPlatform = ax <= 7 && az <= 7;
                boolean cardinalBridge = ax <= 3 || az <= 3;
                boolean outerRing = Math.max(ax, az) >= 16;

                if (centerPlatform || cardinalBridge || outerRing) {
                    Material floorMat =
                            (ax == 7 || az == 7 || Math.max(ax, az) == 16)
                                    ? Material.POLISHED_BLACKSTONE_BRICKS
                                    : (ax <= 1 || az <= 1)
                                            ? Material.POLISHED_BASALT
                                            : Material.DEEPSLATE_BRICKS;
                    set(x, FLOOR, z, floorMat);
                } else {
                    set(x, FLOOR - 3, z, Material.BLACKSTONE);
                    set(
                            x,
                            FLOOR - 2,
                            z,
                            (x + z) % 2 == 0 ? Material.MAGMA_BLOCK : Material.SHROOMLIGHT);
                    set(
                            x,
                            FLOOR - 1,
                            z,
                            (ax + az) % 2 == 0
                                    ? Material.ORANGE_STAINED_GLASS
                                    : Material.RED_STAINED_GLASS);
                }
            }
        }

        // Tall central pillars for Wall Slam + trench & corner jump pads.
        for (int sx : new int[] {-1, 1}) {
            for (int sz : new int[] {-1, 1}) {
                for (int y = 1; y <= 6; y++) {
                    Material pillar =
                            y == 3 || y == 6
                                    ? Material.CRYING_OBSIDIAN
                                    : Material.POLISHED_BLACKSTONE_BRICKS;
                    set(sx * 5, FLOOR + y, sz * 5, pillar);
                }
                // Trench recovery pads.
                placeJumpPad(sx * 11, FLOOR - 1, sz * 11);
                placeJumpPad(sx * 12, FLOOR - 1, sz * 11);
                placeJumpPad(sx * 11, FLOOR - 1, sz * 12);
                placeJumpPad(sx * 12, FLOOR - 1, sz * 12);

                // Outer walkway jump pads.
                placeJumpPad(sx * 18, FLOOR, sz * 18);
                placeJumpPad(sx * 19, FLOOR, sz * 18);
                placeJumpPad(sx * 18, FLOOR, sz * 19);
                placeJumpPad(sx * 19, FLOOR, sz * 19);
            }
        }
    }

    private void buildBambooGardens() {
        for (int x = -HALF; x <= HALF; x++) {
            for (int z = -HALF; z <= HALF; z++) {
                int ax = Math.abs(x);
                int az = Math.abs(z);
                boolean walkway = ax <= 2 || az <= 2 || Math.abs(ax - az) <= 1;
                boolean shallowPond = ax >= 11 && ax <= 15 && az >= 11 && az <= 15 && !walkway;
                if (shallowPond) {
                    set(x, FLOOR - 2, z, Material.SEA_LANTERN);
                    set(x, FLOOR - 1, z, Material.LIGHT_BLUE_STAINED_GLASS);
                    continue;
                }
                Material mat;
                if (ax <= 2 || az <= 2) {
                    mat = (ax == 0 || az == 0) ? Material.OAK_PLANKS : Material.BAMBOO_PLANKS;
                } else if (Math.abs(ax - az) <= 1) {
                    mat = Material.MOSSY_STONE_BRICKS;
                } else {
                    mat = (x + z) % 3 == 0 ? Material.MOSSY_COBBLESTONE : Material.MOSS_BLOCK;
                }
                set(x, FLOOR, z, mat);
            }
        }

        // Low cover walls, bamboo pillars, and corner jump pads.
        for (int sx : new int[] {-1, 1}) {
            for (int sz : new int[] {-1, 1}) {
                for (int d = 4; d <= 7; d++) {
                    set(sx * 10, FLOOR + 1, sz * d, Material.MOSSY_STONE_BRICKS);
                    set(sx * 10, FLOOR + 2, sz * d, Material.BAMBOO_MOSAIC);
                    set(sx * d, FLOOR + 1, sz * 10, Material.MOSSY_STONE_BRICKS);
                    set(sx * d, FLOOR + 2, sz * 10, Material.BAMBOO_MOSAIC);
                }
                for (int y = 1; y <= 4; y++) {
                    set(sx * 6, FLOOR + y, sz * 6, Material.BAMBOO_BLOCK);
                }
                placeJumpPad(sx * 17, FLOOR, sz * 17);
                placeJumpPad(sx * 18, FLOOR, sz * 17);
                placeJumpPad(sx * 17, FLOOR, sz * 18);
                placeJumpPad(sx * 18, FLOOR, sz * 18);
            }
        }
    }

    private void buildVoidIslands() {
        for (int x = -HALF; x <= HALF; x++) {
            for (int z = -HALF; z <= HALF; z++) {
                int ax = Math.abs(x);
                int az = Math.abs(z);

                boolean center = ax <= 7 && az <= 7;
                boolean cardinalSat =
                        (ax >= 12 && ax <= 22 && az <= 7) || (az >= 12 && az <= 22 && ax <= 7);
                boolean cardinalBridge =
                        (ax >= 8 && ax <= 11 && az <= 1) || (az >= 8 && az <= 11 && ax <= 1);
                boolean cornerIsland = ax >= 13 && ax <= 19 && az >= 13 && az <= 19;
                boolean cornerBridge =
                        (ax >= 15 && ax <= 16 && az >= 8 && az <= 12)
                                || (az >= 15 && az <= 16 && ax >= 8 && ax <= 12);

                if (!(center || cardinalSat || cardinalBridge || cornerIsland || cornerBridge)) {
                    continue;
                }

                Material mat = Material.END_STONE_BRICKS;
                if (cardinalBridge || cornerBridge) {
                    mat = Material.SMOOTH_QUARTZ;
                } else if (ax == 7 || az == 7 || ax == 22 || az == 22 || ax == 19 || az == 19) {
                    mat = Material.PURPUR_BLOCK;
                }
                set(x, FLOOR, z, mat);
            }
        }

        for (int sx : new int[] {-1, 1}) {
            for (int sz : new int[] {-1, 1}) {
                for (int y = 1; y <= 3; y++) {
                    set(sx * 5, FLOOR + y, sz * 5, Material.PURPUR_PILLAR);
                }
                placeJumpPad(sx * 16, FLOOR, sz * 16);
                placeJumpPad(sx * 17, FLOOR, sz * 16);
                placeJumpPad(sx * 16, FLOOR, sz * 17);
                placeJumpPad(sx * 17, FLOOR, sz * 17);
            }
        }
        for (int side : new int[] {-1, 1}) {
            for (int offset = -1; offset <= 1; offset++) {
                placeJumpPad(side * 12, FLOOR, offset);
                placeJumpPad(offset, FLOOR, side * 12);
            }
        }
    }

    private void applySlipperyFloor() {
        for (int x = -HALF; x <= HALF; x++) {
            for (int z = -HALF; z <= HALF; z++) {
                Block floor = world.getBlockAt(x, FLOOR, z);
                Block above = world.getBlockAt(x, FLOOR + 1, z);
                if (!floor.isSolid()
                        || !above.isPassable()
                        || floor.getType() == Material.SLIME_BLOCK
                        || floor.getType() == Material.BARRIER) {
                    continue;
                }
                if (Math.abs(x) % 2 == 0 || Math.abs(z) % 2 == 0) {
                    floor.setType(Material.PACKED_ICE, false);
                }
            }
        }
    }

    private void placeJumpPad(int x, int y, int z) {
        set(x, y, z, Material.SLIME_BLOCK);
        jumpPads.add(new BlockPos(x, y, z));
    }

    private void set(int x, int y, int z, Material material) {
        world.getBlockAt(x, y, z).setType(material, false);
    }
}
