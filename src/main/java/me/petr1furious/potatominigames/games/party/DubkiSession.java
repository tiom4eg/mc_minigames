package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiHud.tr;
import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;

import static net.kyori.adventure.text.format.NamedTextColor.*;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;

import me.petr1furious.potatominigames.core.game.SessionServices;
import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;

import org.bukkit.Color;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.CompletableFuture;

final class DubkiSession extends PartySurvivalSession {
    static final String ID = "dubki_vpn";
    private static final int DASH_TICKS = 80;
    private static final int KIT_TICKS = 240;
    // Standalone and tournament games share one Party queue on the server thread.
    // Keep just the last match's event IDs, never players, worlds or practice results.
    private static Set<Event> lastMatch = Set.of();

    private enum Gadget {
        CABLE(Material.LEAD),
        SWAP(Material.ENDER_EYE),
        BLOCK(Material.AMETHYST_SHARD),
        DDOS(Material.REDSTONE);
        final Material material;

        Gadget(Material material) {
            this.material = material;
        }
    }

    private static final class Runner {
        final int offset;
        Gadget gadget;
        long dash, punch, safe, shield, trail, boost, noticedUntil, lastPickup = -100, inputLock;
        int chain;
        int heldSlot;
        long hintUntil;
        int warnedWave = -1, resolvedWave = -1;
        Component notice;
        boolean glowing;
        Site previousSite;
        int previousRate;

        Runner(int offset) {
            this.offset = offset;
        }
    }

    private DubkiNetwork net;
    private DubkiArena building;
    private CompletableFuture<Void> chunks;
    private final Map<UUID, Runner> runners = new LinkedHashMap<>();
    private final List<Gadget> deck = new ArrayList<>(List.of(Gadget.values()));
    private DubkiEffects effects;
    private DubkiShow show;
    private Player mobile;
    private long celebration;

    DubkiSession(SessionServices services, PartyConfig config, PartyRoundContext context) {
        super(services, config, ID, context);
    }

    @Override
    void buildArena() {
        world.setGameRule(GameRules.RANDOM_TICK_SPEED, 0);
        net = new DubkiNetwork(random, names.size(), lastMatch);
        building = new DubkiArena(DubkiArena.in(world), net.layout);
        chunks = building.preload(world);
        effects = new DubkiEffects(services.plugin(), world, net.layout);
        show = new DubkiShow(services.plugin(), effects, this::teleport);
        Collections.shuffle(deck, random);
    }

    @Override
    Location spawn(int index, int count) {
        var point = DubkiArena.spawn(index, count);
        Point goal =
                net.layout.oaks.stream()
                        .map(net.layout::center)
                        .min(Comparator.comparingDouble(point::distance2))
                        .orElseThrow();
        var at = effects.at(point, .03);
        return at.setDirection(effects.at(goal, .03).subtract(at).toVector());
    }

    @Override
    Location viewpoint() {
        double side = DubkiArena.CENTER + 10;
        return new Location(world, side, DubkiArena.FLOOR + 16, side, 135, 43);
    }

    @Override
    double outHeight() {
        return DubkiArena.FLOOR - 2;
    }

    @Override
    long arenaTime() {
        return 12600;
    }

    @Override
    int durationSeconds() {
        return LIMIT / SECOND;
    }

    @Override
    boolean podiumAwards() {
        return tick >= 12 || context.options().countdownSeconds() > 0;
    }

    @Override
    boolean survivalAutoFinish() {
        return false;
    }

    @Override
    Component instructions() {
        return tr("rules");
    }

    @Override
    Component status() {
        return DubkiHud.banner(net);
    }

    @Override
    Component preparationStatus() {
        return building == null ? null : tr("preparing");
    }

    @Override
    boolean prepareArena() {
        if (building != null) {
            if (!chunks.isDone()) return false;
            chunks.join();
            // Give clients time to start tracking neighbouring chunks before revealing labels.
            if (!building.buildSlice(2048) || tick < 12) return false;
            building = null;
            chunks = null;
            effects.setup();
            effects.refresh(net);
            effects.syncViewers(services.session().audiencePlayers());
        }
        if (tick % 10 == 1)
            for (Player p : alivePlayers()) p.sendActionBar(instructions().color(GREEN));
        return true;
    }

