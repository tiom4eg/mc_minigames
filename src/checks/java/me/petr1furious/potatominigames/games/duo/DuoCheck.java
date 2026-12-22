package me.petr1furious.potatominigames.games.duo;

import me.petr1furious.potatominigames.i18n.I18n;

import org.bukkit.Material;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;

public final class DuoCheck {
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        var game = new DuoGame();
        require(game.modes().size() == 5 && game.modeGroups().isEmpty(), "Five direct queues");
        var players =
                java.util.stream.IntStream.range(0, 41)
                        .mapToObj(n -> new java.util.UUID(0, n))
                        .toList();
        var icons = new HashSet<Material>();
        for (String mode : game.modes()) {
            boolean coop = List.of("kitchen", "mechanic").contains(mode);
            boolean bridges = mode.equals("bridges");
            require(game.standaloneMode(mode) == bridges, "Only Bridges is in the main menu");
            require(
                    game.sessionKey(mode).equals(game.sessionKey("cut")) != bridges,
                    "Separate Bridges match");
            var teams = game.newLineup(mode);
            require(
                    game.canonicalMode(mode + "_4").equals(mode) && game.maxPlayers(mode) == 0,
                    "Merged queues");
            for (int i = 0; i < players.size(); i++)
                require(
                        teams.auto(players.get(i)) == (coop ? i / 2 : bridges ? i % 2 : i),
                        "Automatic teams");
            require(teams.ready(), "Ready");
            if (coop) {
                require(
                        teams.roster(players, 0).size() == 40
                                && teams.roster(players, 5).size() == 4,
                        "Exclude singles");
                require(!teams.pick(players.getLast(), 0), "Third player refused");
                teams.remove(players.get(1));
                require(teams.auto(players.getLast()) == 0, "Fill gap");
            } else {
                for (var id : players) require(teams.pick(id, 0), "No team size limit");
                require(!teams.ready(), "One team must wait");
            }
            require(
                    icons.add(game.icon(mode)) && game.icon(mode) != game.icon(),
                    "Distinct icon " + mode);
            var round = (DuoSession) game.createSession(null, mode);
            if (mode.equals("mechanic")) {
                require(
                        !round.timedOut(0)
                                && !round.timedOut(480 * 20L)
                                && !round.timedOut(3600 * 20L)
                                && round.roundProgress() == 0f,
                        "Mechanic tracks tasks without a deadline");
            } else {
                long limit = round.durationSeconds() * 20L;
                require(
                        limit > 0
                                && !round.timedOut(limit - 1)
                                && round.timedOut(limit)
                                && round.roundProgress() == 1f,
                        "Keep the countdown and exact deadline for " + mode);
            }
            require(
                    round.title.equals(
                            I18n.tr("duo.menu.title." + mode)
                                    .color(net.kyori.adventure.text.format.NamedTextColor.AQUA)),
                    "Mode routing " + mode);
            require(
                    round.arePlayersFriendly(null, null)
                            == List.of("mechanic", "kitchen").contains(mode),
                    "Co-op only " + mode);
            for (var locale : List.of(Locale.ENGLISH, Locale.forLanguageTag("ru"))) {
                for (var label :
                        List.of(
                                game.modeTitle(mode),
                                game.groupedModeTitle(mode),
                                game.description(mode))) {
                    String text = I18n.plain(label, locale);
                    require(
                            !text.isBlank() && !text.contains("potatominigames."),
                            "Missing translation " + mode);
                }
            }
        }
    }
}
