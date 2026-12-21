package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

import java.util.*;

/** Shared holograms per language. Only the connecting client sees its stream of data. */
final class DubkiEffects {
    private static final Display.Brightness BRIGHT = new Display.Brightness(15, 15);
    private static final List<Locale> LOCALES =
            List.of(Locale.ENGLISH, Locale.forLanguageTag("ru"));

    private static final class Pad {
        final Map<String, TextDisplay> labels = new HashMap<>();
        Component last;
        Material rim;
        ItemDisplay packet;
    }

    private final Plugin plugin;
    private final World world;
    private final Map<UUID, String> viewers = new HashMap<>();
    private final EnumMap<Site, Pad> pads = new EnumMap<>(Site.class);

    DubkiEffects(Plugin plugin, World world) {
        this.plugin = plugin;
        this.world = world;
    }

    Location at(Point point, double height) {
        return new Location(world, point.x() + .5, DubkiArena.FLOOR + 1 + height, point.z() + .5);
    }

    void setup() {
        for (Site site : PADS) {
            var pad = new Pad();
            pads.put(site, pad);
            var center = site.center;
            var labelAt = at(new Point(center.x() * 1.18, center.z() * 1.18), 2.65);
            for (var locale : LOCALES) {
                var label =
                        world.spawn(
                                labelAt,
                                TextDisplay.class,
                                display -> {
                                    display.setPersistent(false);
                                    display.setVisibleByDefault(false);
                                    display.setBillboard(Display.Billboard.CENTER);
                                    display.setShadowed(true);
                                    display.setBackgroundColor(Color.fromARGB(182, 13, 21, 40));
                                    display.setBrightness(BRIGHT);
                                    display.setLineWidth(230);
                                });
                pad.labels.put(locale.getLanguage(), label);
            }
        }
    }

    void syncViewers(Collection<Player> audience) {
        Set<UUID> present = new HashSet<>();
        for (var player : audience) {
            if (!world.equals(player.getWorld())) continue;
            UUID id = player.getUniqueId();
            present.add(id);
            String language = I18n.language(player.locale());
            String previous = viewers.put(id, language);
            if (language.equals(previous)) continue;
            for (var pad : pads.values()) {
                if (previous != null) player.hideEntity(plugin, pad.labels.get(previous));
                player.showEntity(plugin, pad.labels.get(language));
            }
        }
        viewers.keySet().retainAll(present);
    }

    void refresh(DubkiNetwork net) {
        for (var entry : pads.entrySet()) {
            var site = entry.getKey();
            var pad = entry.getValue();
            var center = at(site.center, .1);
            boolean hub = site == Site.HUB;
            boolean warning =
                    net.preview() != null
                            && (net.preview() == Event.BLACKOUT || site == net.target());
            var rim =
                    switch (net.status(site)) {
                        case JAM, REVERSE, FULL -> Material.RED_CONCRETE;
                        case SLOW -> Material.YELLOW_CONCRETE;
                        case CLOSED ->
                                hub ? Material.WAXED_EXPOSED_CUT_COPPER : Material.RED_CONCRETE;
                        case LIVE ->
                                net.load(site) >= net.capacity(site)
                                        ? Material.YELLOW_CONCRETE
                                        : hub ? Material.GOLD_BLOCK : Material.LIME_CONCRETE;
                    };
            if (warning && net.time() % 4 < 2) rim = Material.OCHRE_FROGLIGHT;
            if (rim != pad.rim) {
                DubkiArena.rim(Scenery.in(world).at(0, DubkiArena.FLOOR, 0), site, rim);
                if (pad.rim != null)
                    ring(
                            center,
                            hub ? 2.8 : 4,
                            24,
                            warning
                                    ? Color.YELLOW
                                    : Color.fromRGB(DubkiHud.color(net, site).value()));
                pad.rim = rim;
            }
            var text =
                    hub && net.event() != Event.PREMIUM
                            ? (net.preview() == Event.PREMIUM
                                    ? DubkiHud.name(site)
                                    : Component.empty())
                            : DubkiHud.label(net, site);
            if (!text.equals(pad.last)) {
                for (var locale : LOCALES)
                    pad.labels.get(locale.getLanguage()).text(I18n.render(text, locale));
                pad.last = text;
            }

            Point packet = net.packet(site);
            if (packet == null || net.speed(site) <= 0) {
                if (pad.packet != null) pad.packet.remove();
                pad.packet = null;
            } else {
                var pos = at(packet, .82 + .12 * Math.sin(net.time() * .58));
                pos.setYaw(net.time() * 26f);
                if (pad.packet == null) {
                    pad.packet =
                            world.spawn(
                                    pos,
                                    ItemDisplay.class,
                                    d -> {
                                        d.setItemStack(new ItemStack(Material.DIAMOND));
                                        d.setBrightness(BRIGHT);
                                        d.setGlowing(true);
                                        d.setGlowColorOverride(Color.AQUA);
                                        d.setTeleportDuration(STEP);
                                        d.setPersistent(false);
                                    });
                    world.spawnParticle(Particle.END_ROD, pos, 5, .12, .2, .12, .025);
                } else pad.packet.teleport(pos);
                world.spawnParticle(Particle.ELECTRIC_SPARK, pos, 1, .18, .22, .18, .01);
            }
            if (hub && net.event() == Event.PREMIUM && net.time() % 2 == 0)
                ring(center, 2.9, 16, Color.YELLOW);
            if (!hub && net.speed(site) <= 0 && net.time() % 2 == 0)
                world.spawnParticle(Particle.SMOKE, center.add(0, .15, 0), 5, 1, .1, 1, .02);
        }
    }

