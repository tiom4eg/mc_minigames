package me.petr1furious.potatominigames.games.uhc;

import me.petr1furious.potatominigames.core.team.TeamColor;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class UhcTeams {
    private static final TeamColor[] COLORS = TeamColor.values();

    private UhcTeams() {}

    /** Two or more teams, minimal range of nonempty sizes; ties keep more teams. */
    static Map<UUID, TeamColor> balance(List<UUID> roster, Map<UUID, TeamColor> votes) {
        var result = new LinkedHashMap<UUID, TeamColor>();
        int[] votesPerColor = new int[COLORS.length];
        for (UUID id : roster) {
            TeamColor vote = votes.get(id);
            if (vote == null) continue;
            result.put(id, vote);
            votesPerColor[vote.ordinal()]++;
        }
        int[] sizes = sizes(votesPerColor, roster.size());
        if (sizes == null) return Map.of();
        int color = 0;
        for (UUID player : roster) {
            if (result.containsKey(player)) continue;
            while (votesPerColor[color] == sizes[color]) color++;
            result.put(player, COLORS[color]);
            votesPerColor[color]++;
        }
        return result;
    }

    /** Feasibility for k teams with sizes in [low, high]: required sum <= total <= capacity. */
    static int[] sizes(int[] fixed, int total) {
        if (total == 1) {
            int[] sizes = fixed.clone();
            if (Arrays.stream(sizes).sum() == 0) sizes[0] = 1;
            return sizes;
        }
        int used = 0;
        int peak = 0;
        for (int count : fixed) {
            if (count > 0) used++;
            peak = Math.max(peak, count);
        }
        for (int spread = 0; spread < total; spread++) {
            for (int count = Math.min(fixed.length, total); count >= Math.max(2, used); count--) {
                for (int low = Math.max(1, peak - spread); low <= total / count; low++) {
                    int high = low + spread;
                    if (count * high < total) continue;
                    int need = (count - used) * low;
                    for (int votes : fixed) if (votes > 0) need += Math.max(low, votes);
                    if (need > total) continue;
                    int[] sizes = fixed.clone();
                    int empty = count - used;
                    for (int i = 0; i < sizes.length; i++) {
                        if (sizes[i] > 0) sizes[i] = Math.max(low, sizes[i]);
                        else if (empty > 0) {
                            sizes[i] = low;
                            empty--;
                        }
                    }
                    for (; need < total; need++) {
                        int smallest = -1;
                        for (int i = 0; i < sizes.length; i++) {
                            if (sizes[i] > 0 && (smallest < 0 || sizes[i] < sizes[smallest]))
                                smallest = i;
                        }
                        sizes[smallest]++;
                    }
                    return sizes;
                }
            }
        }
        return null;
    }
}
