package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.WaitForItRound.TASK_COUNT;
import static me.petr1furious.potatominigames.games.party.WaitForItRound.Task.*;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;

import me.petr1furious.potatominigames.core.game.SessionServices;
import me.petr1furious.potatominigames.games.party.WaitForItRound.Family;
import me.petr1furious.potatominigames.games.party.WaitForItRound.Task;
import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class WaitForItSession extends PartySurvivalSession {
    private static final String KEY = "party.wait_for_it.";

    private static final WaitForItRound.Pace PACE = new WaitForItRound.Pace();
    private final Map<UUID, Integer> bays = new HashMap<>();
    private final Map<UUID, AbstractArrow> arrows = new HashMap<>();
    private WaitForItArena arena;
    private WaitForItRound round;

    WaitForItSession(SessionServices services, PartyConfig config, PartyRoundContext context) {
        super(services, config, "wait_for_it", context);
    }

    @Override
    void buildArena() {
        round =
                new WaitForItRound(
                        names.keySet(),
                        WaitForItRound.selectTasks(random),
                        services.isTest() ? new WaitForItRound.Pace() : PACE);
        arena = new WaitForItArena(world, names.size());
        arena.build();
    }

    @Override
    void preparePlayer(Player player) {
        // The base session spawns each prepared player in increasing index order.
        bays.put(player.getUniqueId(), bays.size());
    }

    @Override
    Location spawn(int index, int count) {
        return arena.spawn(index);
    }

    @Override
    Location viewpoint() {
        return arena.viewpoint();
    }

    @Override
    double outHeight() {
        return WaitForItArena.FLOOR - 4;
    }

    @Override
    long arenaTime() {
        return 6000L;
    }

    @Override
    int durationSeconds() {
        return TASK_COUNT * 15;
    }

    @Override
    boolean survivalAutoFinish() {
        return standings.survivors().isEmpty();
    }

    @Override
    boolean podiumAwards() {
        return true;
    }

    @Override
    Component instructions() {
        return I18n.tr(KEY + "instructions", TASK_COUNT);
    }

    private static final class Attempt {
        Location still;
        long since;
        float yaw;
        double turn;
        long slimeTick = -1;
        int heldTicks;
        long retryAt;
        final Set<Block> hits = new HashSet<>();

        Attempt(Location spawn, long tick) {
            still = spawn;
            since = tick;
            yaw = spawn.getYaw();
        }
    }

    private final Map<UUID, Attempt> attempts = new HashMap<>();

    @Override
    void beginPlay() {
        openCommand(alivePlayers());
    }

    private void openCommand(List<Player> players) {
        if (!round.advance(elapsed())) {
            for (var player : players)
                player.sendMessage(text(I18n.tr(KEY + "total", round.score(player.getUniqueId()))));
            finish(List.of());
            return;
        }
        Task task = round.task();
        restartRoundTimer((int) round.left(elapsed()));
        // Restore normal pushing on contested fields. Keep narrow routes collision-free.
        services.sidebar().setNonCollidingPlayers(task.field() ? List.of() : names.values(), true);
        attempts.clear();
        for (var player : players) {
            clearTaskItems(player);
            clearArrows(player);
        }
        arena.prepare(task, random);
        var tools = new ArrayList<>(toolSequence(task));
        if (!tools.isEmpty()) {
            tools.addAll(
                    List.of(Material.COMPASS, Material.SHEARS, Material.BONE_MEAL, Material.APPLE));
            Collections.shuffle(tools, random);
        }
        for (var player : players) {
            var id = player.getUniqueId();
            var spawn = arena.spawn(bays.get(id));
            teleport(player, spawn);
            attempts.put(id, new Attempt(spawn, elapsed()));
            equipTask(player, task, tools);
            PartyText.showTitle(
                    player,
                    Title.title(
                            Component.empty(),
                            text(taskText(task, "name")),
                            Title.Times.times(
                                    Duration.ZERO,
                                    Duration.ofMillis(1050),
                                    Duration.ofMillis(150))));
            player.playSound(spawn, Sound.BLOCK_NOTE_BLOCK_PLING, .6f, 1.6f);
            showObjective(player);
        }
        onSecondTick(elapsed());
    }

    @Override
    void playTick(long elapsed) {
        var players = alivePlayers();
        if (players.isEmpty()) return;
        if (round.ready(elapsed)) {
            openCommand(players);
            return;
        }
        if (!round.active()) return;
        for (Player player : players) {
            UUID id = player.getUniqueId();
            if (!round.accepts(id, elapsed)) {
                if (elapsed % 20 == 0 && round.done(id)) showObjective(player);
                continue;
            }
            sample(player, attempts.get(id), elapsed);
            if (elapsed % 8 == 0 && !round.done(id)) {
                var cue = arena.guide(bays.get(id), round.count(id));
                if (cue != null)
                    player.spawnParticle(Particle.END_ROD, cue, 4, .18, .12, .18, .005);
            }
            if (elapsed % 20 == 0 && attempts.get(id).retryAt <= elapsed) showObjective(player);
        }
        if (round.settle(elapsed, players.stream().map(Player::getUniqueId).toList())) {
            restartRoundTimer(2);
            for (var player : players) {
                var id = player.getUniqueId();
                clearTaskItems(player);
                clearArrows(player);
                int points = round.award(id);
                var result =
                        I18n.tr(KEY + "award", points, round.score(id))
                                .color(points == 0 ? NamedTextColor.GRAY : NamedTextColor.GREEN);
                PartyText.showTitle(
                        player,
                        Title.title(
                                Component.empty(),
                                result,
                                Title.Times.times(
                                        Duration.ZERO,
                                        Duration.ofMillis(750),
                                        Duration.ofMillis(150))));
                player.playSound(
                        player.getLocation(),
                        Sound.BLOCK_NOTE_BLOCK_BELL,
                        .55f,
                        points > 0 ? 1.6f : .8f);
            }
            onSecondTick(elapsed);
        }
    }

    private void equipTask(Player player, Task task, List<Material> tools) {
        var inventory = player.getInventory();
        inventory.setHeldItemSlot(0);
        switch (task) {
            case FARM, FISH, MILK -> {
                for (int i = 0; i < tools.size(); i++)
                    inventory.setItem(i + 2, new ItemStack(tools.get(i)));
            }
            case MATCH -> give(player, new ItemStack(arena.sample()));
            case PUMPKIN, WEBS -> give(player, new ItemStack(Material.SHEARS));
            case LIGHT -> give(player, new ItemStack(Material.TORCH, task.needed));
            case GARDEN -> {
                int stock = arena.plantingStock();
                for (int slot = 0; stock > 0; slot++, stock -= 64)
                    inventory.setItem(
                            slot, new ItemStack(Material.OAK_SAPLING, Math.min(stock, 64)));
            }
            case SNOW, TUNNEL -> give(player, new ItemStack(Material.DIAMOND_SHOVEL));
            case DIAMOND -> give(player, new ItemStack(Material.IRON_PICKAXE));
            case LOGS, MELON -> give(player, new ItemStack(Material.IRON_AXE));
            case BRIDGE, TOWER, STEPS -> give(player, new ItemStack(Material.OAK_PLANKS, 3));
            case CRAFT ->
                    give(
                            player,
                            new ItemStack(Material.OAK_PLANKS, 3),
                            new ItemStack(Material.STICK, 2));
            case LADDER -> give(player, new ItemStack(Material.STICK, 7));
            case BOOTS -> give(player, new ItemStack(Material.LEATHER, 4));
            case STAIRS -> give(player, new ItemStack(Material.OAK_PLANKS, 6));
            case TARGETS -> {
                give(player, new ItemStack(Material.BOW));
                inventory.setItem(9, new ItemStack(Material.ARROW, 24));
            }
            default -> {}
        }
    }

    static List<Material> toolSequence(Task task) {
        return switch (task) {
            case FARM -> List.of(Material.IRON_HOE, Material.WHEAT_SEEDS, Material.WHEAT);
            case FISH -> List.of(Material.FISHING_ROD, Material.COD, Material.WATER_BUCKET);
            case MILK -> List.of(Material.BUCKET, Material.MILK_BUCKET, Material.CAKE);
            default -> List.of();
        };
    }

    private static void give(Player player, ItemStack... items) {
        for (int i = 0; i < items.length; i++) player.getInventory().setItem(i, items[i]);
    }

    @Override
    Component status() {
        if (!playing() || round.task() == null) return I18n.tr(KEY + "ready");
        return round.active()
                ? I18n.tr(KEY + "clock", round.number(), TASK_COUNT, round.left(elapsed()))
                : I18n.tr(KEY + "results", round.number(), TASK_COUNT);
    }

    static Component scoring(Task task) {
        return I18n.tr(KEY + "scoring." + task.scoring.name().toLowerCase(Locale.ROOT));
    }

    @Override
    List<Component> sidebarLines(Player player, Component line) {
        var task = round.task();
        if (!playing() || task == null) return List.of(line);
        var id = player.getUniqueId();
        var lines = new ArrayList<Component>();
        lines.add(taskText(task, "name").color(NamedTextColor.GOLD));
        lines.add(scoring(task).color(NamedTextColor.AQUA));
        if (alive(player))
            lines.add(I18n.tr(KEY + "total", round.score(id)).color(NamedTextColor.GREEN));
        round.result(context.eligible()).places().stream()
                .flatMap(List::stream)
                .limit(3)
                .forEach(
                        who ->
                                lines.add(
                                        I18n.tr(KEY + "leader", names.get(who), round.score(who))
                                                .color(NamedTextColor.GRAY)));
        return lines;
    }

    static Component objective(Task task, int progress) {
        if (task.needed > 0 && progress >= task.needed)
            return I18n.tr(KEY + "done").color(NamedTextColor.GREEN);
        if (task.needed == 0) return I18n.tr(KEY + "count", taskText(task, "hint"), progress);
        if (task.needed == 1) return taskText(task, "hint");
        var hint =
                switch (task) {
                    case NOD -> I18n.tr(KEY + (progress % 2 == 0 ? "up" : "down"));
                    case FARM, FISH, MILK, GOLD, ICE, HAY, WELL ->
                            taskText(task, "step" + progress);
                    case CORNERS, CHECKPOINTS, SLALOM, PARKOUR ->
                            I18n.tr(
                                    KEY
                                            + switch (progress) {
                                                case 0, 4 -> "green";
                                                case 1 -> "yellow";
                                                case 2 -> "red";
                                                default -> "turn";
                                            });
                    case BRIDGE, STEPS, TOWER ->
                            progress == 3 ? I18n.tr(KEY + "finish") : taskText(task, "hint");
                    default -> taskText(task, "hint");
                };
        return I18n.tr(KEY + "progress", hint, progress, task.needed);
    }

    private void showObjective(Player player) {
        player.sendActionBar(
                objective(round.task(), round.count(player.getUniqueId()))
                        .colorIfAbsent(NamedTextColor.GOLD));
    }

    @Override
    protected void handleMove(PlayerMoveEvent event) {
        var bay = bays.get(event.getPlayer().getUniqueId());
        if (bay != null && !event.isCancelled() && !arena.contains(bay, event.getTo())) {
            event.setTo(event.getFrom().clone().setDirection(event.getTo().getDirection()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void countJump(PlayerJumpEvent event) {
        Player player = event.getPlayer();
        var task = activeTask(player);
        if (task == SKY && player.getLocation().getPitch() < -75) record(player);
        if (task == JUMPS) {
            var floor = event.getFrom().clone().subtract(0, .06, 0).getBlock();
            int strip = 10 - 3 * round.count(player.getUniqueId());
            if (floor.getType() == Material.GOLD_BLOCK
                    && (floor.getZ() == strip || floor.getZ() == strip + 1)) record(player);
        }
    }

    static Material padMaterial(Task task, int step) {
        return switch (task) {
            case GOLD -> step == 0 ? Material.GOLD_BLOCK : Material.BLUE_ICE;
            case ICE -> step == 0 ? Material.BLUE_ICE : Material.HAY_BLOCK;
            case HAY -> step == 0 ? Material.HAY_BLOCK : Material.GOLD_BLOCK;
            default -> throw new IllegalArgumentException(task.key);
        };
    }

    private void sample(Player player, Attempt attempt, long tick) {
        var task = round.task();
        UUID id = player.getUniqueId();
        int bay = bays.get(id);
        var loc = player.getLocation();
        var floor = loc.clone().subtract(0, .06, 0).getBlock();
        int progress = round.count(id);
        var material = floor.getType();
        var point = arena.point(bay, floor);
        boolean grounded = Math.abs(loc.getY() - floor.getY() - 1) < .07;
        boolean hit =
                switch (task) {
                    case BOW_DOWN ->
                            grounded
                                    && material == Material.LIME_CONCRETE
                                    && player.isSneaking()
                                    && loc.getPitch() > 55;
                    case NOD -> progress % 2 == 0 ? loc.getPitch() < -45 : loc.getPitch() > 45;
                    case SPIN -> {
                        attempt.turn += Location.normalizeYaw(loc.getYaw() - attempt.yaw);
                        attempt.yaw = loc.getYaw();
                        yield Math.abs(attempt.turn) >= 345
                                && Math.abs(Location.normalizeYaw(loc.getYaw() - 180)) <= 15;
                    }
                    case FREEZE -> {
                        if (!grounded
                                || material != Material.LIME_CONCRETE
                                || loc.distanceSquared(attempt.still) > .01) {
                            attempt.still = loc;
                            attempt.since = tick;
                        }
                        yield tick - attempt.since >= 25;
                    }
                    case FARM, FISH, MILK -> {
                        var item = player.getInventory().getItemInMainHand().getType();
                        attempt.heldTicks =
                                item == toolSequence(task).get(progress)
                                        ? attempt.heldTicks + 1
                                        : 0;
                        yield attempt.heldTicks == 5;
                    }
                    case FOCUS -> {
                        var block = player.getTargetBlockExact(16);
                        attempt.heldTicks =
                                block != null && arena.target(bay, block)
                                        ? attempt.heldTicks + 1
                                        : 0;
                        yield attempt.heldTicks >= 20;
                    }
                    case GOLD, ICE, HAY -> grounded && material == padMaterial(task, progress);
                    case SPRINT -> point.z() <= 5 && player.isSprinting();
                    case REVERSE, SNEAK -> {
                        boolean correct =
                                task == REVERSE
                                        ? loc.getDirection().getZ() > .55
                                        : player.isSneaking();
                        if (point.z() <= 9 && !correct) teleport(player, arena.spawn(bay));
                        yield point.z() <= 5 && correct;
                    }
                    case SHUTTLE -> progress % 2 == 0 ? point.z() <= 3 : point.z() >= 11;
                    case PAINT -> {
                        if (!grounded
                                || material != Material.WHITE_CONCRETE
                                || !arena.target(bay, floor)) yield false;
                        floor.setType(Material.LIGHT_BLUE_CONCRETE, false);
                        yield true;
                    }
                    case DIVE, BOUNCE, BULLSEYE -> {
                        if (task == BOUNCE && attempt.slimeTick >= 0) {
                            if (loc.getY() > WaitForItArena.FLOOR + 2) yield true;
                            if (tick - attempt.slimeTick < 6) yield false;
                            attempt.slimeTick = -1;
                            teleport(player, arena.spawn(bay));
                            yield false;
                        }
                        if (loc.getY() > WaitForItArena.FLOOR + 1.05) yield false;
                        if (task == DIVE
                                        && loc.getWorld()
                                                        .getBlockAt(
                                                                loc.getBlockX(),
                                                                WaitForItArena.FLOOR,
                                                                loc.getBlockZ())
                                                        .getType()
                                                == Material.WATER
                                || task == BULLSEYE && material == Material.RED_CONCRETE)
                            yield true;
                        if (task == BOUNCE
                                && !player.isSneaking()
                                && material == Material.SLIME_BLOCK) attempt.slimeTick = tick;
                        else teleport(player, arena.spawn(bay));
                        yield false;
                    }
                    case WELL ->
                            progress == 0
                                    ? loc.getY() < WaitForItArena.FLOOR - 1
                                    : loc.getY() >= WaitForItArena.FLOOR + .35;
                    case CLIMB -> grounded && material == Material.LIME_CONCRETE;
                    case LAVA, BEAM -> {
                        if (grounded
                                && (task == LAVA
                                        ? material == Material.RED_CONCRETE
                                        : point.y() == 0)) teleport(player, arena.spawn(bay));
                        yield grounded && material == Material.LIME_CONCRETE;
                    }
                    case BRIDGE, TOWER, STEPS -> {
                        if (task == BRIDGE && grounded && material == Material.BLUE_CONCRETE)
                            teleport(player, arena.spawn(bay));
                        yield progress == 3 && grounded && material == Material.LIME_CONCRETE;
                    }
                    case GATES, TUNNEL, WEBS, HURDLES ->
                            grounded && material == Material.LIME_CONCRETE;
                    case CORNERS, CHECKPOINTS, SLALOM, PARKOUR ->
                            grounded && arena.onPad(bay, progress, floor);
                    default -> false;
                };
        if (hit) record(player);
    }

    @Override
    public void onPlayerInteract(PlayerInteractEvent event) {
        var player = event.getPlayer();
        var task = activeTask(player);
        var block = event.getClickedBlock();
        if (task == null || event.getHand() != EquipmentSlot.HAND) {
            event.setCancelled(true);
            return;
        }
        if (task == TARGETS
                && event.getMaterial() == Material.BOW
                && event.getAction().isRightClick()) return;
        if (block != null && event.useInteractedBlock() != Event.Result.DENY) {
            int bay = bays.get(player.getUniqueId());
            if (event.getAction().isLeftClick()) {
                if (arena.canBreak(bay, block)) return;
                if (task == MUSIC && arena.target(bay, block)) {
                    player.playSound(block.getLocation(), Sound.BLOCK_NOTE_BLOCK_HARP, 1, 1);
                    record(player);
                }
            } else if (event.getAction().isRightClick()) {
                if (task.family == Family.WORKSHOP
                        && block.getType() == Material.CRAFTING_TABLE
                        && arena.contains(bay, block.getLocation())) return;
                if (arena.canPlace(
                        bay, block.getRelative(event.getBlockFace()), event.getMaterial())) return;
                if ((task == ODD || task == MATCH) && arena.choice(bay, block)) {
                    Attempt attempt = attempts.get(player.getUniqueId());
                    if (elapsed() >= attempt.retryAt) {
                        if (arena.target(bay, block)) record(player);
                        else {
                            attempt.retryAt = elapsed() + 20;
                            player.playSound(
                                    player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, .7f, .6f);
                            player.sendActionBar(I18n.tr(KEY + "retry").color(NamedTextColor.RED));
                        }
                    }
                } else if (arena.target(bay, block)) {
                    switch (task) {
                        case GATES -> {
                            return;
                        }
                        case BELL -> {
                            if (event.getBlockFace().getModY() == 0) {
                                record(player);
                                return;
                            }
                        }
                        case PUMPKIN -> {
                            if (event.getMaterial() == Material.SHEARS
                                    && block.getType() == Material.PUMPKIN) {
                                block.setType(Material.CARVED_PUMPKIN, false);
                                record(player);
                            }
                        }
                        case LAMP -> record(player);
                        default -> {}
                    }
                }
            }
        }
        event.setCancelled(true);
    }

    @Override
    protected void handleBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Task task = activeTask(player);
        if (event.isCancelled()
                || task == null
                || !arena.canBreak(bays.get(player.getUniqueId()), event.getBlock())) {
            event.setCancelled(true);
            return;
        }
        event.setDropItems(false);
        event.setExpToDrop(0);
        if (task.family != Family.ESCAPE) record(player);
    }

    @Override
    protected void handleBlockPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        var block = event.getBlockPlaced();
        if (event.isCancelled()
                || !event.canBuild()
                || event.getHand() != EquipmentSlot.HAND
                || activeTask(player) == null
                || !arena.canPlace(bays.get(player.getUniqueId()), block, block.getType())
                || !record(player)) event.setCancelled(true);
    }

    @Override
    public void onEntityShootBow(EntityShootBowEvent event) {
        if (event.isCancelled()) return;
        if (!(event.getEntity() instanceof Player player)
                || activeTask(player) != TARGETS
                || !(event.getProjectile() instanceof AbstractArrow arrow)) {
            event.setCancelled(true);
            return;
        }
        arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        arrows.put(arrow.getUniqueId(), arrow);
    }

    @Override
    public void onProjectileHit(ProjectileHitEvent event) {
        var arrow = arrows.remove(event.getEntity().getUniqueId());
        if (arrow == null) return;
        Block hit = event.getHitBlock();
        if (hit != null
                && arrow.getShooter() instanceof Player player
                && activeTask(player) == TARGETS)
            if (arena.target(bays.get(player.getUniqueId()), hit)
                    && attempts.get(player.getUniqueId()).hits.add(hit)) record(player);
        arrow.remove();
    }

    @Override
    protected void handleInventoryClick(InventoryClickEvent event) {
        // CraftItemEvent also reaches this parent handler list. The craft hook owns the result.
        if (event instanceof CraftItemEvent) return;
        if (!(event.getWhoClicked() instanceof Player player)) {
            event.setCancelled(true);
            return;
        }
        var task = activeTask(player);
        if (!canCraft(task, event.getView())
                || event.getClickedInventory() == null
                || switch (event.getAction()) {
                    case DROP_ALL_CURSOR, DROP_ONE_CURSOR, DROP_ALL_SLOT, DROP_ONE_SLOT -> true;
                    default -> false;
                }) event.setCancelled(true);
    }

    @Override
    protected void handleInventoryDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)
                || !canCraft(activeTask(player), event.getView())
                || !craftingSlotsOnly(
                        event.getRawSlots(), event.getView().getTopInventory().getSize()))
            event.setCancelled(true);
    }

    static boolean craftingSlotsOnly(Set<Integer> slots, int topSize) {
        return !slots.isEmpty() && slots.stream().allMatch(slot -> slot > 0 && slot < topSize);
    }

    @Override
    protected void handleCraftItem(CraftItemEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)
                || !validCraft(activeTask(player), event)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRecipeCrafted(CraftItemEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        var task = activeTask(player);
        if (validCraft(task, event)) record(player);
    }

    private static boolean validCraft(WaitForItRound.Task task, CraftItemEvent event) {
        if (!canCraft(task, event.getView())) return false;
        Material result =
                switch (task) {
                    case CRAFT -> Material.WOODEN_PICKAXE;
                    case LADDER -> Material.LADDER;
                    case BOOTS -> Material.LEATHER_BOOTS;
                    case STAIRS -> Material.OAK_STAIRS;
                    default -> throw new IllegalStateException("No crafting recipe for " + task);
                };
        return event.getRecipe().getResult().getType() == result
                && event.getCurrentItem() != null
                && event.getCurrentItem().getType() == result
                && takeClick(event);
    }

    private static boolean takeClick(InventoryClickEvent event) {
        return switch (event.getAction()) {
            case NOTHING, UNKNOWN -> false;
            default ->
                    switch (event.getClick()) {
                        case LEFT, RIGHT, SHIFT_LEFT, SHIFT_RIGHT -> true;
                        default -> false;
                    };
        };
    }

    private static boolean canCraft(WaitForItRound.Task task, InventoryView view) {
        return task != null
                && task.family == Family.WORKSHOP
                && view.getType() == InventoryType.WORKBENCH;
    }

    private Task activeTask(Player player) {
        var id = player.getUniqueId();
        return playing()
                        && !context.ended()
                        && alive(player)
                        && world.equals(player.getWorld())
                        && bays.containsKey(id)
                        && round.accepts(id, elapsed())
                ? round.task()
                : null;
    }

    private boolean record(Player player) {
        var id = player.getUniqueId();
        if (!round.record(id, elapsed())) return false;
        if (round.done(id))
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, .65f, 1.35f);
        else if (round.task().needed > 0)
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, .6f, 1.4f);
        showObjective(player);
        return true;
    }

    static Component taskText(Task task, String part) {
        return I18n.tr(KEY + "task." + task.key + "." + part);
    }

    private static void clearTaskItems(Player player) {
        player.setItemOnCursor(null);
        player.closeInventory();
        player.getInventory().clear();
    }

    private void clearArrows(Player player) {
        arrows.values()
                .removeIf(
                        arrow -> {
                            if (!player.equals(arrow.getShooter())) return false;
                            arrow.remove();
                            return true;
                        });
    }

    @Override
    void playerOut(Player player) {
        clearArrows(player);
    }

    @Override
    public PartyRoundResult roundResult() {
        return round == null ? PartyRoundResult.empty() : round.result(context.eligible());
    }

    @Override
    void cleanup() {
        services.sidebar().setNonCollidingPlayers(List.of(), false);
        arrows.values().forEach(AbstractArrow::remove);
        arrows.clear();
        for (Player player : alivePlayers())
            if (player.getWorld().equals(world)) clearTaskItems(player);
    }
}
