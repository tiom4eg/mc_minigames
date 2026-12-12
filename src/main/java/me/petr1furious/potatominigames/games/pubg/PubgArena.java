package me.petr1furious.potatominigames.games.pubg;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Leaves;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.Random;

/** A deterministic battle-royale island built incrementally into a disposable void world. */
public final class PubgArena {
    private static final int CENTER_X = 0;
    private static final int CENTER_Z = 0;
    private static final int FULL_RADIUS = 112;
    private static final int COMPACT_RADIUS = 56;
    private static final int BASE_Y = 72;
    private static final int EDGE_MARGIN = 8;
    private final World world;
    private final int radius;
    private final int buildRadius;
    private final List<Location> lootSpots = new ArrayList<>();

    private PubgArena(World world, int radius) {
        this.world = world;
        this.radius = radius;
        this.buildRadius = radius + EDGE_MARGIN;
    }

    /**
     * Time-sliced builder. Call {@link #step()} once per server tick; it writes blocks until its
     * approximately 3.5 ms budget is spent. The builder and resulting world must stay on the main
     * server thread.
     */
    public static final class Builder {
        private static final long STEP_BUDGET_NANOS = 3_500_000L;
        private final long seed;
        private final PubgArena arena;
        private final Queue<Placement> pending = new ArrayDeque<>();
        private final Random treeRandom;
        private int stage;
        private int x;
        private int z;
        private boolean structuresQueued;
        private final boolean compact;

        public Builder(World world, long seed, boolean compact) {
            this.seed = seed;
            this.compact = compact;
            this.arena = new PubgArena(world, compact ? COMPACT_RADIUS : FULL_RADIUS);
            this.x = -arena.buildRadius;
            this.z = -arena.buildRadius;
            this.treeRandom = new Random(seed ^ 0x31a7b49dL);
        }

        /** Returns true when every terrain, tree, landmark and structure block has been placed. */
        public boolean step() {
            long deadline = System.nanoTime() + STEP_BUDGET_NANOS;
            do {
                if (!pending.isEmpty()) {
                    Placement placement = pending.remove();
                    arena.write(placement.x, placement.y, placement.z, placement.material);
                } else if (stage == 0) {
                    terrainColumn();
                } else if (stage == 1) {
                    treeCandidate();
                } else if (stage == 2) {
                    if (!structuresQueued) {
                        arena.generateLandmarks(seed, compact);
                        arena.generateSettlements(seed, pending, compact);
                        structuresQueued = true;
                    }
                    stage = 3;
                } else {
                    return true;
                }
            } while (System.nanoTime() < deadline);
            return stage == 3 && pending.isEmpty();
        }

        /** Obtain the completed arena after step() first returns true. */
        public PubgArena finish() {
            if (stage != 3 || !pending.isEmpty()) {
                throw new IllegalStateException("PUBG arena build is not finished");
            }
            return arena;
        }

        private void terrainColumn() {
            int surface = arena.surfaceAt(seed, x, z);
            Material top = surface < BASE_Y + 1 ? Material.SAND : Material.GRASS_BLOCK;
            arena.write(x, surface - 2, z, Material.STONE);
            arena.write(x, surface - 1, z, Material.DIRT);
            arena.write(x, surface, z, top);
            if (surface < BASE_Y - 1) {
                arena.write(x, surface + 1, z, Material.WATER);
                arena.write(x, surface, z, Material.SAND);
            }
            z++;
            if (z > arena.buildRadius) {
                z = -arena.buildRadius;
                x++;
            }
            if (x > arena.buildRadius) {
                stage = 1;
                x = -arena.buildRadius + 4;
                z = -arena.buildRadius + 4;
            }
        }

        private void treeCandidate() {
            if (x >= arena.buildRadius - 4) {
                stage = 2;
                return;
            }
            if (z >= arena.buildRadius - 4) {
                z = -arena.buildRadius + 4;
                x += 5;
                return;
            }
            int tx = x;
            int tz = z;
            z += 5;
            if (treeRandom.nextDouble() < .18
                    && Math.abs(tx) + Math.abs(tz) > 20
                    && !nearSettlement(tx, tz, 16, compact)) {
                int y = arena.surfaceAt(seed, tx, tz);
                if (y >= BASE_Y) arena.tree(tx, y + 1, tz, treeRandom.nextInt(3), pending);
            }
        }
    }