    @Override
    void preparePlayer(Player player) {
        var runner = new Runner(runners.size());
        runners.put(player.getUniqueId(), runner);
        runner.glowing = player.isGlowing();
        player.getInventory().setHeldItemSlot(0);
        player.getInventory().setItem(0, item(player, Material.FEATHER, "dash"));
        if (gadgets()) give(player, runner, 0);
    }

    private boolean gadgets() {
        return names.size() > 1;
    }

    private static ItemStack item(Player player, Material material, String key) {
        var item = new ItemStack(material);
        item.editMeta(
                meta -> {
                    meta.itemName(I18n.render(tr(key).color(AQUA), player));
                    meta.lore(
                            List.of(
                                    I18n.render(
                                            tr("use." + key)
                                                    .color(WHITE)
                                                    .decoration(TextDecoration.ITALIC, false),
                                            player)));
                });
        return item;
    }

    private void give(Player player, Runner runner, int cycle) {
        runner.gadget = deck.get((runner.offset + cycle) % deck.size());
        String key = DubkiHud.key(runner.gadget);
        player.getInventory().setItem(1, item(player, runner.gadget.material, key));
        if (cycle > 0) {
            if (player.getInventory().getHeldItemSlot() == 1) runner.hintUntil = elapsed() + 30;
            else if (net.event() == null)
                notice(player, tr("new", tr("slot." + key)).color(LIGHT_PURPLE));
            player.playSound(player, Sound.ITEM_ARMOR_EQUIP_LEATHER, .45f, 1.5f);
        }
    }

    @Override
    void beginPlay() {
        say(tr(gadgets() ? "tip" : "controls"));
        effects.syncViewers(services.session().audiencePlayers());
    }

    private static Point point(Location loc) {
        return new Point(loc.getX() - DubkiArena.CENTER, loc.getZ() - DubkiArena.CENTER);
    }

