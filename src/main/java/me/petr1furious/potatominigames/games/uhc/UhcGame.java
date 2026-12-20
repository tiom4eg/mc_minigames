package me.petr1furious.potatominigames.games.uhc;

import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput.OptionEntry;

import me.petr1furious.potatominigames.core.command.CommandFailure;
import me.petr1furious.potatominigames.core.game.GameSession;
import me.petr1furious.potatominigames.core.game.Minigame;
import me.petr1furious.potatominigames.core.game.SessionServices;
import me.petr1furious.potatominigames.core.preset.PresetDialog;
import me.petr1furious.potatominigames.core.queue.QueueSettings;
import me.petr1furious.potatominigames.core.team.TeamColor;
import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class UhcGame implements Minigame, QueueSettings {
    private static final List<String> MODES = List.of("solo", "teams");
    private static final List<TeamColor> COLORS = List.of(TeamColor.values());

    @Override
    public String id() {
        return "uhc";
    }

    @Override
    public List<String> modes() {
        return MODES;
    }

    @Override
    public Material icon() {
        return Material.GOLDEN_APPLE;
    }

    @Override
    public Material icon(String mode) {
        return mode.equals("teams") ? Material.RED_WOOL : icon();
    }

    @Override
    public Component displayName() {
        return I18n.tr("uhc.name").color(NamedTextColor.GOLD);
    }

    @Override
    public Component modeTitle(String mode) {
        return I18n.tr("uhc.mode." + mode);
    }

    @Override
    public Component description(String mode) {
        return I18n.tr("uhc.description");
    }

    @Override
    public int maxPlayers(String mode) {
        return 32;
    }

    @Override
    public List<TeamColor> teamColors(String mode) {
        return mode.equals("teams") ? COLORS : List.of();
    }

    @Override
    public Map<UUID, TeamColor> resolveStartTeams(
            String mode, List<Player> roster, Map<UUID, TeamColor> picks) throws CommandFailure {
        if (!mode.equals("teams")) return Map.of();
        var teams = UhcTeams.balance(roster.stream().map(Player::getUniqueId).toList(), picks);
        if (teams.isEmpty()) throw new CommandFailure(I18n.tr("uhc.need_two_teams"));
        return teams;
    }

    @Override
    public GameSession createSession(SessionServices services, String mode) {
        return new UhcSession(services, mode, UhcSettings.from(services.options()));
    }

    @Override
    public List<Component> settingsSummary(Map<String, String> options) {
        var settings = UhcSettings.from(options);
        return List.of(
                I18n.tr(
                        "uhc.summary.time",
                        settings.graceSeconds() / 60,
                        settings.limitSeconds() / 60),
                I18n.tr(
                        "uhc.summary.world",
                        settings.width(),
                        I18n.tr("uhc.final." + settings.finaleId())),
                I18n.tr(
                        "uhc.summary.scenarios",
                        switchLabel(settings.cutClean()),
                        switchLabel(settings.timber())));
    }

    private static Component switchLabel(boolean enabled) {
        return I18n.tr(enabled ? "uhc.enabled" : "uhc.disabled");
    }

    @Override
    public void editSettings(Player player, Map<String, String> options, Save save, Runnable back) {
        var settings = UhcSettings.from(options);
        var now = settings.options();
        List<DialogInput> inputs =
                List.of(
                        PresetDialog.text(
                                player, "grace", "uhc.settings.grace", now.get("grace"), 3),
                        PresetDialog.text(
                                player, "limit", "uhc.settings.limit", now.get("limit"), 3),
                        PresetDialog.text(
                                player, "width", "uhc.settings.width", now.get("width"), 4),
                        DialogInput.bool(
                                        "cutclean",
                                        I18n.render(I18n.tr("uhc.settings.cutclean"), player))
                                .initial(settings.cutClean())
                                .build(),
                        DialogInput.bool(
                                        "timber",
                                        I18n.render(I18n.tr("uhc.settings.timber"), player))
                                .initial(settings.timber())
                                .build(),
                        DialogInput.singleOption(
                                        "final",
                                        I18n.render(I18n.tr("uhc.settings.final"), player),
                                        List.of("shrink", "arena").stream()
                                                .map(
                                                        id ->
                                                                OptionEntry.create(
                                                                        id,
                                                                        I18n.render(
                                                                                I18n.tr(
                                                                                        "uhc.final."
                                                                                                + id),
                                                                                player),
                                                                        settings.finaleId()
                                                                                .equals(id)))
                                                .toList())
                                .width(300)
                                .build());
        PresetDialog.show(
                player,
                I18n.tr("uhc.settings.title"),
                List.of(I18n.tr("uhc.settings.help")),
                inputs,
                List.of(
                        new PresetDialog.Button(
                                I18n.tr("uhc.settings.apply"),
                                (owner, form) -> {
                                    UhcSettings chosen =
                                            UhcSettings.read(
                                                    form.text("grace"),
                                                    form.text("limit"),
                                                    form.text("width"),
                                                    form.bool("cutclean"),
                                                    form.bool("timber"),
                                                    form.text("final"));
                                    save.accept(chosen.options());
                                    back.run();
                                })),
                back);
    }
}
