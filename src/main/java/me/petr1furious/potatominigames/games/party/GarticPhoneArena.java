package me.petr1furious.potatominigames.games.party;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.structure.Structure;
import org.bukkit.util.BlockVector;
import org.bukkit.util.BoundingBox;

import java.util.*;

/** One private build plot per player, with a protected walkway around it. */
final class GarticPhoneArena {
    private static final int SIDE = 27, HEIGHT = 50, BASE = 81;
    private static final int LEFT = -3, FRONT = -8, FAR = SIDE + 2;
    private static final int SPACING = 48;

    private final World world;
    private final Map<UUID, Location> origins = new LinkedHashMap<>();

    GarticPhoneArena(World world, List<UUID> roster) {
        this.world = world;
        for (int i = 0; i < roster.size(); i++)
            origins.put(
                    roster.get(i), new Location(world, (i % 4) * SPACING, BASE, (i / 4) * SPACING));
    }

    void build() {
        for (Location c : origins.values())
            for (int x = LEFT; x <= FAR; x++)
                for (int z = FRONT; z <= FAR; z++) {
                    int wx = c.getBlockX() + x, wz = c.getBlockZ() + z;
                    world.getBlockAt(wx, BASE - 1, wz)
                            .setType(
                                    onPlot(x, z)
                                            ? Material.LIGHT_BLUE_CONCRETE
                                            : Material.SMOOTH_QUARTZ,
                                    false);
                    // Skylight reaches the floor even at the full build height.
                    world.getBlockAt(wx, BASE + HEIGHT, wz).setType(Material.GLASS, false);
                    if (x == LEFT || x == FAR || z == FRONT || z == FAR)
                        for (int y = BASE; y < BASE + HEIGHT; y++)
                            world.getBlockAt(wx, y, wz).setType(Material.WHITE_CONCRETE, false);
                }
    }

    private static boolean onPlot(int x, int z) {
        return x >= 0 && x < SIDE && z >= 0 && z < SIDE;
    }

    Location spawn(UUID id) {
        return origins.get(id).clone().add(SIDE / 2.0, 0, -3.5);
    }

    boolean inside(UUID id, Location location) {
        Location c = origins.get(id);
        if (c == null || !world.equals(location.getWorld())) return false;
        double x = location.getX() - c.getX(), z = location.getZ() - c.getZ();
        return x >= LEFT + 1
                && x < FAR
                && z >= FRONT + 1
                && z < FAR
                && location.getY() >= BASE
                && location.getY() < BASE + HEIGHT;
    }

    boolean editable(UUID id, Block block) {
        Location c = origins.get(id);
        if (c == null || !world.equals(block.getWorld())) return false;
        int x = block.getX() - c.getBlockX(), z = block.getZ() - c.getBlockZ();
        return onPlot(x, z) && block.getY() >= BASE && block.getY() < BASE + HEIGHT;
    }

    UUID owner(Block block) {
        for (UUID id : origins.keySet()) if (editable(id, block)) return id;
        return null;
    }

    Structure capture(UUID id) {
        Structure snapshot = Bukkit.getStructureManager().createStructure();
        Location c = origins.get(id);
        // The same structure is placed up to twelve times per reveal. Omit empty upper layers.
        int height = 1;
        for (int x = 0; x < SIDE; x++)
            for (int z = 0; z < SIDE; z++)
                for (int y = HEIGHT - 1; y >= height; y--)
                    if (world.getType(c.getBlockX() + x, BASE + y, c.getBlockZ() + z)
                            != Material.AIR) {
                        height = y + 1;
                        break;
                    }
        BoundingBox plot =
                new BoundingBox(
                        c.getX(), BASE, c.getZ(), c.getX() + SIDE, BASE + HEIGHT, c.getZ() + SIDE);
        for (Entity entity : world.getNearbyEntities(plot)) {
            if (!(entity instanceof Player))
                height = Math.max(height, entity.getLocation().getBlockY() - BASE + 1);
        }
        // Native structure capture excludes players and retains entity data relative to the origin.
        snapshot.fill(c, new BlockVector(SIDE, Math.min(height, HEIGHT), SIDE), true);
        return snapshot;
    }

    void show(UUID id, Structure snapshot) {
        Location c = origins.get(id);
        // Include the walkway, since entities can move off the plot between turns.
        BoundingBox room =
                new BoundingBox(
                        c.getX() + LEFT + 1,
                        BASE,
                        c.getZ() + FRONT + 1,
                        c.getX() + FAR,
                        BASE + HEIGHT,
                        c.getZ() + FAR);
        for (Entity entity : world.getNearbyEntities(room)) {
            if (!(entity instanceof Player)) entity.remove();
        }
        for (int x = 0; x < SIDE; x++)
            for (int y = BASE; y < BASE + HEIGHT; y++)
                for (int z = 0; z < SIDE; z++) {
                    int wx = c.getBlockX() + x, wz = c.getBlockZ() + z;
                    if (world.getType(wx, y, wz) != Material.AIR)
                        world.getBlockAt(wx, y, wz).setType(Material.AIR, false);
                }
        if (snapshot != null)
            snapshot.place(c, true, StructureRotation.NONE, Mirror.NONE, 0, 1f, new Random(0));
    }
}