    @Override
    void playTick(long elapsed) {
        if (celebration > 0) {
            celebrate((int) (elapsed - celebration));
            return;
        }
        if (elapsed == 0 || elapsed % 2 != 0) return;
        var players = alivePlayers().stream().filter(p -> world.equals(p.getWorld())).toList();
        if (players.isEmpty() || (names.size() > 1 && standings.survivors().size() == 1)) {
            finish(standings.survivors());
            return;
        }
        for (var player : players) {
            var runner = runners.get(player.getUniqueId());
            if (runner.trail > elapsed)
                world.spawnParticle(
                        Particle.ELECTRIC_SPARK,
                        player.getLocation().add(0, .4, 0),
                        4,
                        .16,
                        .1,
                        .16,
                        .035);
            if (elapsed % KIT_TICKS == 0 && gadgets())
                give(player, runner, (int) (elapsed / KIT_TICKS));
        }
        if (elapsed % STEP != 0) return;
        Map<UUID, Point> positions = new LinkedHashMap<>();
        Map<UUID, Double> heights = new HashMap<>();
        boolean camera = net.event() == Event.CAMERA || net.preview() == Event.CAMERA;
        Map<UUID, Point> looks = camera ? new HashMap<>() : Map.of();
        Map<UUID, Integer> previous = new HashMap<>();
        Set<UUID> sneaking = new HashSet<>();
        Set<UUID> sprinting = new HashSet<>();
        for (var player : players) {
            var id = player.getUniqueId();
            var at = player.getLocation();
            positions.put(id, point(at));
            heights.put(id, at.getY() - DubkiArena.FLOOR - 1);
            if (camera) {
                var look = forward(player);
                looks.put(id, new Point(look.getX(), look.getZ()));
            }
            if (player.isSneaking()) sneaking.add(id);
            if (player.isSprinting()) sprinting.add(id);
            previous.put(id, net.progress(id));
        }
        var preview = net.preview();
        var event = net.event();
        boolean finale = net.finale();
        net.step(positions, sneaking, sprinting, heights, looks);
        var audience = services.session().audiencePlayers();
        if (elapsed % 20 == 0) effects.syncViewers(audience);
        effects.refresh(net);
        if (preview != net.preview() && net.preview() != null)
            PartySounds.play(audience, Sound.BLOCK_NOTE_BLOCK_BIT, .6f, .75f);
        if (event != net.event() && net.event() != null) effects.event(net, audience);
        var cue = DubkiHud.cue(net);
        if (cue != null) announceTitle(Component.empty(), cue, 1);
        show.update(net, players, audience, positions, heights);
        for (var player : players) motion(player);
        effects.bass.update(net, audience);
        if (net.event() == Event.BASS && !net.done()) {
            for (var player : players) {
                var id = player.getUniqueId();
                dodge(player, positions.get(id), heights.get(id));
            }
        }
        if (net.event() == Event.SLIPPERS) {
            effects.slippers(net, audience);
            for (var player : players) {
                var at = player.getLocation();
                var mark = net.slipperHit(point(at));
                if (mark == null || runners.get(player.getUniqueId()).shield > elapsed()) continue;
                var push = at.toVector().subtract(effects.at(mark, 0).toVector()).setY(0);
                if (push.lengthSquared() < .01) push = forward(player).multiply(-1);
                player.setVelocity(push.normalize().multiply(1.07).setY(.72));
                player.playSound(player, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, .65f, .7f);
            }
        }
        if (!finale && net.finale()) {
            announceTitle(Component.empty(), tr("finale"), 1);
            PartySounds.play(audience, Sound.BLOCK_NOTE_BLOCK_CHIME, .8f, 1.8f);
        }
        updateHost(players);
        for (var player : players) feedback(player, previous.get(player.getUniqueId()));
        PartySounds.countdown(players, remainingRoundTicks());
        if (net.done()) {
            show.close(net.layout, players);
            celebration = elapsed;
            standings.holdResults(true);
            var result = roundResult();
            var winners = result.places().isEmpty() ? List.<UUID>of() : result.places().getFirst();
            int score = winners.isEmpty() ? 0 : net.progress(winners.getFirst());
            var subtitle =
                    winners.isEmpty()
                            ? Component.empty()
                            : tr(
                                    "win",
                                    String.join(", ", winners.stream().map(names::get).toList()),
                                    score / 50);
            announceTitle(tr(score == COMPLETE ? "complete" : "deadline"), subtitle, 1);
            celebrate(0);
        }
    }

    private void motion(Player player) {
        var id = player.getUniqueId();
        var campus = net.stunts.campus();
        if (campus != null && campus.warp(id) != null) {
            var from = player.getLocation();
            var to = effects.at(campus.warp(id), .02);
            to.setYaw(from.getYaw());
            to.setPitch(from.getPitch());
            world.spawnParticle(
                    Particle.REVERSE_PORTAL, from.add(0, .8, 0), 32, .28, .53, .28, .09);
            teleport(player, to);
            player.playSound(
                    player,
                    Sound.ENTITY_ENDERMAN_TELEPORT,
                    .72f,
                    net.event() == Event.REWIND ? .68f : 1.48f);
            DubkiEffects.ring(to.add(0, .26, 0), .84, 14, Color.FUCHSIA);
        }
        var move = net.stunts.impulse(id);
        if (move == null) return;
        var event = net.event();
        if (event != Event.CLOUD && runners.get(id).shield > elapsed()) {
            if (move.up() > 0) player.playSound(player, Sound.ITEM_SHIELD_BLOCK, .72f, 1.43f);
            return;
        }
        var impulse = new Vector(move.flat().x(), move.up(), move.flat().z());
        if (event == Event.BIN && move.up() == 0) {
            var current = player.getVelocity();
            player.setVelocity(impulse.add(current.clone().multiply(.45)).setY(current.getY()));
            return;
        }
        player.setVelocity(impulse);
        if (event == Event.LETTER) notice(player, tr("letter.miss").color(RED));
        var at = player.getLocation();
        switch (event) {
            case CLOUD -> {
                player.playSound(player, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, .68f, 1.38f);
                world.spawnParticle(Particle.CLOUD, at, 19, .37, .07, .37, .09);
            }
            case BIN -> world.playSound(at, Sound.ENTITY_PLAYER_BURP, .8f, .62f);
            case CABLE ->
                    player.playSound(player, Sound.ENTITY_FISHING_BOBBER_RETRIEVE, .75f, .86f);
            default -> {
                player.playSound(player, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, .88f, .71f);
                world.spawnParticle(Particle.CRIT, at.add(0, .92, 0), 20, .24, .35, .24, .19);
            }
        }
    }

