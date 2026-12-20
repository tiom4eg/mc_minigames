package me.petr1furious.potatominigames.games.uhc;

import java.util.random.RandomGenerator;

/** A sequence of nested, drifting square world borders, held still during grace and at the end. */
final class UhcZone {
    private static final int LEGS = 4;
    private static final double SHRINK_FRACTION = .9;

    record Frame(double x, double z, double width) {}

    private final int graceSeconds;
    private final double shrinkSeconds;
    private final Frame[] frames;

    private UhcZone(int graceSeconds, double shrinkSeconds, Frame[] frames) {
        this.graceSeconds = graceSeconds;
        this.shrinkSeconds = shrinkSeconds;
        this.frames = frames;
    }

    static UhcZone plan(int width, int graceSeconds, int limitSeconds, RandomGenerator random) {
        double widthPerLeg = (width - 1d) / LEGS;
        Frame[] frames = new Frame[LEGS + 1];
        frames[0] = new Frame(0, 0, width);
        for (int i = 1; i <= LEGS; i++) {
            Frame previous = frames[i - 1];
            // An axis can drift by at most half the width lost in this leg. This keeps
            // each edge inside its parent, including during interpolation.
            frames[i] =
                    new Frame(
                            previous.x() + (random.nextDouble() - .5) * widthPerLeg,
                            previous.z() + (random.nextDouble() - .5) * widthPerLeg,
                            1 + widthPerLeg * (LEGS - i));
        }
        return new UhcZone(graceSeconds, (limitSeconds - graceSeconds) * SHRINK_FRACTION, frames);
    }

    Frame at(double seconds) {
        if (seconds <= graceSeconds) return frames[0];
        double progress = (seconds - graceSeconds) / shrinkSeconds * LEGS;
        if (progress >= LEGS) return frames[LEGS];
        int leg = (int) progress;
        double fraction = progress - leg;
        Frame from = frames[leg];
        if (fraction == 0) return from;
        Frame to = frames[leg + 1];
        return new Frame(
                lerp(from.x(), to.x(), fraction),
                lerp(from.z(), to.z(), fraction),
                lerp(from.width(), to.width(), fraction));
    }

    private static double lerp(double from, double to, double fraction) {
        return from + (to - from) * fraction;
    }
}
