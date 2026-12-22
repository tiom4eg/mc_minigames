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
    static final List<Locale> LOCALES = List.of(Locale.ENGLISH, Locale.forLanguageTag("ru"));

    private static final class Pad {
        final Map<String, TextDisplay> labels = new HashMap<>();
        Component last;
        Material rim;
        ItemDisplay packet;
        int bars = -1;
    }

    private final Plugin plugin;
    private final World world;
    private final DubkiLayout layout;
    private final Scenery court;
    private final Map<Point, ItemDisplay> sheets = new HashMap<>();
    private final List<ItemDisplay> slippers = new ArrayList<>();
    private final Map<UUID, String> viewers = new HashMap<>();
    private final EnumMap<Site, Pad> pads = new EnumMap<>(Site.class);

    DubkiEffects(Plugin plugin, World world, DubkiLayout layout) {
        this.plugin = plugin;
        this.world = world;
        this.layout = layout;
        court = DubkiArena.in(world);
    }

    Location at(Point point, double height) {
        return new Location(
                world,
                point.x() + DubkiArena.CENTER,
                DubkiArena.FLOOR + 1 + height,
                point.z() + DubkiArena.CENTER);
    }

    void setup() {
        for (Site site : layout.pads) {
            var pad = new Pad();
            pads.put(site, pad);
            var center = layout.center(site);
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
        papers(net);
        for (var entry : pads.entrySet()) {
            var site = entry.getKey();
            var pad = entry.getValue();
            var center = at(layout.center(site), .1);
            boolean hub = site == Site.HUB;
            int bars = net.signal(site);
            if (!hub && bars != pad.bars) {
                DubkiArena.signal(court, layout, site, bars);
                if (bars == 4 && pad.bars >= 0)
                    world.spawnParticle(
                            Particle.ELECTRIC_SPARK,
                            center.clone().add(0, 4.5, 0),
                            22,
                            .7,
                            .25,
                            .7,
                            .12);
                pad.bars = bars;
            }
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
                DubkiArena.rim(court, layout, site, rim);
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
                    pad.packet = display(pos, Material.DIAMOND, Color.AQUA);
                    world.spawnParticle(Particle.END_ROD, pos, 5, .12, .2, .12, .025);
                } else pad.packet.teleport(pos);
                if (net.event() == Event.STIPEND)
                    world.spawnParticle(Particle.WAX_ON, pos, 4, .18, .3, .18, .03);
                world.spawnParticle(Particle.ELECTRIC_SPARK, pos, 1, .18, .22, .18, .01);
            }
            if (hub && net.event() == Event.PREMIUM && net.time() % 2 == 0)
                ring(center, 2.9, 16, Color.YELLOW);
            if (!hub && net.speed(site) <= 0 && net.time() % 2 == 0)
                world.spawnParticle(Particle.SMOKE, center.add(0, .15, 0), 5, 1, .1, 1, .02);
        }
    }

    ItemDisplay display(Location at, Material material, Color color) {
        return world.spawn(
                at,
                ItemDisplay.class,
                d -> {
                    d.setItemStack(new ItemStack(material));
                    d.setBrightness(BRIGHT);
                    d.setGlowing(true);
                    d.setGlowColorOverride(color);
                    d.setTeleportDuration(STEP);
                    d.setPersistent(false);
                });
    }

    private void papers(DubkiNetwork net) {
        var visible = net.papers();
        sheets.entrySet()
                .removeIf(
                        entry -> {
                            if (visible.contains(entry.getKey())) return false;
                            entry.getValue().remove();
                            return true;
                        });
        for (var point : visible) {
            var pos = at(point, 1 + .18 * Math.sin(net.time() * .75));
            pos.setYaw(net.time() * 22f);
            var item = sheets.get(point);
            if (item == null) {
                sheets.put(point, display(pos, Material.PAPER, Color.YELLOW));
                world.spawnParticle(Particle.CLOUD, pos, 9, .18, .16, .18, .08);
            } else item.teleport(pos);
            world.spawnParticle(Particle.END_ROD, pos, 2, .13, .22, .13, .012);
        }
    }

    void event(DubkiNetwork net, Collection<Player> audience) {
        Sound cue =
                switch (net.event()) {
                    case PREMIUM -> Sound.ENTITY_VILLAGER_YES;
                    case PHONE -> Sound.BLOCK_BEACON_ACTIVATE;
                    case BAN -> Sound.ENTITY_GENERIC_EAT;
                    case TORRENT -> Sound.ENTITY_CAT_AMBIENT;
                    case BLACKOUT -> Sound.BLOCK_REDSTONE_TORCH_BURNOUT;
                    case REVERSE -> Sound.ENTITY_PLAYER_BURP;
                    case STIPEND -> Sound.ENTITY_PLAYER_LEVELUP;
                    case GROUP -> Sound.BLOCK_NOTE_BLOCK_BELL;
                    case GYM -> Sound.ENTITY_GOAT_LONG_JUMP;
                    case SLIPPERS -> Sound.ENTITY_WITCH_AMBIENT;
                    case LIBRARY -> Sound.ENTITY_FOX_SLEEP;
                    case PAPERS, COPY -> Sound.ITEM_BOOK_PAGE_TURN;
                    case BASS -> Sound.BLOCK_NOTE_BLOCK_BASEDRUM;
                    case CLOUD -> Sound.ENTITY_FIREWORK_ROCKET_LAUNCH;
                    case RKN -> Sound.ENTITY_RAVAGER_ROAR;
                    case BIN -> Sound.BLOCK_CHEST_OPEN;
                    case AD -> Sound.BLOCK_NOTE_BLOCK_BIT;
                    case GOOSE -> Sound.ENTITY_CHICKEN_AMBIENT;
                    case CABLE -> Sound.ENTITY_FISHING_BOBBER_THROW;
                    case DEAN -> Sound.ENTITY_VILLAGER_NO;
                    case CAPTCHA -> Sound.BLOCK_GRASS_PLACE;
                    case COOKIE -> Sound.ENTITY_GENERIC_EAT;
                    case PARCEL -> Sound.BLOCK_BARREL_OPEN;
                    case DERBY -> Sound.ENTITY_HORSE_GALLOP;
                    case CAMERA -> Sound.BLOCK_NOTE_BLOCK_IRON_XYLOPHONE;
                    case LETTER -> Sound.ITEM_BOOK_PAGE_TURN;
                    case REWIND -> Sound.BLOCK_RESPAWN_ANCHOR_CHARGE;
                    case SUPPORT -> Sound.BLOCK_NOTE_BLOCK_BELL;
                    case PRESS -> Sound.BLOCK_PISTON_EXTEND;
                    case NOODLES -> Sound.BLOCK_LAVA_EXTINGUISH;
                    case BUTTON -> Sound.BLOCK_STONE_BUTTON_CLICK_ON;
                };
        PartySounds.play(audience, cue, .7f, 1.15f);
        switch (net.event()) {
            case BAN ->
                    world.spawnParticle(
                            Particle.BLOCK,
                            at(layout.center(net.target()), 1.2),
                            50,
                            1,
                            .7,
                            1,
                            .3,
                            Material.OAK_LOG.createBlockData());
            case TORRENT ->
                    world.spawnParticle(
                            Particle.HEART,
                            at(layout.center(net.target()), 1.7),
                            12,
                            1,
                            .4,
                            1,
                            .05);
            case BLACKOUT -> {
                for (var site : layout.oaks)
                    world.spawnParticle(
                            Particle.LARGE_SMOKE, at(layout.center(site), .6), 22, 1, .3, 1, .08);
            }
            case PREMIUM ->
                    world.spawnParticle(
                            Particle.TOTEM_OF_UNDYING,
                            at(layout.center(Site.HUB), .9),
                            44,
                            .6,
                            .4,
                            .6,
                            .25);
            default -> {}
        }
    }

    void slippers(DubkiNetwork net, Collection<Player> audience) {
        int age = net.volleyAge();
        if (age > SLIPPER_DELAY) return;
        if (age == 0) PartySounds.play(audience, Sound.ITEM_ARMOR_EQUIP_LEATHER, .8f, .8f);
        if (age == SLIPPER_DELAY) {
            PartySounds.play(audience, Sound.ENTITY_GENERIC_SMALL_FALL, .85f, .75f);
            slippers.forEach(Entity::remove);
            slippers.clear();
            for (Point mark : net.marks())
                world.spawnParticle(Particle.CLOUD, at(mark, .2), 12, .7, .15, .7, .035);
            return;
        }

        double fall = (double) age / (SLIPPER_DELAY - 1);
        int i = 0;
        for (Point mark : net.marks()) {
            var pos = at(mark, .3 + 6 * (1 - fall * fall));
            if (age == 0) {
                var item = display(pos, Material.LEATHER_BOOTS, Color.ORANGE);
                item.setBillboard(Display.Billboard.CENTER);
                slippers.add(item);
            } else slippers.get(i).teleport(pos);
            ring(at(mark, .13), SLIPPER_RADIUS, 16, fall < .5 ? Color.ORANGE : Color.RED);
            i++;
        }
    }

    void bass(DubkiNetwork net, Collection<Player> audience) {
        double radius = net.waveRadius();
        var center = at(layout.center(Site.HUB), .21);
        if (radius == 0) {
            world.spawnParticle(Particle.NOTE, center.clone().add(0, 1, 0), 6, .75, .25, .75, 0);
            return;
        }
        if (radius == 1.25) {
            PartySounds.play(audience, Sound.BLOCK_NOTE_BLOCK_BASS, 1, .55f);
            PartySounds.play(audience, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, .7f, .65f);
        }
        ring(
                center,
                radius,
                Math.clamp((int) (radius * 7), 16, 96),
                net.wave() == 0 ? Color.FUCHSIA : Color.AQUA);
    }

    void path(Player player, Site goal) {
        var start = player.getLocation();
        start.setY(DubkiArena.FLOOR + 1.15);
        var step = at(layout.center(goal), .15).subtract(start).toVector().normalize();
        var dust = new Particle.DustOptions(Color.LIME, 1.1f);
        for (int i = 0; i < 4; i++)
            player.spawnParticle(Particle.DUST, start.add(step), 1, 0, 0, 0, 0, dust);
    }

    void stream(Player player, Site site, int time, int speed) {
        if (site == Site.PHONE || site == null) return;
        var from = at(layout.center(site), .25);
        var delta = player.getLocation().add(0, .8, 0).subtract(from).toVector();
        if (delta.lengthSquared() < 1) return;
        int cycle = Math.clamp(60 / Math.abs(speed), 2, 7);
        double fraction = (time % cycle + 1.0) / (cycle + 1);
        var pos = from.add(delta.multiply(speed < 0 ? 1 - fraction : fraction));
        player.spawnParticle(
                Particle.DUST,
                pos,
                2,
                .04,
                .03,
                .04,
                0,
                new Particle.DustOptions(speed < 0 ? Color.RED : Color.AQUA, .85f));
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
        slippers.forEach(Entity::remove);
        slippers.clear();
        sheets.values().forEach(Entity::remove);
        sheets.clear();
        for (var pad : pads.values()) {
            pad.labels.values().forEach(Entity::remove);
            if (pad.packet != null) pad.packet.remove();
        }
        pads.clear();
        viewers.clear();
    }
}