    private void dodge(Player player, Point at, double height) {
        var runner = runners.get(player.getUniqueId());
        if (runner.resolvedWave == net.wave()) return;
        if (!net.touchesWave(at)) {
            if (runner.warnedWave != net.wave() && runner.shield <= elapsed() && net.waveSoon(at)) {
                runner.warnedWave = net.wave();
                DubkiBass.jump(player);
            }
            return;
        }
        // Resolve on first contact. Landing on the trailing edge is a successful jump.
        runner.resolvedWave = net.wave();
        if (runner.shield > elapsed()) return;
        if (!net.hitsWave(at, height)) {
            player.playSound(player, Sound.BLOCK_NOTE_BLOCK_CHIME, .74f, 1.9f);
            return;
        }
        var loc = player.getLocation();
        var push =
                loc.toVector()
                        .subtract(effects.at(net.layout.center(Site.HUB), 0).toVector())
                        .setY(0);
        if (push.lengthSquared() > .01) push.normalize().multiply(.95);
        else push = forward(player).multiply(-.95);
        player.setVelocity(push.setY(.38));
        player.playSound(player, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, .6f, .8f);
        player.spawnParticle(Particle.NOTE, loc.add(0, 1, 0), 8, .25, .2, .25, 0);
    }

    private void celebrate(int frame) {
        if (frame >= 30) {
            finish(List.of());
            return;
        }
        if (frame > 16 || frame % 4 != 0) return;
        var result = roundResult();
        for (var player : alivePlayers())
            if (result.place(player.getUniqueId()) == 1) DubkiEffects.celebrate(player, frame);
    }

