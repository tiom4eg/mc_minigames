package me.petr1furious.potatominigames.games.pubg;

import me.petr1furious.potatominigames.core.config.ConfigRegistry;
import me.petr1furious.potatominigames.core.game.GameSession;
import me.petr1furious.potatominigames.core.game.Minigame;
import me.petr1furious.potatominigames.core.game.SessionServices;
import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.Material;

/** A standalone battle royale match, queued through the shared lobby. */
public final class PubgGame implements Minigame {
    private final PubgConfig config;

    public PubgGame(ConfigRegistry configs) {
        config = new PubgConfig(configs);
    }

    @Override
    public String id() {
        return "pubg";
    }

    @Override
    public Component displayName() {
        return I18n.tr("pubg.name").color(NamedTextColor.GOLD);
    }

    @Override
    public Component modeTitle(String mode) {
        return I18n.tr("pubg.mode");
    }

    @Override
    public Component description(String mode) {
        return I18n.tr("pubg.description");
    }

    @Override
    public Material icon() {
        return Material.CROSSBOW;
    }

    @Override
    public int minPlayers(String mode) {
        return 2;
    }

    @Override
    public int maxPlayers(String mode) {
        return 16;
    }

    @Override
    public GameSession createSession(SessionServices services, String mode) {
        return new PubgSession(services, config);
    }
}
