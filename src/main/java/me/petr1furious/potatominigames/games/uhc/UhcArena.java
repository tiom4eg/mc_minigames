package me.petr1furious.potatominigames.games.uhc;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.List;

/** A raised sandstone amphitheatre centered at (0, 0) in a dedicated void world. */
final class UhcArena {
    static final int WIDTH = 48;
    private static final int FLOOR = 80;
    private static final int CHAMFER = 37;
    private static final double SPAWN_RADIUS = 19;

    private UhcArena() {}

    /** Builds the arena before returning evenly spaced spawns in roster order. */
    static List<Location> build(World world, int count) {
        int half = WIDTH / 2;
        for (int x = -half; x < half; x++) {
            double dx = Math.abs(x + .5);
            for (int z = -half; z < half; z++) {
                double dz = Math.abs(z + .5);
                if (dx + dz > CHAMFER) continue;

                int top = FLOOR + terrace(dx * dx + dz * dz);
                for (int y = FLOOR; y < top; y++) set(world, x, y, z, Material.SANDSTONE);
                set(world, x, top, z, paving(dx, dz, top));

                if (dx > half - 1 || dz > half - 1 || dx + dz >= CHAMFER - 1) {
                    for (int y = top + 1; y < FLOOR + 7; y++) {
                        set(world, x, y, z, Material.SANDSTONE);
                    }
                    set(world, x, FLOOR + 7, z, Material.CUT_SANDSTONE);
                } else if (cover(dx, dz)) {
                    set(world, x, top + 1, z, Material.CUT_SANDSTONE);
                    set(world, x, top + 2, z, Material.CUT_SANDSTONE);
                    set(world, x, top + 3, z, Material.CHISELED_SANDSTONE);
                }
            }
        }

        double spawnY = FLOOR + terrace(SPAWN_RADIUS * SPAWN_RADIUS) + 1;
        List<Location> spawns = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double angle = 2 * Math.PI * i / count;
            spawns.add(
                    new Location(
                            world,
                            SPAWN_RADIUS * Math.sin(angle),
                            spawnY,
                            -SPAWN_RADIUS * Math.cos(angle),
                            (float) Math.toDegrees(angle),
                            0));
        }
        return spawns;
    }

    private static int terrace(double radiusSquared) {
        if (radiusSquared >= 21 * 21) return 3;
        if (radiusSquared >= 17 * 17) return 2;
        if (radiusSquared >= 14 * 14) return 1;
        return 0;
    }

    private static Material paving(double dx, double dz, int top) {
        if (dx + dz <= 3) return Material.CHISELED_SANDSTONE;
        if (dx < 1 || dz < 1) return Material.CUT_SANDSTONE;
        return top == FLOOR ? Material.SANDSTONE : Material.SMOOTH_SANDSTONE;
    }

    private static boolean cover(double dx, double dz) {
        // Short pillars break sight lines while leaving the axial aisles and spawn ring open.
        if (dx >= 5 && dx < 7 && dz >= 5 && dz < 7) return true;
        double along = Math.max(dx, dz);
        double across = Math.min(dx, dz);
        return along >= 10 && along < 12 && across >= 1 && across < 3;
    }

    private static void set(World world, int x, int y, int z, Material material) {
        world.getBlockAt(x, y, z).setType(material, false);
    }
}