    private void feedback(Player player, int before) {
        UUID id = player.getUniqueId();
        var runner = runners.get(id);
        int speed = net.rate(id);
        if (speed > 0 && (runner.previousRate <= 0 || net.link(id) != runner.previousSite)) {
            player.playSound(player, Sound.BLOCK_NOTE_BLOCK_BIT, .55f, 1.6f);
            player.spawnParticle(
                    Particle.ELECTRIC_SPARK,
                    player.getLocation().add(0, .5, 0),
                    10,
                    .25,
                    .12,
                    .25,
                    .07);
        } else if (speed <= 0 && runner.previousRate > 0 && net.link(id) != null) {
            player.playSound(player, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, .62f, .7f);
            runner.noticedUntil = 0;
        }
        runner.previousRate = speed;
        runner.previousSite = net.link(id);
        if (net.stunts.award(id) > 0) {
            String reward = DubkiHud.key(net.event()) + ".win";
            if (net.event() == Event.CAPTCHA && net.eventAge() >= DubkiStunts.JUMP)
                reward = net.stunts.certified(id) ? "captcha.error" : "captcha.human";
            notice(player, tr(reward).color(GOLD));
            DubkiEffects.pickup(player, 3);
            DubkiEffects.ring(player.getLocation().add(0, .4, 0), 1.24, 16, Color.LIME);
        } else if (net.tookPaper(id)) {
            player.playSound(player, Sound.ITEM_BOOK_PAGE_TURN, .85f, 1.2f);
            DubkiEffects.pickup(player, 1);
            notice(player, tr("paper").color(GOLD));
        } else if (net.bonus(id) > 0) {
            if (runner.lastPickup < 0) player.sendMessage(tr("roaming_tip").color(GOLD));
            runner.chain = elapsed() - runner.lastPickup <= 100 ? runner.chain + 1 : 1;
            runner.lastPickup = elapsed();
            DubkiEffects.pickup(player, runner.chain);
            boolean doublePay = net.event() == Event.STIPEND;
            if (net.bonus(id) == (doublePay ? 2 : 1) * ROAMING_BURST) {
                DubkiEffects.ring(player.getLocation().add(0, .2, 0), 1.4, 18, Color.ORANGE);
                player.playSound(player, Sound.BLOCK_NOTE_BLOCK_BELL, .6f, 1.9f);
                notice(player, tr(doublePay ? "double_roaming" : "roaming").color(GOLD));
            } else notice(player, tr(doublePay ? "double_pick" : "pick").color(AQUA));
        }
        if (net.progress(id) / 1250 > before / 1250) {
            player.playSound(
                    player, Sound.BLOCK_NOTE_BLOCK_CHIME, .7f, 1 + net.progress(id) / 5000f);
            DubkiEffects.ring(player.getLocation().add(0, .2, 0), 1.05, 15, Color.YELLOW);
        }
        if (net.running(id))
            world.spawnParticle(
                    Particle.ELECTRIC_SPARK,
                    player.getLocation().add(0, .16, 0),
                    4,
                    .12,
                    .1,
                    .12,
                    .045);
        else if (speed != 0) effects.stream(player, net.link(id), net.time(), speed);
        if (runner.shield > elapsed()) {
            DubkiEffects.ring(player.getLocation().add(0, .6, 0), .65, 7, Color.PURPLE);
        }
        var detail =
                runner.noticedUntil > elapsed()
                        ? runner.notice
                        : runner.shield > elapsed() && speed > 0
                                ? tr("shielded", (runner.shield - elapsed() + 19) / 20)
                                        .color(LIGHT_PURPLE)
                                : null;
        int slot = player.getInventory().getHeldItemSlot();
        if (slot != runner.heldSlot) {
            runner.heldSlot = slot;
            runner.hintUntil = elapsed() + 30;
        }
        if (runner.noticedUntil <= elapsed()
                && runner.hintUntil > elapsed()
                && (slot == 0 || slot == 1 && runner.gadget != null)) {
            detail =
                    slot == 0
                            ? tr("use.dash").color(AQUA)
                            : tr("use." + DubkiHud.key(runner.gadget)).color(LIGHT_PURPLE);
        } else if (runner.noticedUntil <= elapsed()) {
            var objective = objective(player);
            if (objective != null) detail = objective;
        }
        if (detail == null && net.rate(id) <= 0) {
            var loc = player.getLocation();
            var at = point(loc);
            var goal = net.guide(id);
            if (goal != null) {
                var destination = net.layout.center(goal);
                var arrow =
                        ParkourGuide.direction(
                                loc.getYaw(), destination.x() - at.x(), destination.z() - at.z());
                detail =
                        tr(
                                        net.link(id) == null || net.link(id) == Site.HUB
                                                ? "guide"
                                                : "reroute",
                                        Component.text(arrow, GREEN),
                                        DubkiHud.name(goal).color(GREEN))
                                .color(net.link(id) == null ? WHITE : RED);
                effects.path(player, goal);
            } else if (net.event() == Event.BLACKOUT) detail = tr("closed").color(RED);
        }
        player.sendActionBar(DubkiHud.action(net, id, detail));
    }

