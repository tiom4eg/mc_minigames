package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;

import static net.kyori.adventure.text.format.NamedTextColor.*;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

import java.util.Locale;
import java.util.UUID;

final class DubkiHud {
    private DubkiHud() {}

    static Component tr(String key, Object... args) {
        return I18n.tr("party.dubki." + key, args);
    }

    static String key(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    static NamedTextColor color(DubkiNetwork net, Site site) {
        return switch (net.status(site)) {
            case SLOW -> YELLOW;
            case CLOSED -> RED;
            case REVERSE, JAM, FULL -> RED;
            case LIVE ->
                    net.load(site) == net.capacity(site)
                            ? YELLOW
                            : site == Site.HUB ? GOLD : site == Site.PHONE ? LIGHT_PURPLE : GREEN;
        };
    }

    static Component name(Site site) {
        return tr("site." + key(site));
    }

    static Component label(DubkiNetwork net, Site site) {
        var color = color(net, site);
        int rate = net.speed(site);
        var detail =
                rate <= 0
                        ? tr(key(net.status(site)))
                        : net.load(site) >= net.capacity(site) ? tr("occupied") : rate(rate);
        var load = tr("load", net.load(site), net.capacity(site));
        return name(site)
                .color(WHITE)
                .decorate(TextDecoration.BOLD)
                .append(Component.newline())
                .append(
                        tr("signal", load, detail)
                                .color(color)
                                .decoration(TextDecoration.BOLD, false));
    }

    static Component event(Event event, Site target) {
        String label = "event." + key(event);
        return switch (event) {
            case BAN, TORRENT, REVERSE -> tr(label, name(target));
            default -> tr(label);
        };
    }

    static Component banner(DubkiNetwork net) {
        if (net.preview() != null)
            return tr("soon", net.eventSeconds(), event(net.preview(), net.target()));
        if (net.event() != null)
            return tr("timer", event(net.event(), net.target()), net.eventSeconds());
        return tr("timer", tr(net.finale() ? "finale" : "file"), net.remaining());
    }

    private static Component rate(int tenths) {
        return tr(
                "speed",
                (tenths < 0 ? "−" : "") + Math.abs(tenths) / 10 + "." + Math.abs(tenths) % 10);
    }

    static Component action(DubkiNetwork net, UUID id, Component notice) {
        int percent = net.progress(id) / 50;
        int lit = percent / 10;
        var site = net.link(id);
        NamedTextColor color = site == null ? GRAY : color(net, site);
        var meter =
                Component.text("▌".repeat(lit), AQUA)
                        .append(Component.text("▌".repeat(10 - lit), DARK_GRAY));
        Component detail = notice;
        if (detail == null) {
            if (site == null) detail = tr("find").color(YELLOW);
            else if (id.equals(net.host()))
                detail = tr("host", rate(net.rate(id))).color(LIGHT_PURPLE);
            else if (net.rate(id) <= 0) detail = tr(key(net.status(site))).color(color);
            else
                detail =
                        tr("downloading", rate(net.rate(id)))
                                .color(site == Site.PHONE ? LIGHT_PURPLE : GREEN);
        }
        return tr("hint", Component.text(percent, WHITE), meter, detail).color(WHITE);
    }
}