    void path(Player player, Site goal) {
        var start = player.getLocation();
        start.setY(DubkiArena.FLOOR + 1.15);
        var step = at(goal.center, .15).subtract(start).toVector().normalize();
        var dust = new Particle.DustOptions(Color.LIME, 1.1f);
        for (int i = 0; i < 4; i++)
            player.spawnParticle(Particle.DUST, start.add(step), 1, 0, 0, 0, 0, dust);
    }

    void stream(Player player, Site site, int time) {
        if (site == Site.PHONE || site == null) return;
        var from = at(site.center, .25);
        var delta = player.getLocation().add(0, .8, 0).subtract(from).toVector();
        if (delta.lengthSquared() < 1) return;
        var pos = from.add(delta.multiply((time % 4 + 1) / 5.0));
        player.spawnParticle(
                Particle.DUST,
                pos,
                2,
                .04,
                .03,
                .04,
                0,
                new Particle.DustOptions(Color.AQUA, .85f));
    }

    static void ring(Location at, double radius, int count, Color color) {
        var dust = new Particle.DustOptions(color, 1.25f);
        for (int i = 0; i < count; i++) {
            double angle = Math.PI * 2 * i / count;
            at.getWorld()
                    .spawnParticle(
                            Particle.DUST,
                            at.getX() + radius * Math.cos(angle),
                            at.getY(),
                            at.getZ() + radius * Math.sin(angle),
                            1,
                            0,
                            0,
                            0,
                            0,
                            dust);
        }
    }

    static void cable(Location from, Location to, Color color) {
        Vector diff = to.toVector().subtract(from.toVector());
        int steps = Math.clamp((int) (diff.length() * 2), 3, 36);
        var dust = new Particle.DustOptions(color, 1.05f);
        var pos = from.clone();
        diff.multiply(1.0 / steps);
        for (int i = 1; i < steps; i++)
            from.getWorld().spawnParticle(Particle.DUST, pos.add(diff), 1, 0, 0, 0, 0, dust);
    }

    static void dash(Player player, Vector velocity) {
        player.setVelocity(velocity);
        var at = player.getLocation().add(0, .3, 0);
        player.getWorld().spawnParticle(Particle.CLOUD, at, 10, .26, .08, .26, .045);
        player.getWorld().playSound(at, Sound.ENTITY_BREEZE_SHOOT, .45f, 1.55f);
    }

    static void pickup(Player player, int chain) {
        var at = player.getLocation().add(0, .85, 0);
        player.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, at, 14, .3, .2, .3, .17);
        player.getWorld().spawnParticle(Particle.END_ROD, at, 6, .12, .3, .12, .075);
        player.playSound(player, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, .7f, 1.3f);
        player.playSound(
                player, Sound.BLOCK_AMETHYST_BLOCK_CHIME, .95f, 1 + Math.min(5, chain) * .18f);
    }

    static void celebrate(Player player, int frame) {
        var at = player.getLocation().add(0, .15 + frame * .12, 0);
        ring(at, .6 + frame * .19, 28, frame % 8 == 0 ? Color.YELLOW : Color.AQUA);
        player.getWorld().spawnParticle(Particle.FIREWORK, at, 14, .4, .15, .4, .13);
        player.playSound(player, Sound.BLOCK_NOTE_BLOCK_BELL, .65f, 1 + frame / 16f);
    }

    void close() {
        for (var pad : pads.values()) {
            pad.labels.values().forEach(Entity::remove);
            if (pad.packet != null) pad.packet.remove();
        }
        pads.clear();
        viewers.clear();
    }
}