    private Component objective(Player player) {
        var id = player.getUniqueId();
        var stunts = net.stunts;
        var event = net.event();
        if (event == null) return null;
        var loc = player.getLocation();
        var at = point(loc);
        if (event == Event.PHONE && mobile != null && net.link(id) != Site.PHONE)
            return tr(
                            "guest_tip",
                            DubkiHud.arrow(at, loc.getYaw(), point(mobile.getLocation())),
                            mobile.getName())
                    .color(LIGHT_PURPLE);
        if ((event == Event.GOOSE || event == Event.AD) && stunts.actor() != null) {
            if (id.equals(stunts.carrier())) return tr("goose.run").color(GOLD);
            String key =
                    event == Event.AD
                            ? "ad.find"
                            : stunts.carrier() == null ? "goose.find" : "goose.steal";
            return tr(key, DubkiHud.arrow(at, loc.getYaw(), stunts.actor())).color(YELLOW);
        }
        var partner = stunts.partner(id);
        if (partner != null) {
            return tr(
                            "cable.tight",
                            DubkiHud.arrow(at, loc.getYaw(), partner.at()),
                            names.get(partner.id()))
                    .color(RED);
        }
        return DubkiHud.objective(net, id, at, loc.getYaw(), player.isSneaking());
    }

    private void updateHost(List<Player> players) {
        if (mobile != null && !mobile.getUniqueId().equals(net.host())) clearHost();
        if (net.host() == null) return;
        if (mobile == null) {
            mobile =
                    players.stream()
                            .filter(p -> net.host().equals(p.getUniqueId()))
                            .findFirst()
                            .orElseThrow();
            mobile.setGlowing(true);
            mobile.sendMessage(tr("host_tip").color(LIGHT_PURPLE));
        }
        var at = mobile.getLocation();
        DubkiEffects.ring(at.clone().add(0, .15, 0), 4, 24, Color.FUCHSIA);
        world.spawnParticle(Particle.END_ROD, at.add(0, 2.4, 0), 5, .17, .2, .17, .04);
    }

    private void clearHost() {
        if (mobile != null) mobile.setGlowing(runners.get(mobile.getUniqueId()).glowing);
        mobile = null;
    }

    @Override
    public PartyRoundResult roundResult() {
        var eligible = context.eligible();
        if (standings != null) eligible.retainAll(standings.survivors());
        if (names.size() > 1 && eligible.size() == 1 && !net.done())
            return new PartyRoundResult(List.of(List.copyOf(eligible)));
        return net.result(eligible);
    }

    @Override
    List<Component> sidebarLines(Player viewer, Component line) {
        var id = viewer.getUniqueId();
        var lines = new ArrayList<Component>();
        lines.add(tr("board", tr("file"), net.progress(id) / 50).color(AQUA));
        var runner = runners.get(id);
        lines.add(
                runner != null && runner.dash > elapsed()
                        ? tr("timer", tr("dash"), (runner.dash - elapsed() + 19) / 20).color(GRAY)
                        : tr("dash_hint").color(GREEN));
        if (runner != null && runner.gadget != null)
            lines.add(tr("new", tr("slot." + DubkiHud.key(runner.gadget))).color(LIGHT_PURPLE));
        else lines.add(tr("diamond_hint").color(AQUA));
        lines.add(Component.empty());
        for (var site : net.layout.oaks) lines.add(DubkiHud.row(net, site));
        lines.add(Component.empty());
        var top = net.result(standings.survivors());
        int limit = lines.size() + 3;
        for (var group : top.places())
            for (var who : group) {
                if (lines.size() >= limit) break;
                lines.add(
                        tr("place", top.place(who), names.get(who), net.progress(who) / 50)
                                .color(id.equals(who) ? GOLD : WHITE));
            }
        return lines;
    }

    private void notice(Player player, Component message) {
        Runner runner = runners.get(player.getUniqueId());
        runner.notice = message;
        runner.noticedUntil = elapsed() + 18;
        player.sendActionBar(DubkiHud.action(net, player.getUniqueId(), message));
    }

    private boolean active(Player p) {
        return playing() && !net.done() && alive(p) && world.equals(p.getWorld());
    }

    private static Vector forward(Player p) {
        double yaw = Math.toRadians(p.getLocation().getYaw());
        return new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
    }

