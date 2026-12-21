package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;

import static org.bukkit.Material.*;

import org.bukkit.Material;
import org.bukkit.World;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Central courtyard with a sprint lane between each pair of neighbouring oaks. */
final class DubkiArena {
    static final int FLOOR = 80;
    // Keep the entire start in one chunk. Only this chunk is needed for the initial teleports.
    private static final int ORIGIN = 8;
    static final double CENTER = ORIGIN + .5;
    private static final List<Material> STRIPES =
            List.of(CYAN_CONCRETE, BLUE_CONCRETE, ORANGE_CONCRETE, MAGENTA_CONCRETE);
    private static final List<Material> LIGHTS =
            List.of(VERDANT_FROGLIGHT, SEA_LANTERN, SHROOMLIGHT, PEARLESCENT_FROGLIGHT);

    private record ChunkPos(int x, int z) {}

    private record Cell(int x, int y, int z) {
        ChunkPos chunk() {
            return new ChunkPos((x + ORIGIN) >> 4, (z + ORIGIN) >> 4);
        }
    }

    private final Scenery court;
    private final Map<Cell, Material> tiles = new LinkedHashMap<>();
    private final Iterator<Map.Entry<Cell, Material>> pending;

    static Scenery in(World world) {
        return Scenery.in(world).at(ORIGIN, FLOOR, ORIGIN);
    }

    DubkiArena(Scenery court, DubkiLayout layout) {
        this.court = court;
        build(
                (x, y, z, tile) -> {
                    if (y == 0 && Math.abs(x) <= 4 && Math.abs(z) <= 4) court.put(x, y, z, tile);
                    else tiles.put(new Cell(x, y, z), tile);
                },
                layout);
        pending = tiles.entrySet().iterator();
    }

    CompletableFuture<Void> preload(World world) {
        var loads =
                tiles.keySet().stream()
                        .map(Cell::chunk)
                        .distinct()
                        .map(chunk -> world.getChunkAtAsync(chunk.x(), chunk.z(), true))
                        .toArray(CompletableFuture[]::new);
        return CompletableFuture.allOf(loads).orTimeout(45, TimeUnit.SECONDS);
    }

    boolean buildSlice(int budget) {
        for (int i = 0; i < budget && pending.hasNext(); i++) {
            var entry = pending.next();
            var at = entry.getKey();
            court.put(at.x(), at.y(), at.z(), entry.getValue());
        }
        return !pending.hasNext();
    }

    static Point spawn(int index, int count) {
        double angle = 2 * Math.PI * index / count + Math.PI / 4;
        return new Point(3.25 * Math.cos(angle), 3.25 * Math.sin(angle));
    }

    static void build(Scenery court, DubkiLayout layout) {
        for (int x = -18; x <= 18; x++)
            for (int z = -18; z <= 18; z++) court.put(x, 0, z, tile(Math.abs(x), Math.abs(z)));
        for (int side = 0; side < 4; side++) {
            var facing = court.turn(side);
            var stripe = STRIPES.get(side);
            dorm(facing, side, stripe);
            corner(facing);
            if (!layout.oaks.contains(Site.values()[side])) stands(facing);
        }
        for (Site site : layout.oaks) {
            int side = site.ordinal();
            var center = layout.center(site);
            int x = (int) center.x(), z = (int) center.z();
            var stripe = STRIPES.get(side);
            tree(court, layout, site);
            // Two coloured cables lead out of the plaza, including the two diagonal runs.
            for (int sign : List.of(-1, 1)) {
                int dx = (int) Math.round(2 * sign * z / Math.hypot(x, z));
                int dz = (int) Math.round(-2 * sign * x / Math.hypot(x, z));
                court.line(dx, 0, dz, x + dx, 0, z + dz, stripe);
            }
            signal(court, layout, site, 0);
        }
        for (Point boost : layout.boosts) {
            var pad = court.at((int) boost.x(), 0, (int) boost.z());
            pad.box(-1, 0, -1, 1, 0, 1, GOLD_BLOCK);
            pad.line(-1, 0, 0, 1, 0, 0, HONEYCOMB_BLOCK);
            pad.line(0, 0, -1, 0, 0, 1, HONEYCOMB_BLOCK);
            for (int sign : List.of(-1, 1)) {
                pad.put(sign * 2, 0, 0, OCHRE_FROGLIGHT);
                pad.put(0, 0, sign * 2, OCHRE_FROGLIGHT);
            }
        }
        for (Site site : layout.pads) {
            boolean hub = site == Site.HUB;
            var center = layout.center(site);
            var pad = court.at((int) center.x(), 0, (int) center.z());
            int radius = hub ? 3 : 4;
            for (int x = -radius; x <= radius; x++)
                for (int z = -radius; z <= radius; z++) {
                    int d = x * x + z * z;
                    if (!layout.covers(site, new Point(x + center.x(), z + center.z()))) continue;
                    Material block = hub ? WAXED_CUT_COPPER : SMOOTH_QUARTZ;
                    if (d == 0 || (!hub && d == 5 && Math.abs(x) == 1)) block = SEA_LANTERN;
                    else if (d == 1 || d == 8) block = hub ? GOLD_BLOCK : LIGHT_BLUE_TERRACOTTA;
                    pad.put(x, 0, z, block);
                }
            rim(court, layout, site, hub ? WAXED_EXPOSED_CUT_COPPER : LIME_CONCRETE);
        }
    }

