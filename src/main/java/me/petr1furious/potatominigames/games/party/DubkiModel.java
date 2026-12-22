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

    static List<Part> cookie() {
        var m = new DubkiModel();
        m.box(BROWN_TERRACOTTA, 0, 1.11, 0, 1.96, 1.24, .43);
        m.box(BROWN_TERRACOTTA, 0, 1.11, 0, 1.23, 1.95, .42);
        m.box(BROWN_TERRACOTTA, 0, 1.11, 0, 1.68, 1.68, .41);
        m.box(ORANGE_TERRACOTTA, 0, 1.11, 0, 1.81, 1.12, .46);
        m.box(ORANGE_TERRACOTTA, 0, 1.11, 0, 1.13, 1.81, .47);
        m.box(ORANGE_TERRACOTTA, 0, 1.11, 0, 1.53, 1.53, .48);
        m.tilt(DARK_OAK_PLANKS, -.48, 1.42, 0, .32, .21, .51, .32);
        m.tilt(DARK_OAK_PLANKS, .26, 1.61, 0, .27, .32, .52, -.33);
        m.tilt(DARK_OAK_PLANKS, .54, 1.02, 0, .27, .23, .53, .18);
        m.tilt(DARK_OAK_PLANKS, -.05, .99, 0, .22, .25, .54, -.24);
        m.tilt(DARK_OAK_PLANKS, -.48, .71, 0, .28, .24, .55, .17);
        m.tilt(DARK_OAK_PLANKS, .19, .53, 0, .27, .23, .56, -.43);
        return m.parts;
    }

    static List<Part> parcel() {
        var m = new DubkiModel();
        m.box(OAK_PLANKS, 0, .86, 0, 2.14, 1.72, 1.86);
        m.box(SPRUCE_PLANKS, 0, 1.58, 0, 2.18, .31, 1.9);
        m.box(YELLOW_TERRACOTTA, 0, .89, 0, .33, 1.78, 1.97);
        m.box(YELLOW_TERRACOTTA, 0, .9, 0, 2.22, 1.8, .35);
        for (int s : List.of(-1, 1)) {
            m.tilt(WHITE_CONCRETE, .62 * s, 1.07, .961 * s, .67, .41, .06, -.11 * s);
            for (int i = 0; i < 4; i++)
                m.box(BLACK_CONCRETE, (.44 + .11 * i) * s, 1.06, .999 * s, .05, .21, .03);
            m.box(RED_CONCRETE, 1.12 * s, .82, .51, .06, .57, .12);
            m.box(RED_CONCRETE, 1.12 * s, 1.03, .51, .06, .12, .33);
        }
        return m.parts;
    }

    static List<Part> roach(boolean red) {
        var m = new DubkiModel();
        var jersey = red ? RED_CONCRETE : LIGHT_BLUE_CONCRETE;
        m.box(BROWN_TERRACOTTA, 0, .61, -.14, 1.18, .57, 1.9);
        m.box(jersey, 0, .89, -.25, 1.19, .36, 1.37);
        m.box(WHITE_CONCRETE, 0, 1.08, -.25, .21, .05, 1.37);
        m.box(BLACK_TERRACOTTA, 0, .72, .87, 1.07, .79, .78);
        for (int s : List.of(-1, 1)) {
            m.tilt(BLACK_CONCRETE, s * .64, 1.48, .94, .088, 1.33, .1, -s * .57);
            m.box(jersey, s, 2.03, .94, .17, .2, .19);
            m.box(WHITE_CONCRETE, .29 * s, .98, 1.23, .48, .57, .2);
            m.box(BLACK_CONCRETE, .24 * s, .99, 1.35, .17, .27, .08);
            m.box(GRAY_CONCRETE, .67 * s, .78, -.71, .35, .37, 1.04);
            m.box(ORANGE_CONCRETE, .67 * s, .78, -1.29, .26, .27, .25);
            for (double z : List.of(-.71, -.06, .59))
                m.tilt(BLACK_CONCRETE, s * .78, .33, z, .15, .98, .13, s * .91);
        }
        return m.parts;
    }

    static List<Part> camera() {
        var m = new DubkiModel();
        for (int s : List.of(-1, 1))
            m.tilt(GRAY_CONCRETE, s * .55, .86, 0, .19, 1.99, .21, -s * .53);
        m.box(BLACK_CONCRETE, 0, 1, 0, .24, 2, .26);
        m.box(BLACK_CONCRETE, 0, 2.46, 0, 3.51, 1.92, .82);
        m.box(GRAY_CONCRETE, 0, 2.47, 0, 3.24, 1.63, .93);
        m.box(BLACK_CONCRETE, -.25, 2.48, 0, 1.61, 1.54, 1.12);
        m.box(CYAN_CONCRETE, -.25, 2.48, 0, 1.31, 1.26, 1.27);
        m.box(BLACK_CONCRETE, -.25, 2.48, 0, 1.04, .99, 1.34);
        m.box(SEA_LANTERN, -.47, 2.71, 0, .28, .26, 1.38);
        m.box(RED_CONCRETE, 1.15, 2.96, 0, .33, .32, 1.11);
        m.box(SEA_LANTERN, 1.15, 2.45, 0, .64, .28, 1.08);
        return m.parts;
    }

    static List<Part> letter() {
        var m = new DubkiModel();
        m.box(WHITE_CONCRETE, 0, 1.14, 0, 1.68, 1.05, .29);
        for (int s : List.of(-1, 1)) {
            m.tilt(RED_CONCRETE, .41 * s, 1.41, 0, .99, .11, .33, s * .54);
            m.tilt(WHITE_CONCRETE, 1.11 * s, 1.48, 0, .93, .26, .18, s * .54);
            m.tilt(WHITE_CONCRETE, 1.03 * s, 1.15, 0, .78, .26, .19, s * .36);
            m.tilt(WHITE_CONCRETE, .92 * s, .89, 0, .56, .19, .2, s * .17);
        }
        m.tilt(RED_CONCRETE, 0, 1.13, 0, .45, .45, .37, .78);
        m.box(YELLOW_CONCRETE, 0, 1.14, 0, .23, .23, .41);
        return m.parts;
    }

    static List<Part> roller() {
        var m = new DubkiModel();
        m.box(OAK_PLANKS, 0, 1.95, 0, 33.2, 2.1, 1.14);
        m.box(BIRCH_PLANKS, 0, 1.95, 0, 33.15, 1.57, 1.72);
        m.box(OAK_PLANKS, 0, 1.95, 0, 33.13, 1.04, 2.1);
        for (int s : List.of(-1, 1)) {
            m.box(DARK_OAK_PLANKS, s * 17.51, 1.95, 0, 1.9, .7, .7);
            m.box(RED_CONCRETE, s * 16.44, 1.95, 0, .38, 2.17, 1.23);
            m.box(RED_CONCRETE, s * 16.44, 1.95, 0, .4, 1.23, 2.17);
            for (int i = -3; i <= 3; i++)
                m.tilt(ORANGE_CONCRETE, 4 * i, 1.95, s * 1.08, .52, 1.14, .09, -.41);
        }
        return m.parts;
    }

    static List<Part> noodles() {
        var m = new DubkiModel();
        m.box(WHITE_CONCRETE, 0, .36, 0, 2.17, .63, 2.17);
        m.box(RED_CONCRETE, 0, 1.18, 0, 2.43, 1.22, 2.43);
        m.box(WHITE_CONCRETE, 0, 1.88, 0, 2.71, .24, 2.71);
        m.box(ORANGE_CONCRETE, 0, 2.01, 0, 2.46, .11, 2.46);
        for (int s : List.of(-1, 1)) {
            m.box(YELLOW_CONCRETE, 0, 1.17, s * 1.24, 1.65, .62, .085);
            m.box(YELLOW_CONCRETE, s * 1.24, 1.17, 0, .085, .62, 1.65);
            m.tilt(BIRCH_PLANKS, .74 + s * .26, 2.97, .02, .13, 2.86, .14, -.48 + .09 * s);
        }
        for (int i = 0; i < 4; i++)
            m.tilt(
                    YELLOW_CONCRETE,
                    -.75 + i * .28,
                    2.31,
                    -.36,
                    .18,
                    .69,
                    .21,
                    i % 2 == 0 ? -.22 : .22);
        m.tilt(YELLOW_CONCRETE, -.32, 2.66, -.36, 1.21, .17, .19, .22);
        return m.parts;
    }

    static List<Part> button(int phase) {
        var m = new DubkiModel();
        m.box(BLACK_CONCRETE, 0, .22, 0, 3.28, .44, 3.28);
        m.box(IRON_BLOCK, 0, .47, 0, 3.02, .19, 3.02);
        m.box(GRAY_CONCRETE, 0, .59, 0, 2.82, .21, 2.82);
        var cap =
                switch (phase) {
                    case 0 -> RED_CONCRETE;
                    case 1 -> ORANGE_CONCRETE;
                    case 2 -> LIME_CONCRETE;
                    default -> GREEN_CONCRETE;
                };
        double height = phase == 3 ? .11 : .87;
        m.box(cap, 0, .69 + height / 2, 0, 2.61, height, 2.18);
        m.box(cap, 0, .69 + height / 2, 0, 2.17, height + .012, 2.6);
        m.box(WHITE_CONCRETE, -.84, .7 + height, -.53, .14, .04, .74);
        return m.parts;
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
