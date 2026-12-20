package me.petr1furious.potatominigames.core.game;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import io.papermc.paper.command.brigadier.CommandSourceStack;

import me.petr1furious.potatominigames.core.command.CommandFailure;
import me.petr1furious.potatominigames.core.team.TeamColor;
import me.petr1furious.potatominigames.core.team.TeamLineup;

import net.kyori.adventure.text.Component;

import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface Minigame {

    /** Also the command root, e.g. "bingo". */
    String id();

    /** Optional onboarding before queue membership changes. True defers this attempt. */
    default boolean beforeQueue(org.bukkit.entity.Player player, Runnable continueQueue) {
        return false;
    }

    /** A direct replay entry for private experiences without a public queue. */
    default String replayCommand(String mode) {
        return null;
    }

    Component displayName();

    /** Modes with the same key share one running match and its spectator queue. */
    default String sessionKey(String mode) {
        return id();
    }

    /** Top-level modes use their own name in queue messages and match announcements. */
    default boolean standaloneMode(String mode) {
        return false;
    }

    /** One queue per mode. Single modes are hidden unless showModes() is overridden. */
    default List<String> modes() {
        return List.of("default");
    }

    /** Optional extra menu level; queue IDs and command syntax remain flat. */
    record ModeGroup(Component title, Material icon, List<String> modes) {
        public ModeGroup {
            modes = List.copyOf(modes);
        }
    }

    default List<ModeGroup> modeGroups() {
        return List.of();
    }

    default Component groupedModeTitle(String mode) {
        return modeTitle(mode);
    }

    /** Used by a plain {@code /<game> start}. */
    default String defaultMode() {
        return modes().getFirst();
    }

    /** Categories may expose named modes in menus and commands even with just one game. */
    default boolean showModes() {
        return modes().size() > 1;
    }

    default Material icon() {
        return Material.PAPER;
    }

    /** Player-facing mode label; the command/queue identifier stays unchanged. */
    default Component modeTitle(String mode) {
        return Component.text(mode);
    }

    default Material icon(String mode) {
        return icon();
    }

    /** Show a warning on this mode's menu card. Does not affect matchmaking or scoring. */
    default boolean experimental(String mode) {
        return false;
    }

    /** One line for the lobby menu and {@code /play}. */
    default Component description(String mode) {
        return Component.empty();
    }

    /** Default; configurable per queue. */
    default int minPlayers(String mode) {
        return 2;
    }

    /** 0 for no limit; configurable per queue. */
    default int maxPlayers(String mode) {
        return 0;
    }

    /** Resolves whole-roster team policies before individual team assignment. */
    default Map<UUID, TeamColor> resolveStartTeams(
            String mode, List<Player> roster, Map<UUID, TeamColor> picks) throws CommandFailure {
        return picks;
    }

    /** Zero allows unrestricted team picks. */
    default int maxTeamSize(String mode) {
        return 0;
    }

    /** Opt into immediate, visible team assignment on joining the queue. */
    default TeamLineup newLineup(String mode) {
        return null;
    }

    default String canonicalMode(String mode) {
        return mode;
    }

    default boolean usesTeams() {
        return false;
    }

    /** Colours players may pick or be balanced onto; empty without teams. */
    default List<TeamColor> teamColors(String mode) {
        return usesTeams() ? List.of(TeamColor.values()) : List.of();
    }

    /**
     * Levels queued players vote on, easiest first; the winner is passed as option "difficulty".
     */
    default List<String> difficulties() {
        return List.of();
    }

    /** Used for "any", no votes, and to break ties. */
    default String defaultDifficulty() {
        List<String> levels = difficulties();
        return levels.isEmpty() ? null : levels.get(levels.size() / 2);
    }

    /**
     * What a mode's queue votes on, in menu order: by default the difficulty, if the game has
     * levels. A ballot with fewer than two choices is not shown.
     */
    default List<Ballot> ballots(String mode) {
        return difficulties().isEmpty() ? List.of() : List.of(Ballot.difficulty(this));
    }

    default boolean usesGadgets() {
        return false;
    }

    /** Start options, e.g. a forced arena, are in {@link SessionServices#option}. */
    GameSession createSession(SessionServices services, String mode);

    /** The game-specific last argument of {@code /<game> start}; null for none. */
    default StartOption startOption() {
        return null;
    }

    default void extendCommands(LiteralArgumentBuilder<CommandSourceStack> root) {}
}