    static void rim(Scenery court, DubkiLayout layout, Site site, Material color) {
        boolean hub = site == Site.HUB;
        var center = layout.center(site);
        int r = hub ? 3 : 4;
        for (int x = -r; x <= r; x++)
            for (int z = -r; z <= r; z++) {
                int d = x * x + z * z;
                if (d >= (hub ? 5 : 12) && d <= (hub ? 9 : 18))
                    court.put(x + (int) center.x(), 0, z + (int) center.z(), color);
            }
    }

    private static Material tile(int x, int z) {
        int lane = Math.min(x, z), far = Math.max(x, z);
        if (lane == 0 && far % 3 == 0) return SEA_LANTERN;
        if (lane == 1 && far < 8) return POLISHED_DEEPSLATE;
        if (far == 18) return POLISHED_BLACKSTONE_BRICKS;
        if (far + lane > 23 || far >= 16)
            return (x * 3 + z * 7) % 5 == 0 ? MOSS_BLOCK : GRASS_BLOCK;
        if (lane >= 3 && Math.abs(x + z - 12) <= 2)
            return lane == far ? SMOOTH_STONE : POLISHED_ANDESITE;
        if (lane == far || (lane == 3 && far <= 7)) return WAXED_OXIDIZED_CUT_COPPER;
        return (x + 2 * z) % 4 == 0 ? STONE_BRICKS : ANDESITE;
    }

    static void tree(Scenery court, DubkiLayout layout, Site site) {
        int side = site.ordinal();
        var trunk = layout.trunk(site);
        oak(court.at((int) trunk.x(), 0, (int) trunk.z()).turn(side), side, STRIPES.get(side));
    }

    private static void oak(Scenery tree, int side, Material stripe) {
        tree.box(-1, 1, -1, 1, 6, 1, OAK_WOOD);
        tree.box(0, 5, -1, 1, 10, 0, OAK_LOG);
        for (int s : List.of(-1, 1)) {
            tree.line(s, 1, 0, s * 3, 1, -1, DARK_OAK_WOOD);
            tree.line(s, 4, 0, s * 4, 7, 1, OAK_WOOD);
            tree.line(s, 6, 0, s * 3, 9, -2, OAK_WOOD);
            tree.at(s * 4, 8, 1).shell(3, 2, 3, OAK_LEAVES);
            tree.at(s * 3, 10, -1).shell(3, 2, 3, AZALEA_LEAVES);
            tree.line(s * 4, 5, 1, s * 4, 6, 1, DARK_OAK_FENCE);
            tree.put(s * 4, 4, 1, SHROOMLIGHT);
            tree.put(s, 2, 1, SEA_LANTERN);
            tree.put(s, 3, 1, stripe);
        }
        tree.at(0, 11, 0).shell(4, 3, 4, side % 2 == 0 ? FLOWERING_AZALEA_LEAVES : OAK_LEAVES);
        tree.at(0, 9, 3).shell(4, 2, 2, OAK_LEAVES);
        tree.box(0, 1, 1, 0, 3, 1, CHISELED_COPPER);
        tree.put(0, 2, 1, LIME_STAINED_GLASS);
        tree.put(0, 2, 0, SEA_LANTERN);
    }

    /** The dot and three arches mirror the signal meter on the scoreboard. */
    static void signal(Scenery court, DubkiLayout layout, Site site, int bars) {
        Point center = layout.center(site);
        var sign = court.at((int) center.x(), 0, (int) center.z()).turn(site.ordinal());
        sign.put(0, 5, 0, bars > 0 ? SEA_LANTERN : RED_CONCRETE);
        for (int i = 1; i <= 3; i++) {
            Material light = bars > i ? SEA_LANTERN : POLISHED_BLACKSTONE;
            sign.line(-i, 5 + 2 * i, 0, i, 5 + 2 * i, 0, light);
            for (int side : List.of(-1, 1)) sign.put(side * (i + 1), 4 + 2 * i, 0, light);
        }
    }

    private static void stands(Scenery side) {
        // Keep unused ends recognisably different from a disabled server.
        side.box(-8, 1, -17, 8, 1, -12, MOSS_BLOCK);
        for (int row = 0; row < 3; row++) {
            int z = -13 - 2 * row;
            side.box(-6, 1, z, 6, row + 1, z, SMOOTH_STONE);
            side.line(-6, row + 2, z, 6, row + 2, z, SPRUCE_SLAB);
        }
        for (int x : List.of(-7, 7)) {
            side.line(x, 2, -17, x, 2, -12, AZALEA_LEAVES);
            side.put(x, 2, -12, OCHRE_FROGLIGHT);
        }
    }

