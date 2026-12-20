package me.petr1furious.potatominigames.games.uhc;

import me.petr1furious.potatominigames.core.team.TeamColor;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

public final class UhcTeamsCheck {
    private UhcTeamsCheck() {}

    public static void main(String[] args) {
        int scenarios = 0;
        for (int a = 0; a <= 3; a++) {
            for (int b = 0; b <= 3; b++) {
                for (int c = 0; c <= 3; c++) {
                    for (int d = 0; d <= 3; d++) {
                        int[] fixed = {a, b, c, d};
                        for (int remaining = 0; remaining <= 6; remaining++) {
                            int total = a + b + c + d + remaining;
                            if (total < 2) continue;
                            int expected = best(fixed.clone(), remaining, 0);
                            int[] actual = UhcTeams.sizes(fixed, total);
                            require(
                                    actual == null
                                            ? expected == Integer.MAX_VALUE
                                            : score(actual) == expected,
                                    "Not an optimal assignment for "
                                            + Arrays.toString(fixed)
                                            + " + "
                                            + remaining);
                            if (actual != null) {
                                require(Arrays.stream(actual).sum() == total, "Lost players");
                                for (int i = 0; i < fixed.length; i++)
                                    require(actual[i] >= fixed[i], "Moved a voter");
                            }
                            scenarios++;
                        }
                    }
                }
            }
        }
        List<UUID> roster = IntStream.range(0, 19).mapToObj(i -> new UUID(0, i + 1)).toList();
        Map<UUID, TeamColor> picks = new LinkedHashMap<>();
        for (int i = 0; i < 4; i++) picks.put(roster.get(i), TeamColor.RED);
        picks.put(roster.get(4), TeamColor.BLUE);
        picks.put(new UUID(9, 9), TeamColor.WHITE); // An absent voter does not count.
        var balanced = UhcTeams.balance(roster, picks);
        require(balanced.size() == roster.size(), "Every player gets one color");
        for (UUID id : roster)
            if (picks.containsKey(id))
                require(balanced.get(id) == picks.get(id), "Preserve chosen wool");
        require(
                UhcTeams.balance(roster.subList(0, 4), picks).isEmpty(),
                "Reject a match with only one opted-in team");
        require(
                UhcTeams.balance(roster.subList(0, 1), picks).get(roster.getFirst())
                        == TeamColor.RED,
                "Solo practice keeps its color");
        System.out.println(
                "UHC team balance: "
                        + scenarios
                        + " exhaustive small-roster cases, live roster and color invariants"
                        + " passed");
        var settings = UhcSettings.read("0", "5", "256", true, true, "arena");
        require(
                settings.equals(UhcSettings.from(settings.options()))
                        && settings.graceSeconds() == 0
                        && settings.limitSeconds() == 300
                        && settings.width() == 256
                        && settings.cutClean()
                        && settings.timber()
                        && settings.finalMode() == UhcSettings.FinalMode.ARENA,
                "Non-default lobby settings reach the match");
        invalid(() -> UhcSettings.read("4", "5", "256", false, false, "shrink"));
        invalid(() -> UhcSettings.read("0", "5", "1", false, false, "shrink"));
        invalid(() -> UhcSettings.read("0", "5", "1000", false, false, "unknown"));
        System.out.println(
                "UHC settings: minimum prep, two-minute PvP floor, arena flags, invalid sizes and"
                        + " finale IDs passed");
    }

    private static int best(int[] sizes, int remaining, int index) {
        if (index == sizes.length) return remaining == 0 ? score(sizes) : Integer.MAX_VALUE;
        int result = Integer.MAX_VALUE;
        for (int add = 0; add <= remaining; add++) {
            sizes[index] += add;
            result = Math.min(result, best(sizes, remaining - add, index + 1));
            sizes[index] -= add;
        }
        return result;
    }

    private static int score(int[] sizes) {
        int min = Integer.MAX_VALUE, max = 0, teams = 0;
        for (int size : sizes) {
            if (size == 0) continue;
            teams++;
            min = Math.min(min, size);
            max = Math.max(max, size);
        }
        return teams < 2 ? Integer.MAX_VALUE : (max - min) * (sizes.length + 1) - teams;
    }

    private static void invalid(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Invalid match settings were accepted");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
