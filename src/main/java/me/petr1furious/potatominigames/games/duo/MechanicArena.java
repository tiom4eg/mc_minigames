package me.petr1furious.potatominigames.games.duo;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;

import java.util.ArrayList;
import java.util.List;

final class MechanicArena {
    private static final int Y = 80;
    private static final int CONTROLS = 12;
    private final TextDisplay[][] keys = new TextDisplay[2][CONTROLS];
    private static final String[] OPERATIONS = {"↶", "?", "✓"};
    private final World world;
    private final int offset;
    private final List<TextDisplay> labels = new ArrayList<>();

    MechanicArena(World world, int offset) {
        this.world = world;
        this.offset = offset;
    }

    private int center(int side) {
        return offset + (side == 0 ? -4 : 4);
    }

    Location spawn(int side) {
        return new Location(world, center(side) + .5, Y + 1, 2.5, 180, -6);
    }

    void build() {
        for (int side = 0; side < 2; side++) {
            int mid = center(side);
            for (int x = -4; x <= 4; x++)
                for (int z = -2; z <= 4; z++) {
                    boolean edge = Math.abs(x) == 4 || z == -2 || z == 4;
                    put(
                            mid + x,
                            0,
                            z,
                            Math.abs(x) == 2 ? Material.CUT_COPPER : Material.POLISHED_DEEPSLATE);
                    put(
                            mid + x,
                            6,
                            z,
                            Math.abs(x) == 2 ? Material.SEA_LANTERN : Material.TINTED_GLASS);
                    if (edge)
                        for (int y = 1; y <= 5; y++) {
                            Material m =
                                    y == 1 || y == 5
                                            ? Material.CUT_COPPER
                                            : Material.DEEPSLATE_TILES;
                            if (Math.abs(x) == 4 && z == 1 && y > 1 && y < 5)
                                m = Material.OCHRE_FROGLIGHT;
                            put(mid + x, y, z, m);
                        }
                }
            for (int key = 0; key < CONTROLS; key++) {
                int x = mid + column(key), y = row(key);
                keys[side][key] =
                        world.spawn(
                                new Location(world, x + .5, Y + y + .24, -.97),
                                TextDisplay.class,
                                label -> {
                                    label.setPersistent(false);
                                    label.setBrightness(new Display.Brightness(15, 15));
                                    label.setShadowed(true);
                                    var transform = label.getTransformation();
                                    transform.getScale().set(1.62f);
                                    label.setTransformation(transform);
                                });
                labels.add(keys[side][key]);
            }
        }
    }

    private void put(int x, int y, int z, Material material) {
        world.getBlockAt(x, Y + y, z).setType(material, false);
    }

    private static int column(int key) {
        return key < 9 ? key % 3 - 1 : key == MechanicRound.SUBMIT ? 2 : -2;
    }

    private static int row(int key) {
        return key < 9 ? 4 - key / 3 : key == MechanicRound.UNDO ? 3 : 2;
    }

    int key(int side, Block block) {
        if (!world.equals(block.getWorld()) || block.getZ() != -2) return -1;
        for (int key = 0; key < CONTROLS; key++) {
            if (column(key) == block.getX() - center(side) && row(key) == block.getY() - Y)
                return key;
        }
        return -1;
    }

    private Material surface(MechanicPanel panel, boolean mechanic, int key) {
        if (key == MechanicRound.SUBMIT) return Material.GREEN_CONCRETE;
        if (key == MechanicRound.HELP) return Material.BLUE_CONCRETE;
        if (key == MechanicRound.UNDO) return Material.ORANGE_CONCRETE;
        if (panel.lit(mechanic, key)) return Material.LIME_CONCRETE;
        return switch (panel.kind) {
            case MASK, MATRIX, RELAYS -> Material.BLACK_CONCRETE;
            case CLOCK -> Material.MAGENTA_CONCRETE;
            default -> mechanic ? Material.CYAN_CONCRETE : Material.WAXED_CUT_COPPER;
        };
    }

    void update(MechanicRound game, long tick) {
        MechanicPanel panel = game.panel();
        for (int side = 0; side < 2; side++) {
            boolean mechanic = side == game.mechanic();
            int mid = center(side);
            for (int i = 0; i < MechanicRound.PANELS; i++) {
                Block lamp = world.getBlockAt(mid + (i < 4 ? -3 : 3), Y + 4 - i % 4, -2);
                Material color =
                        i < game.solved()
                                ? Material.SEA_LANTERN
                                : i == game.solved() ? Material.GOLD_BLOCK : Material.GRAY_CONCRETE;
                if (lamp.getType() != color) lamp.setType(color, false);
            }
            for (int k = 0; k < CONTROLS; k++) {
                String label = k < 9 ? panel.key(mechanic, k, tick) : OPERATIONS[k - 9];
                var material =
                        label.isEmpty() ? Material.DEEPSLATE_TILES : surface(panel, mechanic, k);
                Block b = world.getBlockAt(mid + column(k), Y + row(k), -2);
                if (b.getType() != material) b.setType(material, false);
                keys[side][k].text(Component.text(label, NamedTextColor.WHITE));
            }
        }
    }

    void clock(MechanicRound game, long tick) {
        for (int side = 0; side < 2; side++)
            keys[side][4].text(
                    Component.text(
                            game.panel().key(side == game.mechanic(), 4, tick),
                            NamedTextColor.WHITE));
    }

    void close() {
        labels.forEach(TextDisplay::remove);
        labels.clear();
    }
}
