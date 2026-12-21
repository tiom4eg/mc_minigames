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
            case CLOSED, REVERSE, JAM, FULL -> RED;
            case LIVE ->
                    net.load(site) == net.capacity(site)
                            ? YELLOW
                            : site == Site.HUB ? GOLD : site == Site.PHONE ? LIGHT_PURPLE : GREEN;
        };
    }

    static Component name(Site site) {
        return tr("site." + key(site));
    }

    private static Component signal(DubkiNetwork net, Site site) {
        String bars = "▂▄▆█";
        int n = net.signal(site);
        return Component.text(bars.substring(0, n), n == 4 ? AQUA : WHITE)
                .append(Component.text(bars.substring(n), DARK_GRAY));
    }

    private static Component load(DubkiNetwork net, Site site) {
        return tr("load", net.load(site), net.capacity(site)).color(color(net, site));
    }

    static Component row(DubkiNetwork net, Site site) {
        var label =
                net.speed(site) > 0 || net.status(site) == Status.FULL
                        ? load(net, site)
                        : tr(key(net.status(site))).color(RED);
        return signal(net, site)
                .appendSpace()
                .append(name(site).color(color(net, site)))
                .appendSpace()
                .append(label);
    }

    static Component label(DubkiNetwork net, Site site) {
        int rate = net.speed(site);
        var detail =
                rate > 0
                        ? rate(rate).color(net.signal(site) == 4 ? AQUA : WHITE)
                        : tr(key(net.status(site))).color(RED);
        return Component.empty()
                .append(name(site).color(WHITE).decorate(TextDecoration.BOLD))
                .appendSpace()
                .append(load(net, site))
                .append(Component.newline())
                .append(signal(net, site))
                .appendSpace()
                .append(detail);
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
        return tr("speed", tenths / 10, tenths % 10);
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
            if (net.running(id)) detail = tr("running", rate(net.rate(id))).color(AQUA);
            else if (site == null) detail = tr("find").color(YELLOW);
            else if (id.equals(net.host()))
                detail = tr("host", rate(net.rate(id))).color(LIGHT_PURPLE);
            else if (net.rate(id) <= 0) detail = tr(key(net.status(site))).color(color);
            else if (net.event() == Event.LIBRARY && net.rate(id) > net.speed(site))
                detail = tr("quiet", rate(net.rate(id))).color(AQUA);
            else
                detail =
                        tr("downloading", rate(net.rate(id)))
                                .color(site == Site.PHONE ? LIGHT_PURPLE : GREEN);
        }
        return tr("hint", Component.text(percent, WHITE), meter, detail).color(WHITE);
    }
}
