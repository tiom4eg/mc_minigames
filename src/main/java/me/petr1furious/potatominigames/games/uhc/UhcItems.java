package me.petr1furious.potatominigames.games.uhc;

import com.destroystokyo.paper.profile.PlayerProfile;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.consumable.ConsumeEffect;

import me.petr1furious.potatominigames.core.command.CommandFailure;
import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

import org.bukkit.Axis;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

final class UhcItems {
    private static final int APPLE_BONUS_ROLL = 50;
    private static final int MAX_TRUNK_RADIUS = 4;
    private static final int MAX_TRUNK_HEIGHT = 32;
    private static final int MAX_LOGS = 96;
    private static final BlockFace[] TRUNK_NEIGHBORS = {
        BlockFace.UP,
        BlockFace.NORTH,
        BlockFace.SOUTH,
        BlockFace.EAST,
        BlockFace.WEST,
        BlockFace.DOWN
    };

    private final UhcSettings settings;
    private final NamespacedKey headKey;
    private final NamespacedKey trophyKey;
    private final Plugin plugin;
    private final Predicate<Player> canUseItems;
    private final Set<Block> placedLogs = new HashSet<>();
    private boolean felling;

    UhcItems(
            UhcSettings settings,
            NamespacedKey headKey,
            Plugin plugin,
            Predicate<Player> canUseItems) {
        this.settings = settings;
        this.headKey = headKey;
        this.trophyKey = new NamespacedKey(plugin, "uhc_player_head");
        this.plugin = plugin;
        this.canUseItems = canUseItems;
    }

    void onBlockPlace(BlockPlaceEvent event) {
        // Placing a trophy skull would strip its crafting marker.
        if (isTrophy(event.getItemInHand())) {
            event.setCancelled(true);
            return;
        }
        if (settings.timber() && Tag.LOGS.isTagged(event.getBlockPlaced().getType())) {
            placedLogs.add(event.getBlockPlaced());
        }
    }

    void onBlockDrops(BlockDropItemEvent event) {
        Material source = event.getBlockState().getType();
        if (Tag.LEAVES.isTagged(source)) {
            if (rollLeafApple(event.getBlock().getWorld())) {
                for (Item drop : event.getItems()) {
                    // Harvesting the leaf block itself (shears or Silk Touch) cannot give apples.
                    if (drop.getItemStack().getType() == source) return;
                }
                var block = event.getBlock();
                Item apple =
                        block.getWorld()
                                .createEntity(block.getLocation().add(0.5, 0.5, 0.5), Item.class);
                apple.setItemStack(ItemStack.of(Material.APPLE));
                apple.setPickupDelay(10);
                event.getItems().add(apple);
            }
            return;
        }
        if (settings.cutClean()) {
            switch (source) {
                case IRON_ORE, DEEPSLATE_IRON_ORE ->
                        smelt(event, Material.RAW_IRON, Material.IRON_INGOT);
                case GOLD_ORE, DEEPSLATE_GOLD_ORE ->
                        smelt(event, Material.RAW_GOLD, Material.GOLD_INGOT);
                case COPPER_ORE, DEEPSLATE_COPPER_ORE ->
                        smelt(event, Material.RAW_COPPER, Material.COPPER_INGOT);
                default -> {}
            }
        }
        if (!settings.timber() || !Tag.LOGS.isTagged(source)) return;
        Block root = event.getBlock();
        Material leaves = leavesFor(source);
        if (placedLogs.remove(root)
                || felling
                || leaves == null
                || !upright(event.getBlockState().getBlockData())
                || !rooted(root)) return;

        Player player = event.getPlayer();
        var inventory = player.getInventory();
        Material axe = inventory.getItemInMainHand().getType();
        if (player.getGameMode() != GameMode.SURVIVAL || !Tag.ITEMS_AXES.isTagged(axe)) return;
        int slot = inventory.getHeldItemSlot();
        // Break extras outside the original break's drop capture, and only if its drops were
        // allowed.
        plugin.getServer()
                .getScheduler()
                .runTask(
                        plugin,
                        () -> {
                            if (event.isCancelled()
                                    || !canFell(player, root, slot, axe)
                                    || !accessible(root)
                                    || !root.isEmpty()
                                    || player.getLocation().distanceSquared(root.getLocation())
                                            > 64.0) return;
                            fell(player, root, source, leaves, slot, axe);
                        });
    }

