package me.petr1furious.potatominigames.games.uhc;

import java.util.Random;

public final class UhcZoneCheck {
    private static final int WIDTH = 513;
    private static final int GRACE = 60;
    private static final int LIMIT = 300;
    private static final double SHRINK_END = 276;
    private static final double EPSILON = 1e-9;

    public static void main(String[] args) {
        UhcZone.Frame initial = new UhcZone.Frame(0, 0, WIDTH);
        for (long seed = 0; seed < 16; seed++) {
            UhcZone zone = UhcZone.plan(WIDTH, GRACE, LIMIT, new Random(seed));
            UhcZone replay = UhcZone.plan(WIDTH, GRACE, LIMIT, new Random(seed));
            UhcZone.Frame previous = initial;
            for (int tick = -1; tick <= (LIMIT + 1) * 4; tick++) {
                double seconds = tick / 4d;
                UhcZone.Frame frame = zone.at(seconds);
                check(frame.equals(replay.at(seconds)), "The same seed must replay every frame");
                check(frame.width() >= 1, "A border must never shrink below one block");
                if (seconds <= GRACE) {
                    check(frame.equals(initial), "The border must not move during grace");
                } else if (seconds < SHRINK_END) {
                    double fraction = (seconds - GRACE) / (SHRINK_END - GRACE);
                    close(frame.width(), WIDTH - (WIDTH - 1) * fraction, "Linear shrink");
                } else {
                    check(frame.width() == 1, "The border must reach exactly one block");
                    check(frame.equals(zone.at(SHRINK_END)), "The final frame must stay fixed");
                }
                checkNested(previous, frame);
                previous = frame;
            }
        }

        UhcZone zone = UhcZone.plan(WIDTH, GRACE, LIMIT, new Random(7));
        double legSeconds = (SHRINK_END - GRACE) / 4;
        UhcZone.Frame finalFrame = zone.at(LIMIT);
        check(finalFrame.x() != 0 && finalFrame.z() != 0, "The border must drift on both axes");
        check(
                !finalFrame.equals(UhcZone.plan(WIDTH, GRACE, LIMIT, new Random(8)).at(LIMIT)),
                "Changing the seed must alter the path");
        check(
                Math.abs(zone.at(GRACE + legSeconds).x() - finalFrame.x() / 4) > EPSILON,
                "The border must be able to change course between legs");
        for (int leg = 0; leg < 4; leg++) {
            double start = GRACE + leg * legSeconds;
            UhcZone.Frame from = zone.at(start);
            UhcZone.Frame to = zone.at(start + legSeconds);
            UhcZone.Frame mid = zone.at(start + legSeconds / 2);
            close(mid.x(), (from.x() + to.x()) / 2, "Linear X drift within a leg");
            close(mid.z(), (from.z() + to.z()) / 2, "Linear Z drift within a leg");
        }

        UhcZone shortZone = UhcZone.plan(2, 0, 1, new Random(42));
        close(shortZone.at(.45).width(), 1.5, "Fractions of a second must not truncate");
        check(shortZone.at(.9).width() == 1, "Even a short window must reach one block");
        System.out.println(
                "UHC zone: seeded nested drift, linear shrink and one-block finale passed");
    }

    private static void checkNested(UhcZone.Frame parent, UhcZone.Frame child) {
        double allowance = (parent.width() - child.width()) / 2 + EPSILON;
        check(Math.abs(child.x() - parent.x()) <= allowance, "An X edge moved outward");
        check(Math.abs(child.z() - parent.z()) <= allowance, "A Z edge moved outward");
    }

    private static void close(double actual, double expected, String message) {
        check(Math.abs(actual - expected) <= EPSILON, message);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
