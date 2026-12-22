package me.petr1furious.potatominigames.games.duo;

import me.petr1furious.potatominigames.core.game.SessionServices;
import me.petr1furious.potatominigames.core.text.TimeFormat;
import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

final class MechanicSession extends DuoSession {
    private record Station(
            List<UUID> pair, MechanicArena arena, MechanicRound round, long[] nextPress) {
        int seat(Player player) {
            return pair.indexOf(player.getUniqueId());
        }
    }

    private final List<Station> stations = new ArrayList<>();
    private List<UUID> roster;

    MechanicSession(SessionServices s, DuoConfig c) {
        super(s, c, "mechanic", true);
    }

    @Override
    void buildArena() {
        roster = List.copyOf(names.keySet());
        long seed = random.nextLong();
        for (int i = 0; i < teamCount(); i++) {
            var pair = team(i);
            int offset = i * 48;
            keepDisplaysLoaded(offset, 8, 4);
            var arena = new MechanicArena(world, offset);
            var round = new MechanicRound(new Random(seed));
            stations.add(new Station(pair, arena, round, new long[2]));
            arena.build();
            arena.update(round, 0);
        }
    }

    private Station station(Player player) {
        return stations.get(side(player.getUniqueId()));
    }

    @Override
    Location spawn(int index, int count) {
        UUID player = roster.get(index);
        Station station = stations.get(side(player));
        return station.arena.spawn(station.pair.indexOf(player));
    }

    @Override
    Location viewpoint() {
        var first = stations.getFirst();
        return first.arena.spawn(first.round.mechanic()).add(0, 1, 1);
    }

    @Override
    double outHeight() {
        return 76;
    }

    @Override
    int durationSeconds() {
        return UNTIMED;
    }

    @Override
    float roundProgress() {
        int best = stations.stream().mapToInt(s -> s.round.solved()).max().orElse(0);
        return (float) best / MechanicRound.PANELS;
    }

    private static Component tr(String key, Object... args) {
        return I18n.tr("duo.mechanic." + key, args);
    }

    @Override
    Component instructions() {
        return tr("instructions");
    }

    private Component progress() {
        return standings(stations.stream().mapToInt(s -> s.round.solved()).toArray());
    }

    private Component pairStatus(Station station) {
        return tr("status", station.round.solved(), MechanicRound.PANELS);
    }

    @Override
    Component status() {
        if (teamCount() > 1) return tr("race.status", progress());
        return pairStatus(stations.getFirst());
    }

    static Component finalTime(long playedTicks) {
        return tr("time", Component.text(TimeFormat.clock(playedTicks / 20), NamedTextColor.GOLD));
    }

    @Override
    List<Component> resultLines(Component outcome) {
        return List.of(outcome, finalTime(elapsed()), scoreLine());
    }

    @Override
    Component scoreLine() {
        if (teamCount() > 1) {
            int[] misses = stations.stream().mapToInt(s -> s.round.misses()).toArray();
            return tr("race.score", progress(), standings(misses));
        }
        var round = stations.getFirst().round;
        return tr("result", round.solved(), MechanicRound.PANELS, round.misses());
    }

    @Override
    List<UUID> winners() {
        for (var station : stations) if (station.round.won()) return station.pair;
        return List.of();
    }

    @Override
    void beginPlay() {
        if (teamCount() > 1) say(tr("race.instructions"));
        for (Station station : stations) brief(station);
    }

    @Override
    void playTick(long elapsed) {
        if (elapsed % 30 != 0) return;
        for (Station station : stations)
            if (station.round.panel().kind == MechanicPanel.Kind.CLOCK)
                station.arena.clock(station.round, elapsed);
    }

    private static Component role(boolean mechanic) {
        return mechanic
                ? tr("mechanic").color(NamedTextColor.AQUA)
                : tr("dispatcher").color(NamedTextColor.YELLOW);
    }

    private List<Player> partners(Station station) {
        return alivePlayers().stream().filter(p -> station.seat(p) >= 0).toList();
    }

    private static Component task(MechanicPanel panel, boolean mechanic) {
        return tr((mechanic ? "do." : "direct.") + panel.kind.id()).color(NamedTextColor.GREEN);
    }

    private static Component help(MechanicPanel panel, boolean mechanic) {
        return tr((mechanic ? "control." : "manual.") + panel.kind.id());
    }

