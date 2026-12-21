package me.petr1furious.potatominigames.games.party;

import static org.bukkit.Material.*;

import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;

/** Local dimensions in blocks, front facing +Z. All pieces share a single pivot at ground level. */
final class DubkiModel {
    record Part(
            Material tile,
            double x,
            double y,
            double z,
            double width,
            double height,
            double depth,
            double roll) {}

    private final List<Part> parts = new ArrayList<>();

    private void box(Material tile, double x, double y, double z, double w, double h, double d) {
        tilt(tile, x, y, z, w, h, d, 0);
    }

    private void tilt(
            Material tile,
            double x,
            double y,
            double z,
            double w,
            double h,
            double d,
            double angle) {
        parts.add(new Part(tile, x, y, z, w, h, d, angle));
    }

    static List<Part> van() {
        var m = new DubkiModel();
        m.box(BLACK_CONCRETE, 0, .72, 0, 3.12, .43, 4.56);
        m.box(GRAY_CONCRETE, 0, 1.7, -.52, 3.16, 2.18, 3.5);
        m.box(BLACK_CONCRETE, 0, 1.16, 1.73, 3.12, 1.04, 1.05);
        m.box(BLACK_CONCRETE, 0, 2.81, -.55, 3.23, .18, 3.55);
        m.box(LIGHT_BLUE_STAINED_GLASS, 0, 2.15, 1.24, 2.89, .95, .18);
        m.box(BLACK_CONCRETE, 0, 2.15, 1.35, .1, .93, .07);
        m.box(SMOOTH_STONE, 0, .63, 2.31, 3.33, .27, .23);
        m.box(POLISHED_BLACKSTONE, 0, 1.09, 2.29, 1.53, .58, .11);
        m.box(IRON_BLOCK, 0, 1.09, 2.36, 1.27, .09, .02);
        m.box(BLACK_CONCRETE, 0, 2.98, .63, 2.05, .21, .53);
        m.box(RED_CONCRETE, -.54, 3.14, .63, .94, .27, .49);
        m.box(BLUE_CONCRETE, .54, 3.14, .63, .94, .27, .49);
        for (int s : List.of(-1, 1)) {
            m.box(WHITE_CONCRETE, 1.59 * s, 1.55, -.51, .05, .36, 3.47);
            m.box(CYAN_TERRACOTTA, 1.59 * s, 2.17, .62, .06, .76, 1.02);
            m.box(BLACK_CONCRETE, 1.72 * s, 1.96, 1.28, .32, .39, .21);
            m.box(OCHRE_FROGLIGHT, 1.14 * s, 1.19, 2.29, .57, .36, .13);
            m.box(REDSTONE_BLOCK, 1.23 * s, 1.1, -2.29, .3, .56, .08);
            for (int w : List.of(-1, 1)) {
                m.box(BLACK_CONCRETE, 1.44 * s, .5, 1.51 * w, .54, .98, 1);
                m.box(POLISHED_ANDESITE, 1.73 * s, .5, 1.51 * w, .05, .46, .46);
            }
        }
        return m.parts;
    }

    static List<Part> dean() {
        var m = new DubkiModel();
        // Tiny yellow scooter and a very large academic hat.
        m.box(YELLOW_CONCRETE, 0, .29, 0, .51, .18, 1.64);
        m.box(IRON_BLOCK, 0, .93, .75, .14, 1.57, .14);
        m.box(BLACK_CONCRETE, 0, 1.66, .75, 1.36, .14, .17);
        m.box(SEA_LANTERN, 0, 1.52, .84, .31, .31, .17);
        m.box(BLACK_CONCRETE, 0, .21, -.82, .23, .42, .42);
        m.box(BLACK_CONCRETE, 0, .21, .86, .23, .42, .42);
        m.box(BLUE_TERRACOTTA, 0, .7, -.13, .52, .66, .66);
        m.box(BLACK_CONCRETE, 0, 1.35, -.13, .96, 1.07, .66);
        m.box(WHITE_CONCRETE, 0, 1.65, .22, .39, .43, .06);
        m.box(RED_CONCRETE, 0, 1.51, .285, .15, .57, .075);
        m.box(SMOOTH_SANDSTONE, 0, 2.22, 0, .98, .92, .86);
        m.box(TERRACOTTA, 0, 2.1, .52, .19, .33, .27);
        m.box(BLACK_CONCRETE, 0, 2.72, 0, 1.55, .13, 1.55);
        m.box(BLACK_CONCRETE, 0, 2.84, 0, .91, .18, .91);
        m.box(GOLD_BLOCK, .69, 2.5, 0, .08, .54, .09);
        m.box(GOLD_BLOCK, .69, 2.23, 0, .16, .2, .16);
        m.box(BLACK_CONCRETE, 0, 2.3, .49, .78, .08, .1);
        for (int s : List.of(-1, 1)) {
            m.box(WHITE_WOOL, .49 * s, 2.39, -.17, .18, .51, .58);
            m.box(BLACK_CONCRETE, .245 * s, 2.29, .46, .36, .29, .12);
            m.box(LIGHT_BLUE_CONCRETE, .245 * s, 2.29, .535, .24, .17, .035);
            m.tilt(WHITE_WOOL, .26 * s, 2.49, .46, .41, .09, .14, .24 * s);
            m.box(BLACK_CONCRETE, .49 * s, 1.57, .31, .23, .27, .8);
            m.box(SMOOTH_SANDSTONE, .49 * s, 1.62, .73, .245, .245, .245);
        }
        return m.parts;
    }