    @Override
    protected void handleMove(PlayerMoveEvent event) {
        var p = event.getPlayer();
        if (!active(p)
                || net.event() == Event.CLOUD
                || net.preview() == Event.CLOUD
                || net.event() == Event.NOODLES
                || net.preview() == Event.NOODLES
                || !p.isSprinting()
                || !net.layout.boost(point(event.getTo()))
                || net.layout.boost(point(event.getFrom()))) return;
        var runner = runners.get(p.getUniqueId());
        if (elapsed() < runner.boost) return;
        runner.boost = elapsed() + 18;
        runner.trail = elapsed() + 8;
        DubkiEffects.dash(p, forward(p).multiply(.98).setY(.19));
        notice(p, tr("launch").color(GOLD));
    }

    private boolean button(Player p, Entity target) {
        if (show == null || !show.isButton(target)) return false;
        if (active(p)
                && p.getLocation().distanceSquared(target.getLocation()) <= 18
                && p.hasLineOfSight(target)
                && net.stunts.click(p.getUniqueId(), point(p.getLocation()))) {
            var at = target.getLocation().add(0, 1, 0);
            world.spawnParticle(Particle.CRIT, at, 12, .21, .23, .21, .12);
            world.playSound(
                    at,
                    net.event() == Event.COOKIE
                            ? Sound.ENTITY_SLIME_JUMP
                            : Sound.BLOCK_STONE_BUTTON_CLICK_ON,
                    .7f,
                    1.22f);
            runners.get(p.getUniqueId()).inputLock = elapsed() + 3;
        }
        return true;
    }

    @Override
    public void onPrePlayerAttackEntity(PrePlayerAttackEntityEvent event) {
        event.setCancelled(true);
        Player p = event.getPlayer();
        if (button(p, event.getAttacked())) return;
        if (!active(p)
                || !(event.getAttacked() instanceof Player target)
                || !active(target)
                || !p.hasLineOfSight(target)
                || p.getLocation().distanceSquared(target.getLocation()) > 12.25) return;
        var attacker = runners.get(p.getUniqueId());
        var victim = runners.get(target.getUniqueId());
        if (attacker.punch > elapsed() || victim.safe > elapsed()) return;
        attacker.punch = elapsed() + 14;
        if (blocked(p, target)) return;
        victim.safe = elapsed() + 16;
        target.setVelocity(forward(p).multiply(.85).setY(.31));
        var at = target.getLocation().add(0, 1, 0);
        world.spawnParticle(Particle.CRIT, at, 12, .2, .15, .2, .13);
        world.playSound(at, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, .65f, 1.35f);
        if (net.stunts.steal(p.getUniqueId(), target.getUniqueId())) {
            notice(p, tr("goose.run").color(GOLD));
            notice(target, tr("goose.lost").color(RED));
            DubkiEffects.cable(target.getEyeLocation(), p.getEyeLocation(), Color.ORANGE);
        }
        if (net.copy(p.getUniqueId(), target.getUniqueId())) {
            notice(p, tr("copied").color(AQUA));
            notice(target, tr("stolen").color(RED));
            DubkiEffects.cable(target.getEyeLocation(), p.getEyeLocation(), Color.YELLOW);
            world.playSound(at, Sound.ITEM_BOOK_PAGE_TURN, 1, 1.5f);
        }
    }

    private boolean blocked(Player p, Player target) {
        if (runners.get(target.getUniqueId()).shield <= elapsed()) return false;
        world.playSound(target.getLocation(), Sound.ITEM_SHIELD_BLOCK, .75f, 1.25f);
        notice(p, tr("blocked").color(LIGHT_PURPLE));
        return true;
    }

