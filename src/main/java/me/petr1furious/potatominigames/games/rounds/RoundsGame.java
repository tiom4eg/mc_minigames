package me.petr1furious.potatominigames.games.rounds;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;

import me.petr1furious.potatominigames.core.config.ConfigRegistry;
import me.petr1furious.potatominigames.core.game.GameSession;
import me.petr1furious.potatominigames.core.game.Minigame;
import me.petr1furious.potatominigames.core.game.SessionServices;
import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** ROUNDS roguelite PvP minigame: multi-round arena battles with synergistic card drafting. */
public final class RoundsGame implements Minigame {
    private static final List<String> MODES = List.of("group", "endurance", "duel", "chaos");

    private final RoundsConfig config;
    private final Map<UUID, RoundsSession> playing = new HashMap<>();

    public RoundsGame(ConfigRegistry registry) {
        this.config = new RoundsConfig(registry);
    }

    @Override
    public String id() {
        return "rounds";
    }

    @Override
    public Component displayName() {
        return I18n.tr("rounds.name").color(NamedTextColor.LIGHT_PURPLE);
    }

    @Override
    public List<String> modes() {
        return MODES;
    }

    @Override
    public String defaultMode() {
        return "group";
    }

    @Override
    public boolean showModes() {
        return true;
    }

    @Override
    public Material icon() {
        return Material.AMETHYST_CLUSTER;
    }

    @Override
    public Material icon(String mode) {
        return RoundsMode.byId(mode).icon;
    }

    @Override
    public Component modeTitle(String mode) {
        return RoundsMode.byId(mode).title();
    }

    @Override
    public Component description(String mode) {
        return RoundsMode.byId(mode).description();
    }

    @Override
    public int minPlayers(String mode) {
        return RoundsMode.byId(mode).minPlayers;
    }

    @Override
    public int maxPlayers(String mode) {
        return RoundsMode.byId(mode).maxPlayers;
    }

    @Override
    public GameSession createSession(SessionServices services, String mode) {
        return new RoundsSession(services, config, RoundsMode.byId(mode), this);
    }

    void started(RoundsSession session, Collection<UUID> ids) {
        ids.forEach(id -> playing.put(id, session));
    }

    void ended(RoundsSession session) {
        playing.values().removeIf(s -> s == session);
    }

    @Override
    public void extendCommands(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(
                Commands.literal("cards")
                        .executes(
                                ctx -> {
                                    sendCardsSummary(ctx.getSource().getSender());
                                    return 1;
                                }));
        root.then(
                Commands.literal("build")
                        .executes(
                                ctx -> {
                                    if (!(ctx.getSource().getSender() instanceof Player p)) {
                                        ctx.getSource()
                                                .getSender()
                                                .sendMessage(I18n.tr("rounds.cmd.player_only"));
                                        return 0;
                                    }
                                    RoundsSession session = playing.get(p.getUniqueId());
                                    if (session == null) {
                                        p.sendMessage(I18n.tr("rounds.cmd.not_playing"));
                                        return 0;
                                    }
                                    session.sendBuildSummary(p);
                                    return 1;
                                }));
    }

    private static void sendCardsSummary(CommandSender sender) {
        Map<CardCategory, Integer> counts = new EnumMap<>(CardCategory.class);
        for (CardCategory cat : CardCategory.values()) {
            counts.put(cat, 0);
        }
        for (RoundsCard card : RoundsCard.values()) {
            counts.merge(card.category, 1, Integer::sum);
        }
        sender.sendMessage(
                I18n.tr("rounds.cmd.cards_header", RoundsCard.values().length)
                        .color(NamedTextColor.LIGHT_PURPLE));
        for (CardCategory cat : CardCategory.values()) {
            String label = cat.name().charAt(0) + cat.name().substring(1).toLowerCase(Locale.ROOT);
            sender.sendMessage(
                    Component.text(" • " + label + ": ", NamedTextColor.GRAY)
                            .append(Component.text(counts.get(cat), NamedTextColor.AQUA)));
        }
    }
}