    static List<Part> goose() {
        var m = new DubkiModel();
        m.box(WHITE_CONCRETE, 0, .56, -.12, .84, .61, 1.22);
        m.box(WHITE_WOOL, 0, .81, -.75, .43, .25, .45);
        m.box(WHITE_CONCRETE, 0, 1.15, .36, .36, 1.13, .36);
        m.box(WHITE_WOOL, 0, 1.72, .43, .61, .53, .61);
        m.box(ORANGE_CONCRETE, 0, 1.64, .91, .4, .16, .46);
        m.box(RED_TERRACOTTA, 0, 1.46, 1.14, .71, .24, .51);
        m.box(BIRCH_PLANKS, 0, 1.46, 1.17, .67, .12, .48);
        m.box(GOLD_BLOCK, -.18, 1.46, 1.17, .09, .27, .53);
        for (int s : List.of(-1, 1)) {
            m.box(ORANGE_CONCRETE, .23 * s, .18, -.11, .09, .32, .1);
            m.box(ORANGE_CONCRETE, .23 * s, .075, .03, .28, .12, .41);
            m.tilt(WHITE_WOOL, .54 * s, .68, -.15, .44, .17, .74, .56 * s);
            m.box(BLACK_CONCRETE, .25 * s, 1.78, .69, .13, .14, .14);
            m.tilt(BLACK_CONCRETE, .24 * s, 1.9, .74, .18, .045, .06, .46 * s);
        }
        return m.parts;
    }

    static List<Part> ad(boolean fled) {
        var m = new DubkiModel();
        m.box(BLACK_CONCRETE, 0, 1.72, 0, 2.19, 2.19, .28);
        m.box(RED_CONCRETE, 0, 1.72, 0, 2.06, 2.06, .33);
        for (int s : List.of(-1, 1)) {
            m.tilt(WHITE_CONCRETE, 0, 1.72, 0, 1.98, .35, .39 + s * .01, s * Math.PI / 4);
            if (fled) {
                m.tilt(BLACK_CONCRETE, .53 * s, .43, 0, .17, .84, .2, .42 * s);
                m.box(YELLOW_CONCRETE, .76 * s, .14, 0, .49, .25, .41);
            }
        }
        return m.parts;
    }

    static List<Part> bin() {
        var m = new DubkiModel();
        m.box(LIME_TERRACOTTA, 0, .2, 0, 2.19, .35, 2.19);
        m.box(BLACK_CONCRETE, 0, 1.03, 0, 2.09, .17, 2.09);
        for (int s : List.of(-1, 1)) {
            m.box(GREEN_CONCRETE, 1.14 * s, .94, 0, .21, 1.81, 2.47);
            m.box(GREEN_CONCRETE, 0, .94, 1.14 * s, 2.08, 1.81, .21);
            m.box(LIME_CONCRETE, 1.19 * s, 1.83, 0, .28, .27, 2.67);
            m.box(LIME_CONCRETE, 0, 1.83, 1.19 * s, 2.12, .27, .28);
            m.box(WHITE_CONCRETE, 0, .87, 1.26 * s, .24, .83, .055);
            m.box(WHITE_CONCRETE, 0, .87, 1.26 * s, .83, .24, .075);
        }
        return m.parts;
    }
}
