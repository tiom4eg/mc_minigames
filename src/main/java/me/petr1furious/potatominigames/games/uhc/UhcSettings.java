package me.petr1furious.potatominigames.games.uhc;

import me.petr1furious.potatominigames.i18n.I18n;

import java.util.Map;

record UhcSettings(
        int graceSeconds,
        int limitSeconds,
        int width,
        boolean cutClean,
        boolean timber,
        FinalMode finalMode) {
    enum FinalMode {
        SHRINK,
        ARENA
    }

    static final int MAX_WIDTH = 3000;
    static final int MIN_WIDTH = 256;
    static final int MAX_GRACE_MINUTES = 90;
    static final int MIN_LIMIT_MINUTES = 5;
    static final int MAX_LIMIT_MINUTES = 120;
    static final int MIN_PVP_MINUTES = 2;
    static final UhcSettings DEFAULT =
            new UhcSettings(12 * 60, 45 * 60, 1000, false, false, FinalMode.SHRINK);

    static UhcSettings from(Map<String, String> options) {
        if (options.isEmpty()) return DEFAULT;
        return read(
                options.getOrDefault("grace", "12"),
                options.getOrDefault("limit", "45"),
                options.getOrDefault("width", "1000"),
                Boolean.parseBoolean(options.get("cutclean")),
                Boolean.parseBoolean(options.get("timber")),
                options.getOrDefault("final", "shrink"));
    }

    static UhcSettings read(
            String grace,
            String limit,
            String width,
            boolean cutClean,
            boolean timber,
            String finalMode) {
        int g = integer(grace, "grace", 0, MAX_GRACE_MINUTES);
        int l = integer(limit, "limit", MIN_LIMIT_MINUTES, MAX_LIMIT_MINUTES);
        int w = integer(width, "width", MIN_WIDTH, MAX_WIDTH);
        if (g > l - MIN_PVP_MINUTES) throw I18n.exception("uhc.pvp_window", MIN_PVP_MINUTES);
        FinalMode finale =
                switch (finalMode) {
                    case "shrink" -> FinalMode.SHRINK;
                    case "arena" -> FinalMode.ARENA;
                    default -> throw I18n.exception("core.preset.invalid_form");
                };
        return new UhcSettings(g * 60, l * 60, w, cutClean, timber, finale);
    }

    private static int integer(String raw, String field, int min, int max) {
        try {
            int n = Integer.parseInt(raw.strip());
            if (n >= min && n <= max) return n;
        } catch (NumberFormatException ignored) {
            // The same error covers an invalid number and an out-of-range one.
        }
        throw I18n.exception("uhc.range", I18n.tr("uhc.settings." + field), min, max);
    }

    String finaleId() {
        return finalMode == FinalMode.ARENA ? "arena" : "shrink";
    }

    Map<String, String> options() {
        return Map.of(
                "grace",
                Integer.toString(graceSeconds / 60),
                "limit",
                Integer.toString(limitSeconds / 60),
                "width",
                Integer.toString(width),
                "cutclean",
                Boolean.toString(cutClean),
                "timber",
                Boolean.toString(timber),
                "final",
                finaleId());
    }
}