    void onLeavesDecay(Block block) {
        World world = block.getWorld();
        if (rollLeafApple(world)) {
            world.dropItemNaturally(
                    block.getLocation().add(0.5, 0.5, 0.5), ItemStack.of(Material.APPLE));
        }
    }

    private static boolean rollLeafApple(World world) {
        return ThreadLocalRandom.current().nextInt(APPLE_BONUS_ROLL) == 0
                && Boolean.TRUE.equals(world.getGameRuleValue(GameRules.BLOCK_DROPS));
    }

    private static void smelt(BlockDropItemEvent event, Material raw, Material result) {
        // Vanilla has already resolved Silk Touch, Fortune and the correct-tool check.
        for (var entity : event.getItems()) {
            ItemStack item = entity.getItemStack();
            if (item.getType() == raw) entity.setItemStack(item.withType(result));
        }
    }

    void onEntityDeath(EntityDeathEvent event) {
        EntityType source = event.getEntityType();
        if (!settings.cutClean() || source == EntityType.PLAYER) return;
        for (var drops = event.getDrops().listIterator(); drops.hasNext(); ) {
            ItemStack item = drops.next();
            Material cooked = cookedDrop(source, item.getType());
            if (cooked != null) drops.set(item.withType(cooked));
        }
    }

    private static Material cookedDrop(EntityType source, Material item) {
        return switch (item) {
            case BEEF ->
                    source == EntityType.COW || source == EntityType.MOOSHROOM
                            ? Material.COOKED_BEEF
                            : null;
            case PORKCHOP ->
                    source == EntityType.PIG || source == EntityType.HOGLIN
                            ? Material.COOKED_PORKCHOP
                            : null;
            case CHICKEN -> source == EntityType.CHICKEN ? Material.COOKED_CHICKEN : null;
            case MUTTON -> source == EntityType.SHEEP ? Material.COOKED_MUTTON : null;
            case RABBIT -> source == EntityType.RABBIT ? Material.COOKED_RABBIT : null;
            case COD ->
                    switch (source) {
                        case COD, DOLPHIN, POLAR_BEAR, GUARDIAN, ELDER_GUARDIAN ->
                                Material.COOKED_COD;
                        default -> null;
                    };
            case SALMON ->
                    switch (source) {
                        case SALMON, POLAR_BEAR, GUARDIAN, ELDER_GUARDIAN -> Material.COOKED_SALMON;
                        default -> null;
                    };
            default -> null;
        };
    }

    void onLootGenerate(LootGenerateEvent event) {
        event.getLoot()
                .removeIf(
                        item -> item != null && item.getType() == Material.ENCHANTED_GOLDEN_APPLE);
    }

    void onPickup(EntityPickupItemEvent event) {
        if (event.getItem().getItemStack().getType() == Material.ENCHANTED_GOLDEN_APPLE) {
            event.setCancelled(true);
        }
    }

    void onConsume(PlayerItemConsumeEvent event) {
        if (event.getItem().getType() == Material.ENCHANTED_GOLDEN_APPLE) {
            event.setCancelled(true);
            event.getPlayer()
                    .sendActionBar(
                            I18n.tr("uhc.item.enchanted_apple_disabled").color(NamedTextColor.RED));
        }
    }

    void onPlayerDeath(PlayerDeathEvent event, boolean enemyKill) {
        if (enemyKill) event.getDrops().add(playerHead(event.getPlayer().getPlayerProfile()));
    }

    ItemStack playerHead(PlayerProfile profile) {
        ItemStack head = ItemStack.of(Material.PLAYER_HEAD);
        head.editMeta(
                SkullMeta.class,
                meta -> {
                    meta.setPlayerProfile(profile);
                    meta.getPersistentDataContainer()
                            .set(trophyKey, PersistentDataType.BYTE, (byte) 1);
                });
        return head;
    }