    @Override
    public void onPlayerInteract(PlayerInteractEvent event) {
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND && event.getAction().isRightClick())
            use(event.getPlayer());
    }

    @Override
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
        event.setCancelled(true);
        if (button(event.getPlayer(), event.getRightClicked())) return;
        if (event.getHand() == EquipmentSlot.HAND) use(event.getPlayer());
    }

    private void use(Player p) {
        if (!active(p)) return;
        Runner runner = runners.get(p.getUniqueId());
        int slot = p.getInventory().getHeldItemSlot();
        if (elapsed() < runner.inputLock) return;
        if ((slot == 0 || !gadgets()) && elapsed() >= runner.dash) {
            runner.dash = elapsed() + DASH_TICKS;
            runner.trail = elapsed() + 12;
            p.setCooldown(Material.FEATHER, DASH_TICKS);
            DubkiEffects.dash(p, forward(p).multiply(1.32).setY(.23));
        } else if (slot == 1 && runner.gadget != null && activate(p, runner)) {
            // Both interaction events may arrive for the same click after selecting slot one.
            runner.inputLock = elapsed() + 3;
            runner.gadget = null;
            runner.heldSlot = 0;
            runner.hintUntil = 0;
            p.getInventory().setItem(1, null);
            p.getInventory().setHeldItemSlot(0);
        }
    }

    private boolean activate(Player p, Runner runner) {
        if (runner.gadget == Gadget.BLOCK) {
            runner.shield = elapsed() + 100;
            world.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_RESONATE, .85f, 1.35f);
            return true;
        }
        if (runner.gadget == Gadget.DDOS) {
            Site site = aimOak(p);
            if (site == null || !net.jam(site)) {
                notice(p, tr(site == null || net.speed(site) <= 0 ? "aim_oak" : "busy").color(RED));
                return false;
            }
            var at = effects.at(net.layout.center(site), 1);
            DubkiEffects.cable(p.getEyeLocation(), at, Color.RED);
            world.playSound(at, Sound.BLOCK_BEACON_DEACTIVATE, .65f, 1.5f);
            return true;
        }
        Player target = PartyTargeting.select(p, alivePlayers(), 12);
        if (target == null || !active(target)) {
            notice(p, tr("aim").color(YELLOW));
            return false;
        }
        if (blocked(p, target)) return false;
        var start = p.getLocation();
        var end = target.getLocation();
        boolean swap = runner.gadget == Gadget.SWAP;
        DubkiEffects.cable(
                p.getEyeLocation(), target.getEyeLocation(), swap ? Color.FUCHSIA : Color.AQUA);
        if (swap) {
            teleport(p, end.clone().setDirection(start.getDirection()));
            teleport(target, start.clone().setDirection(end.getDirection()));
            world.playSound(end, Sound.ENTITY_ENDERMAN_TELEPORT, .5f, 1.5f);
        } else {
            var pull = start.toVector().subtract(end.toVector()).setY(0);
            if (pull.lengthSquared() < .01) return false;
            double power = Math.clamp(pull.length() * .18, .65, 1.6);
            target.setVelocity(pull.normalize().multiply(power).setY(.32));
            world.playSound(start, Sound.ENTITY_FISHING_BOBBER_RETRIEVE, .8f, .85f);
        }
        notice(target, tr(swap ? "swapped" : "pulled", p.getName()).color(LIGHT_PURPLE));
        return true;
    }

    private Site aimOak(Player p) {
        var facing = forward(p);
        Site best = null;
        double alignment = .84;
        for (var site : net.layout.oaks) {
            var delta =
                    effects.at(net.layout.center(site), 0)
                            .toVector()
                            .subtract(p.getLocation().toVector())
                            .setY(0);
            if (delta.lengthSquared() < .01) continue;
            double dot = facing.dot(delta.normalize());
            if (dot > alignment) {
                best = site;
                alignment = dot;
            }
        }
        return best;
    }

    @Override
    void playerOut(Player player) {
        if (show != null) show.release(player);
        if (player.equals(mobile)) clearHost();
        player.setCooldown(Material.FEATHER, 0);
    }

    @Override
    void cleanup() {
        if (net != null && names.size() > 1 && !services.isTest()) {
            var seen = net.playedEvents();
            if (!seen.isEmpty()) lastMatch = seen;
        }
        clearHost();
        for (var player : alivePlayers()) player.setCooldown(Material.FEATHER, 0);
        if (show != null) show.close(net.layout, alivePlayers());
        if (effects != null) effects.close();
    }
}