    public List<Location> lootSpots() {
        return List.copyOf(lootSpots);
    }

    public Location center() {
        return new Location(world, CENTER_X + .5, BASE_Y + 19, CENTER_Z + .5);
    }

    public int radius() {
        return radius;
    }

    private void generateLandmarks(long seed, boolean compact) {
        int towerY = surfaceAt(seed, 0, 0) + 1;
        for (int y = towerY; y < towerY + 23; y++) {
            place(-2, y, -2, Material.IRON_BLOCK);
            place(2, y, -2, Material.IRON_BLOCK);
            place(-2, y, 2, Material.IRON_BLOCK);
            place(2, y, 2, Material.IRON_BLOCK);
            if (y % 4 == towerY % 4) {
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        if (Math.abs(x) == 2 || Math.abs(z) == 2)
                            place(x, y, z, Material.IRON_BLOCK);
                    }
                }
            }
        }
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) place(x, towerY + 23, z, Material.REDSTONE_LAMP);
        }
        if (compact) {
            // Low central stone enclosure gives cover while the four open gates keep routes
            // from each settlement into the middle clear.
            int y = surfaceAt(seed, 0, 0) + 1;
            for (int offset = -5; offset <= 5; offset++) {
                for (int dy = 1; dy <= 2; dy++) {
                    if (Math.abs(offset) != 0) {
                        place(offset, y + dy, -5, Material.COBBLESTONE);
                        place(offset, y + dy, 5, Material.COBBLESTONE);
                        place(-5, y + dy, offset, Material.COBBLESTONE);
                        place(5, y + dy, offset, Material.COBBLESTONE);
                    }
                }
            }
            cover(seed, -16, -19, Material.COBBLESTONE, true);
            cover(seed, 16, -19, Material.OAK_PLANKS, false);
            cover(seed, -16, 19, Material.OAK_PLANKS, false);
            cover(seed, 16, 19, Material.COBBLESTONE, true);
            return;
        }
        int beaconY = surfaceAt(seed, -73, 67) + 1;
        for (int y = beaconY; y < beaconY + 12; y++) place(-73, y, 67, Material.STRIPPED_BIRCH_LOG);
        for (int x = -75; x <= -71; x++) {
            for (int z = 65; z <= 69; z++) place(x, beaconY + 12, z, Material.ORANGE_WOOL);
        }
        // Stone shelves form a clear quarry landmark outside the eastern settlement.
        for (int x = 68; x < 91; x++) {
            for (int z = -25; z < -3; z++) {
                int ground = surfaceAt(seed, x, z);
                if (x < 74 || z < -18) {
                    for (int y = ground - 2; y <= ground; y++) place(x, y, z, Material.STONE);
                }
            }
        }
    }

    private void generateSettlements(long seed, Queue<Placement> pending, boolean compact) {
        Random random = new Random(seed ^ 0x75bcd15L);
        if (compact) {
            settlement(-28, 0, 3, seed, random);
            settlement(28, -24, 3, seed, random);
            settlement(28, 24, 3, seed, random);
        } else {
            settlement(-53, -48, 4, seed, random);
            settlement(52, -47, 4, seed, random);
            settlement(-52, 50, 4, seed, random);
            settlement(52, 51, 4, seed, random);
            settlement(0, -80, 3, seed, random);
            settlement(0, 80, 3, seed, random);
            house(-83, 2, seed, random, Material.SPRUCE_PLANKS, 9, 7);
            house(83, 8, seed, random, Material.BIRCH_PLANKS, 9, 9);
            house(14, 12, seed, random, Material.DARK_OAK_PLANKS, 11, 9);
        }
        pending.addAll(placements);
        placements.clear();
    }

    private final List<Placement> placements = new ArrayList<>();

    private void settlement(int cx, int cz, int count, long seed, Random random) {
        for (int i = 0; i < count; i++) {
            double radians = Math.toRadians(i * 360.0 / count);
            int x = cx + (int) Math.round(Math.cos(radians) * 15);
            int z = cz + (int) Math.round(Math.sin(radians) * 15);
            int w = 7;
            int d = 7;
            Material plank =
                    i % 3 == 0
                            ? Material.SPRUCE_PLANKS
                            : (i % 3 == 1 ? Material.OAK_PLANKS : Material.BIRCH_PLANKS);
            house(x, z, seed, random, plank, w, d);
        }
        int y = surfaceAt(seed, cx, cz) + 1;
        for (int x = cx - 2; x <= cx + 2; x++) {
            for (int z = cz - 2; z <= cz + 2; z++) {
                if (Math.abs(x - cx) == 2 || Math.abs(z - cz) == 2)
                    place(x, y, z, Material.COBBLESTONE);
            }
        }
        place(cx, y, cz, Material.WATER);
    }

    private void cover(long seed, int cx, int cz, Material material, boolean alongX) {
        int y = surfaceAt(seed, cx, cz) + 1;
        for (int offset : new int[] {-2, -1, 1, 2}) {
            int x = cx + (alongX ? offset : 0);
            int z = cz + (alongX ? 0 : offset);
            place(x, y, z, material);
            place(x, y + 1, z, material);
        }
        place(cx - (alongX ? 2 : 0), y + 2, cz - (alongX ? 0 : 2), material);
        place(cx + (alongX ? 2 : 0), y + 2, cz + (alongX ? 0 : 2), material);
    }

    private void house(
            int cx, int cz, long seed, Random random, Material plank, int width, int depth) {
        int y = surfaceAt(seed, cx, cz) + 1;
        Material log =
                plank == Material.SPRUCE_PLANKS
                        ? Material.SPRUCE_LOG
                        : (plank == Material.BIRCH_PLANKS ? Material.BIRCH_LOG : Material.OAK_LOG);
        Material roof =
                plank == Material.SPRUCE_PLANKS
                        ? Material.SPRUCE_PLANKS
                        : (plank == Material.BIRCH_PLANKS
                                ? Material.BIRCH_PLANKS
                                : Material.OAK_PLANKS);
        for (int dx = -width / 2; dx <= width / 2; dx++) {
            for (int dz = -depth / 2; dz <= depth / 2; dz++) {
                place(cx + dx, y, cz + dz, plank);
                for (int dy = 1; dy <= 4; dy++) {
                    boolean xWall = Math.abs(dx) == width / 2;
                    boolean zWall = Math.abs(dz) == depth / 2;
                    boolean southDoor = dx == 0 && dz == depth / 2;
                    Material block = xWall || zWall ? plank : Material.AIR;
                    if (southDoor && (dy == 1 || dy == 2)) block = Material.AIR;
                    else if ((xWall || zWall) && (dy == 1 || dy == 2) && random.nextInt(5) == 0)
                        block = Material.GLASS_PANE;
                    if ((xWall || zWall) && dy == 4) block = log;
                    place(cx + dx, y + dy, cz + dz, block);
                }
                place(cx + dx, y + 5, cz + dz, roof);
            }
        }
        place(cx, y, cz + depth / 2 + 1, Material.COBBLESTONE);
        // A shallow stepped path joins the level threshold to the natural terrain without a
        // cliff. Height changes by at most one block between rows, matching the terrain slope.
        int pathY = surfaceAt(seed, cx, cz);
        for (int step = 1; step <= 12; step++) {
            int dz = depth / 2 + step;
            int naturalY = surfaceAt(seed, cx, cz + dz);
            pathY += Integer.compare(naturalY, pathY);
            for (int dx = -1; dx <= 1; dx++) {
                int columnGround = surfaceAt(seed, cx + dx, cz + dz);
                for (int fillY = columnGround + 1; fillY < pathY; fillY++) {
                    place(cx + dx, fillY, cz + dz, Material.COBBLESTONE);
                }
                place(cx + dx, pathY, cz + dz, Material.COBBLESTONE);
                place(cx + dx, pathY + 1, cz + dz, Material.AIR);
                place(cx + dx, pathY + 2, cz + dz, Material.AIR);
            }
            if (pathY == naturalY) break;
        }
        place(cx + width / 2 - 1, y + 6, cz - depth / 2 + 1, Material.BRICKS);
        place(cx + width / 2 - 1, y + 7, cz - depth / 2 + 1, Material.CAMPFIRE);
        // Chest occupies the interior block beside the doorway; returned location points to it.
        int chestZ = cz + depth / 2 - 1;
        place(cx - 1, y + 1, chestZ, Material.CHEST);
        lootSpots.add(new Location(world, cx - .5, y + 1, chestZ + .5));
    }

    private void tree(int x, int y, int z, int extra, Queue<Placement> pending) {
        int height = 4 + extra;
        for (int dy = 0; dy < height; dy++) place(x, y + dy, z, Material.OAK_LOG);
        for (int dy = height - 2; dy <= height + 1; dy++) {
            int radius = dy == height + 1 ? 1 : 2;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.abs(dx) + Math.abs(dz) <= radius + 1 && !(dx == 0 && dz == 0))
                        place(x + dx, y + dy, z + dz, Material.OAK_LEAVES);
                }
            }
        }
        pending.addAll(placements);
        placements.clear();
    }

    private int surfaceAt(long seed, int x, int z) {
        // Smooth bilinear lattice noise; bounded cardinal slope stays below one block per
        // column, so the rounded terrain never has gaps or unjumpable vertical faces.
        double broad = interpolatedNoise(seed, x / 24.0, z / 24.0);
        double detail = interpolatedNoise(seed ^ 0x5deece66dL, x / 8.0, z / 8.0);
        double ridge =
                Math.max(0, 1.0 - Math.sqrt((double) x * x + (double) z * z) / (radius * 1.25));
        return BASE_Y + (int) Math.round(broad * 4 + detail + ridge * 3);
    }

    private static double interpolatedNoise(long seed, double x, double z) {
        int x0 = (int) Math.floor(x);
        int z0 = (int) Math.floor(z);
        double tx = smooth(x - x0);
        double tz = smooth(z - z0);
        double a = noise(seed, x0, z0) * (1 - tx) + noise(seed, x0 + 1, z0) * tx;
        double b = noise(seed, x0, z0 + 1) * (1 - tx) + noise(seed, x0 + 1, z0 + 1) * tx;
        return a * (1 - tz) + b * tz;
    }

    private static double smooth(double value) {
        return value * value * (3 - 2 * value);
    }

    private static double noise(long seed, int x, int z) {
        long n = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        n = (n ^ (n >>> 30)) * 0xBF58476D1CE4E5B9L;
        n = (n ^ (n >>> 27)) * 0x94D049BB133111EBL;
        n ^= n >>> 31;
        return ((n >>> 11) * 0x1.0p-53) * 2.0 - 1.0;
    }

    private static boolean nearSettlement(int x, int z, int distance, boolean compact) {
        if (compact) {
            int[][] centers = {{-28, 0}, {28, -24}, {28, 24}};
            for (int[] center : centers) {
                if (Math.abs(x - center[0]) < distance && Math.abs(z - center[1]) < distance)
                    return true;
            }
            return Math.abs(x) < 9 && Math.abs(z) < 9;
        }
        int[][] centers = {{-53, -48}, {52, -47}, {-52, 50}, {52, 51}, {0, -80}, {0, 80}};
        for (int[] center : centers) {
            if (Math.abs(x - center[0]) < distance && Math.abs(z - center[1]) < distance)
                return true;
        }
        return (Math.abs(x + 83) < distance && Math.abs(z) < distance)
                || (Math.abs(x - 83) < distance && Math.abs(z - 8) < distance)
                || (Math.abs(x - 14) < distance && Math.abs(z - 12) < distance);
    }

    private void place(int x, int y, int z, Material material) {
        placements.add(new Placement(x, y, z, material));
    }

    private void write(int x, int y, int z, Material material) {
        Block block = world.getBlockAt(x, y, z);
        if (material == Material.OAK_LEAVES) {
            Leaves leaves = (Leaves) Material.OAK_LEAVES.createBlockData();
            leaves.setPersistent(true);
            block.setBlockData(leaves, false);
        } else {
            block.setType(material, false);
        }
    }

    private record Placement(int x, int y, int z, Material material) {}
}