    void registerRecipe() throws CommandFailure {
        var recipe = new ShapedRecipe(headKey, goldenHead());
        recipe.shape("GGG", "GHG", "GGG");
        recipe.setIngredient('G', Material.GOLD_INGOT);
        recipe.setIngredient('H', Material.PLAYER_HEAD);
        if (!Bukkit.addRecipe(recipe, true))
            throw new CommandFailure(I18n.tr("uhc.recipe.unavailable"));
    }

    void unregisterRecipe() {
        Bukkit.removeRecipe(headKey, true);
    }

    boolean isGoldenHeadRecipe(Recipe recipe) {
        return recipe instanceof Keyed keyed && keyed.getKey().equals(headKey);
    }

    boolean mayCraft(Player player, ItemStack[] matrix) {
        // The server already matched the eight ingots and the skull material.
        return canUseItems.test(player) && matrix.length == 9 && isTrophy(matrix[4]);
    }

    private boolean isTrophy(ItemStack item) {
        return item != null
                && item.getType() == Material.PLAYER_HEAD
                && item.getPersistentDataContainer().has(trophyKey, PersistentDataType.BYTE);
    }

    private ItemStack goldenHead() {
        ItemStack head = ItemStack.of(Material.GOLDEN_APPLE);
        var name = I18n.tr("uhc.item.golden_head");
        head.editMeta(
                meta -> {
                    meta.displayName(
                            name.fallback(I18n.plain(name, Locale.ENGLISH))
                                    .color(NamedTextColor.GOLD)
                                    .decoration(TextDecoration.ITALIC, false));
                    meta.getPersistentDataContainer()
                            .set(headKey, PersistentDataType.BYTE, (byte) 1);
                });
        // Native consumption retains the vanilla hunger and absorption effects, consumes exactly
        // one item on success, and cannot apply regeneration if another plugin cancels the event.
        var vanilla = head.getData(DataComponentTypes.CONSUMABLE);
        head.setData(
                DataComponentTypes.CONSUMABLE,
                vanilla.toBuilder()
                        .addEffect(
                                ConsumeEffect.applyStatusEffects(
                                        List.of(
                                                new PotionEffect(
                                                        PotionEffectType.REGENERATION, 200, 1)),
                                        1.0f)));
        return head;
    }

    private void fell(
            Player player, Block root, Material log, Material leaves, int slot, Material axe) {
        List<Block> trunk = trunk(root, log, leaves);
        if (trunk.isEmpty()) return;
        felling = true;
        try {
            for (Block block : trunk) {
                if (!canFell(player, root, slot, axe)) break;
                if (!naturalLog(block, log)
                        || !block.getWorld().getWorldBorder().isInside(block.getLocation()))
                    continue;
                // Let Paper run the real break pipeline for every log: protection, loot and tool
                // wear.
                if (!player.breakBlock(block)) break;
            }
        } finally {
            felling = false;
        }
    }

    private boolean canFell(Player player, Block root, int slot, Material axe) {
        return player.isOnline()
                && !player.isDead()
                && player.getWorld().equals(root.getWorld())
                && player.getGameMode() == GameMode.SURVIVAL
                && canUseItems.test(player)
                && player.getInventory().getHeldItemSlot() == slot
                && player.getInventory().getItemInMainHand().getType() == axe;
    }

    private List<Block> trunk(Block root, Material log, Material leaves) {
        // Group a single rooted trunk or an unambiguous 2x2 base. A connected branch may extend
        // sideways, but do not join another rooted column or cross a player-placed log.
        List<Block> base = base(root, log);
        List<Block> trunk = new ArrayList<>(base);
        Set<Block> visited = new HashSet<>(trunk);
        int topY = root.getY();
        for (int i = 0; i < trunk.size(); i++) {
            Block current = trunk.get(i);
            for (BlockFace face : TRUNK_NEIGHBORS) {
                Block next = current.getRelative(face);
                if (next.getY() <= root.getY()
                        || next.getY() - root.getY() >= MAX_TRUNK_HEIGHT
                        || Math.abs(next.getX() - root.getX()) > MAX_TRUNK_RADIUS
                        || Math.abs(next.getZ() - root.getZ()) > MAX_TRUNK_RADIUS
                        || !visited.add(next)
                        || !naturalLog(next, log)
                        || separateTrunk(next, root.getY(), log, base)) continue;
                if (trunk.size() == MAX_LOGS) return List.of();
                trunk.add(next);
                topY = Math.max(topY, next.getY());
            }
        }
        if (trunk.size() < 2 || !hasCanopy(trunk, topY, leaves)) return List.of();
        trunk.removeFirst(); // The player's original break already removed this log.
        return trunk;
    }