    private static void corner(Scenery side) {
        // Raised garden pockets and benches behind the fast lane, no obstacles on the tangent.
        var c = side.at(14, 0, -14);
        c.box(-2, 1, -2, 2, 1, 2, BRICKS);
        c.box(-1, 2, -1, 1, 2, 1, AZALEA_LEAVES);
        c.line(0, 1, 0, 0, 6, 0, POLISHED_BLACKSTONE_WALL);
        c.put(0, 7, 0, OCHRE_FROGLIGHT);
        c.put(0, 8, 0, DEEPSLATE_TILE_SLAB);
        for (int i = -1; i <= 1; i++) {
            c.put(i, 1, 3, SPRUCE_SLAB);
            c.put(-3, 1, i, SPRUCE_SLAB);
        }
        for (int i = -14; i <= 14; i++) {
            int y = 9 + (i * i) / 50;
            side.put(i, y, -18, DARK_OAK_FENCE);
            if (i % 4 == 0) side.put(i, y - 1, -18, OCHRE_FROGLIGHT);
        }
        for (int s : List.of(-1, 1)) side.line(s * 14, 12, -18, s * 14, 12, -21, DARK_OAK_FENCE);
    }

    private static void dorm(Scenery side, int wing, Material stripe) {
        side.box(-19, 1, -19, 19, 2, -19, DEEPSLATE_BRICKS);
        side.box(-19, 3, -19, 19, 5, -19, LIGHT_BLUE_STAINED_GLASS);
        side.box(-19, 3, -19, 19, 3, -19, WAXED_WEATHERED_CUT_COPPER);
        for (int i = -18; i <= 18; i += 6) {
            side.line(i, 1, -19, i, 5, -19, STONE_BRICKS);
            side.put(i, 4, -19, OCHRE_FROGLIGHT);
        }
        side.box(-23, 0, -23, 23, 0, -20, GRASS_BLOCK);
        // Recessed windows alternate lit rooms, cool computer light and unlit rooms.
        for (int bay = -4; bay <= 4; bay++) {
            int floors = Math.abs(bay) >= 3 ? 5 : 3 + wing % 2;
            int depth = Math.abs(bay) >= 3 ? -21 : -23;
            var wall = side.at(bay * 5, 0, depth);
            for (int floor = 0; floor < floors; floor++) {
                var unit = wall.at(0, 1 + 4 * floor, 0);
                int room = Math.floorMod(wing * 7 + bay * 11 + floor * 13 + floor * bay, 9);
                unit.box(-2, 0, 0, 2, 3, 0, Math.abs(bay) >= 3 ? BRICKS : LIGHT_GRAY_TERRACOTTA);
                unit.line(-2, 0, 1, -2, 3, 1, SMOOTH_QUARTZ);
                unit.line(-1, 0, 1, 2, 0, 1, SMOOTH_STONE);
                unit.box(
                        -1,
                        1,
                        0,
                        1,
                        2,
                        0,
                        room < 4
                                ? GRAY_STAINED_GLASS
                                : room == 4 ? LIGHT_BLUE_STAINED_GLASS : ORANGE_STAINED_GLASS);
                unit.box(
                        -1,
                        1,
                        -1,
                        1,
                        2,
                        -1,
                        room < 4 ? DEEPSLATE_TILES : room == 4 ? SEA_LANTERN : SHROOMLIGHT);
                unit.line(1, 1, 0, 1, 2, 0, room % 3 == 0 ? stripe : GRAY_CONCRETE);
                if (room % 3 == 1) unit.line(-1, 1, 1, 1, 1, 1, BLACK_STAINED_GLASS);
                if (room == 5) unit.put(2, 2, 1, IRON_BLOCK);
            }
            int roof = floors * 4 + 1;
            wall.line(-2, roof, 1, 2, roof, 1, stripe);
            wall.box(-2, roof + 1, -1, 2, roof + 1, 1, DEEPSLATE_TILES);
            if (Math.abs(bay) == 3) {
                wall.box(-1, roof + 2, 0, 1, roof + 3, 1, GRAY_CONCRETE);
                wall.line(0, roof + 4, 0, 0, roof + 7, 0, IRON_BARS);
                wall.put(0, roof + 8, 0, REDSTONE_BLOCK);
                wall.put(1, roof + 3, 1, LIGHTS.get(wing));
            }
            if (Math.abs(bay) == 2) {
                wall.box(-2, 0, 1, -2, roof, 1, stripe);
                wall.box(3 * Integer.signum(bay), 1, 0, 3 * Integer.signum(bay), roof, 2, BRICKS);
            }
        }
    }
}