    private void brief(Station station) {
        var round = station.round;
        for (Player p : partners(station)) {
            boolean mechanic = station.seat(p) == round.mechanic();
            p.sendActionBar(task(round.panel(), mechanic));
            p.sendMessage(
                    tr("stage." + round.stage())
                            .color(NamedTextColor.GOLD)
                            .append(Component.text(" • "))
                            .append(role(mechanic)));
            p.sendMessage(help(round.panel(), mechanic));
        }
    }

    static List<Component> view(MechanicRound game, int side, Component line) {
        if (side < 0 || side > 1 || game.won()) return List.of(line);
        var panel = game.panel();
        boolean mechanic = side == game.mechanic();
        var lines = new ArrayList<Component>();
        lines.add(line);
        lines.add(tr("stage." + game.stage()).color(NamedTextColor.GOLD));
        lines.add(
                role(mechanic)
                        .append(Component.text(" • "))
                        .append(tr("title." + panel.kind.id())));
        if (panel.kind.steps > 1) lines.add(tr("step", game.step(), panel.kind.steps));
        lines.add(task(panel, mechanic));
        for (var row : panel.view(mechanic)) {
            Component value = Component.text(row.value(), NamedTextColor.WHITE);
            if (row.label().equals("grid")) lines.add(value);
            else {
                String label = "meter." + row.label();
                lines.add(
                        (row.value().isEmpty() ? tr(label) : tr(label, value))
                                .color(NamedTextColor.YELLOW));
            }
        }
        lines.add(tr("controls").color(NamedTextColor.GRAY));
        lines.add(tr("mistakes", game.misses()));
        return List.copyOf(lines);
    }

    @Override
    List<Component> sidebarLines(Player p, Component line) {
        if (!names.containsKey(p.getUniqueId())) return List.of(line);
        var station = station(p);
        if (teamCount() > 1 && playing()) line = pairStatus(station);
        return view(station.round, station.seat(p), line);
    }

    @Override
    public void onPlayerInteract(PlayerInteractEvent event) {
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (!playing()
                || !alive(player)
                || event.getHand() != EquipmentSlot.HAND
                || event.getAction() != Action.RIGHT_CLICK_BLOCK
                || event.getClickedBlock() == null) return;
        var station = station(player);
        var round = station.round;
        var arena = station.arena;
        int side = station.seat(player);
        if (side < 0 || round.won() || elapsed() < station.nextPress[side]) return;
        int key = arena.key(side, event.getClickedBlock());
        if (key < 0) return;
        station.nextPress[side] = elapsed() + 5;
        if (key == MechanicRound.HELP) {
            player.sendMessage(help(round.panel(), side == round.mechanic()));
            return;
        }
        var action = round.press(side, key, elapsed());
        switch (action) {
            case IGNORED -> {
                return;
            }
            case BLOCKED -> {
                if (round.panel().kind == MechanicPanel.Kind.MAZE && side == round.mechanic())
                    cue(
                            station,
                            tr("closed", round.panel().key(true, key, elapsed())),
                            Sound.BLOCK_IRON_DOOR_CLOSE);
                else if (round.panel().kind == MechanicPanel.Kind.POWER && side == round.mechanic())
                    player.sendActionBar(tr("select_bus"));
                return;
            }
            case EDIT -> {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, .55f, 1);
                if (key == MechanicRound.UNDO)
                    cue(station, tr("undone"), Sound.BLOCK_NOTE_BLOCK_BASS);
            }
            case RETRY ->
                    cue(
                            station,
                            tr("fault." + round.panel().kind.id()),
                            Sound.BLOCK_NOTE_BLOCK_BASS);
            case NEXT ->
                    cue(
                            station,
                            tr("next", round.step(), round.panel().kind.steps),
                            Sound.BLOCK_NOTE_BLOCK_PLING);
            case SWAP -> {
                Component swap = tr("swap", round.solved(), MechanicRound.PANELS);
                if (teamCount() == 1) say(swap);
                for (Player p : partners(station)) {
                    if (teamCount() > 1) p.sendMessage(swap.color(NamedTextColor.GOLD));
                    p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, .7f, 1.5f);
                }
                brief(station);
            }
            case WIN -> {
                cue(station, tr("win"), Sound.ENTITY_PLAYER_LEVELUP);
                finish(winners());
                return;
            }
        }
        arena.update(round, elapsed());
        Component line = pairStatus(station);
        for (Player p : partners(station))
            services.sidebar().update(p, title, view(round, station.seat(p), line));
    }

    private void cue(Station station, Component message, Sound sound) {
        for (Player p : partners(station)) {
            p.sendActionBar(message);
            p.playSound(p.getLocation(), sound, .8f, 1);
        }
    }

    @Override
    void cleanup() {
        for (Station station : stations) station.arena.close();
    }
}