    private List<Block> base(Block root, Material log) {
        List<Block> base = List.of(root);
        for (int dx = -1; dx <= 1; dx += 2) {
            for (int dz = -1; dz <= 1; dz += 2) {
                Block a = root.getRelative(dx, 0, 0);
                Block b = root.getRelative(0, 0, dz);
                Block c = root.getRelative(dx, 0, dz);
                if (!trunkBase(a, log) || !trunkBase(b, log) || !trunkBase(c, log)) continue;
                if (base.size() != 1) return List.of(root);
                base = List.of(root, a, b, c);
            }
        }
        return base;
    }

    private boolean trunkBase(Block block, Material log) {
        return naturalLog(block, log) && upright(block.getBlockData()) && rooted(block);
    }

    private boolean separateTrunk(Block block, int baseY, Material log, List<Block> base) {
        Block baseLevel = block.getRelative(0, baseY - block.getY(), 0);
        if (base.contains(baseLevel)) return false;
        Block bottom = block;
        while (bottom.getY() > baseY) {
            Block below = bottom.getRelative(BlockFace.DOWN);
            if (!naturalLog(below, log) || !upright(below.getBlockData())) break;
            bottom = below;
        }
        return rooted(bottom);
    }

    private boolean naturalLog(Block block, Material log) {
        return accessible(block) && block.getType() == log && !placedLogs.contains(block);
    }

    private static boolean upright(BlockData data) {
        return data instanceof Orientable orientable && orientable.getAxis() == Axis.Y;
    }

    private static boolean rooted(Block block) {
        if (block.getY() <= block.getWorld().getMinHeight()) return false;
        Material soil = block.getRelative(BlockFace.DOWN).getType();
        return Tag.DIRT.isTagged(soil)
                || soil == Material.MUD
                || soil == Material.MUDDY_MANGROVE_ROOTS
                || soil == Material.MANGROVE_ROOTS;
    }

    private static boolean accessible(Block block) {
        World world = block.getWorld();
        return block.getY() >= world.getMinHeight()
                && block.getY() < world.getMaxHeight()
                && world.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4);
    }

    private static boolean hasCanopy(List<Block> trunk, int topY, Material leaves) {
        for (Block log : trunk) {
            if (log.getY() < topY - 2) continue;
            for (BlockFace face : TRUNK_NEIGHBORS) {
                Block neighbor = log.getRelative(face);
                if (!accessible(neighbor)) continue;
                Material material = neighbor.getType();
                if ((material == leaves
                                || (leaves == Material.OAK_LEAVES
                                        && (material == Material.AZALEA_LEAVES
                                                || material == Material.FLOWERING_AZALEA_LEAVES)))
                        && neighbor.getBlockData() instanceof Leaves data
                        && !data.isPersistent()) return true;
            }
        }
        return false;
    }

    private static Material leavesFor(Material log) {
        return switch (log) {
            case OAK_LOG -> Material.OAK_LEAVES;
            case SPRUCE_LOG -> Material.SPRUCE_LEAVES;
            case BIRCH_LOG -> Material.BIRCH_LEAVES;
            case JUNGLE_LOG -> Material.JUNGLE_LEAVES;
            case ACACIA_LOG -> Material.ACACIA_LEAVES;
            case DARK_OAK_LOG -> Material.DARK_OAK_LEAVES;
            case MANGROVE_LOG -> Material.MANGROVE_LEAVES;
            case CHERRY_LOG -> Material.CHERRY_LEAVES;
            case PALE_OAK_LOG -> Material.PALE_OAK_LEAVES;
            default -> null;
        };
    }
}
