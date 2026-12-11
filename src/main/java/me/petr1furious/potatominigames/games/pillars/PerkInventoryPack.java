package me.petr1furious.potatominigames.games.pillars;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Llama;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/** Match-local inventory, loot and item manipulation perks driven by the owning perk ticker. */
final class PerkInventoryPack implements Listener, AutoCloseable {
    private record BundleEntry(Material material, int amount) {}

    private static final Material[] RECYCLER_BLOCKS = {
        Material.OAK_PLANKS,
        Material.COBBLESTONE,
        Material.STONE_BRICKS,
        Material.SANDSTONE,
        Material.GLASS,
        Material.TERRACOTTA,
        Material.DEEPSLATE_BRICKS
    };

    private static final Enchantment[] WEAPON_ENCHANTS = {
        Enchantment.SHARPNESS, Enchantment.KNOCKBACK, Enchantment.FIRE_ASPECT
    };
    private static final Enchantment[] BOW_ENCHANTS = {
        Enchantment.POWER, Enchantment.PUNCH, Enchantment.QUICK_CHARGE
    };
    private static final Enchantment[] ARMOR_ENCHANTS = {
        Enchantment.PROTECTION, Enchantment.FEATHER_FALLING, Enchantment.THORNS
    };
    private static final Enchantment[] TOOL_ENCHANTS = {
        Enchantment.EFFICIENCY, Enchantment.UNBREAKING
    };
    private static final Enchantment[] FALLBACK_ENCHANTS = {
        Enchantment.KNOCKBACK, Enchantment.SHARPNESS, Enchantment.UNBREAKING
    };

    private static final List<BundleEntry> BUNDLE_POOL =
            List.of(
                    new BundleEntry(Material.COOKED_BEEF, 3),
                    new BundleEntry(Material.OAK_PLANKS, 10),
                    new BundleEntry(Material.SNOWBALL, 6),
                    new BundleEntry(Material.ARROW, 5),
                    new BundleEntry(Material.GOLDEN_CARROT, 2),
                    new BundleEntry(Material.COBBLESTONE, 10),
                    new BundleEntry(Material.APPLE, 3),
                    new BundleEntry(Material.WIND_CHARGE, 2),
                    new BundleEntry(Material.SLIME_BLOCK, 2));

    private final PillarsPerks perks;
    private final Plugin plugin;
    private final World world;
    private final Supplier<List<Player>> players;
    private final PerkTerrain terrain;

    private final Map<UUID, Long> pinatas = new HashMap<>();
    private final Map<UUID, UUID> pinataOwners = new HashMap<>();
    private final Set<UUID> butterBalls = new HashSet<>();

    private long tick;
    private boolean closed;

    PerkInventoryPack(
            PillarsPerks perks,
            Plugin plugin,
            World world,
            Supplier<List<Player>> players,
            PerkTerrain terrain) {
        this.perks = perks;
        this.plugin = plugin;
        this.world = world;
        this.players = players;
        this.terrain = terrain;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    boolean use(Player p, PerkType type, PlayerInteractEvent e) {
        return switch (type) {
            case PINATA -> pinata(p);
            case COPIER -> copier(p);
            case ENCHANTER -> enchanter(p);
            case RECYCLER -> recycler(p);
            case HOTBAR_SCRAMBLE -> hotbarScramble(p);
            case BUTTER_FINGERS -> butterFingers(p);
            case TAX_COLLECTOR -> taxCollector(p);
            case MYSTERY_BUNDLE -> mysteryBundle(p);
            default -> false;
        };
    }

    void tick(long now) {
        this.tick = now;
        for (var it = pinatas.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            Entity entity = Bukkit.getEntity(entry.getKey());
            if (entity == null || !entity.isValid() || now >= entry.getValue()) {
                if (entity != null) entity.remove();
                pinataOwners.remove(entry.getKey());
                it.remove();
            }
        }
    }

    private boolean pinata(Player p) {
        Location above = p.getLocation().add(0, 2, 0);
        Location at = world.getBlockAt(above).isPassable() ? above : p.getLocation();
        Llama llama =
                world.spawn(
                        at,
                        Llama.class,
                        l -> {
                            l.setPersistent(false);
                            l.setGravity(false);
                            l.setAI(false);
                            var maxHealth = l.getAttribute(Attribute.MAX_HEALTH);
                            if (maxHealth != null) maxHealth.setBaseValue(12);
                            l.setHealth(12);
                            l.customName(
                                    I18n.tr("pillars.effects.feedback.pinata_name")
                                            .color(NamedTextColor.GOLD));
                            l.setCustomNameVisible(true);
                            Llama.Color[] colors = Llama.Color.values();
                            l.setColor(colors[ThreadLocalRandom.current().nextInt(colors.length)]);
                        });
        if (!llama.isValid()) return false;
        pinatas.put(llama.getUniqueId(), tick + 400);
        pinataOwners.put(llama.getUniqueId(), p.getUniqueId());
        world.playSound(at, Sound.ENTITY_LLAMA_AMBIENT, 1f, 1f);
        return true;
    }

    private boolean copier(Player p) {
        ItemStack off = validOffhand(p);
        if (off == null) return false;
        ItemStack copy = off.clone();
        copy.editMeta(meta -> meta.getPersistentDataContainer().remove(PerkItems.GIFT));
        copy.setAmount(copy.getType().isBlock() ? Math.min(8, copy.getMaxStackSize()) : 1);
        give(p, copy);
        world.playSound(p.getLocation(), Sound.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 1f, 1f);
        return true;
    }

    private boolean enchanter(Player p) {
        ItemStack off = validOffhand(p);
        if (off == null) return false;
        Enchantment[] pool = enchantPool(off.getType());
        Enchantment ench = pool[ThreadLocalRandom.current().nextInt(pool.length)];
        int level = ThreadLocalRandom.current().nextInt(1, 3);
        ItemStack enchanted = off.clone();
        enchanted.addUnsafeEnchantment(ench, level);
        p.getInventory().setItemInOffHand(enchanted);
        world.playSound(p.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1f, 1f);
        return true;
    }

    private static Enchantment[] enchantPool(Material material) {
        String name = material.name();
        if (material == Material.BOW || material == Material.CROSSBOW) return BOW_ENCHANTS;
        if (name.endsWith("_SWORD")
                || name.endsWith("_AXE")
                || material == Material.MACE
                || material == Material.TRIDENT
                || name.endsWith("_SPEAR")) {
            return WEAPON_ENCHANTS;
        }
        if (name.endsWith("_HELMET")
                || name.endsWith("_CHESTPLATE")
                || name.endsWith("_LEGGINGS")
                || name.endsWith("_BOOTS")) {
            return ARMOR_ENCHANTS;
        }
        if (name.endsWith("_PICKAXE")
                || name.endsWith("_SHOVEL")
                || name.endsWith("_HOE")
                || material == Material.SHEARS) {
            return TOOL_ENCHANTS;
        }
        return FALLBACK_ENCHANTS;
    }

    private boolean recycler(Player p) {
        ItemStack off = validOffhand(p);
        if (off == null) return false;
        if (off.getAmount() <= 1) {
            p.getInventory().setItemInOffHand(null);
        } else {
            ItemStack remaining = off.clone();
            remaining.setAmount(off.getAmount() - 1);
            p.getInventory().setItemInOffHand(remaining);
        }
        Material block =
                RECYCLER_BLOCKS[ThreadLocalRandom.current().nextInt(RECYCLER_BLOCKS.length)];
        give(p, new ItemStack(block, 16));
        world.playSound(p.getLocation(), Sound.BLOCK_COMPOSTER_FILL_SUCCESS, 1f, 1f);
        return true;
    }

    private boolean hotbarScramble(Player p) {
        Player target = perks.rayTarget(p, 28);
        if (target == null) {
            PillarsPerks.message(p, "opponent_target");
            return false;
        }
        PlayerInventory inv = target.getInventory();
        List<ItemStack> hotbar = new ArrayList<>(9);
        for (int i = 0; i < 9; i++) {
            hotbar.add(inv.getItem(i));
        }
        Collections.shuffle(hotbar);
        for (int i = 0; i < 9; i++) {
            inv.setItem(i, hotbar.get(i));
        }
        PillarsPerks.message(target, "scrambled");
        world.playSound(target.getLocation(), Sound.ENTITY_SHULKER_TELEPORT, 1f, 1f);
        world.playSound(p.getLocation(), Sound.ENTITY_SHULKER_TELEPORT, 1f, 1f);
        return true;
    }

    private boolean butterFingers(Player p) {
        Location eye = p.getEyeLocation();
        Snowball ball =
                world.spawn(
                        eye,
                        Snowball.class,
                        b -> {
                            b.setShooter(p);
                            b.setItem(new ItemStack(Material.HONEY_BOTTLE));
                            b.setVelocity(eye.getDirection().multiply(1.35));
                        });
        if (!ball.isValid()) return false;
        butterBalls.add(ball.getUniqueId());
        perks.track(ball, p, 120);
        world.playSound(eye, Sound.ENTITY_SNOWBALL_THROW, 1f, 1f);
        return true;
    }

    private boolean taxCollector(Player p) {
        int totalCollected = 0;
        for (Player other : players.get()) {
            if (totalCollected >= 12) break;
            if (other.equals(p) || !perks.active(other)) continue;
            PlayerInventory otherInv = other.getInventory();
            int count = 0;
            for (int slot = 0; slot < 36; slot++) {
                ItemStack item = otherInv.getItem(slot);
                if (isTaxableBlock(item)) count += item.getAmount();
            }
            if (count <= 10) continue;
            int toTake = Math.min(2, 12 - totalCollected);
            int takenFromOther = 0;
            for (int slot = 0; slot < 36 && takenFromOther < toTake; slot++) {
                ItemStack item = otherInv.getItem(slot);
                if (!isTaxableBlock(item)) continue;
                int take = Math.min(item.getAmount(), toTake - takenFromOther);
                ItemStack tax = item.clone();
                tax.setAmount(take);
                if (item.getAmount() <= take) {
                    otherInv.setItem(slot, null);
                } else {
                    ItemStack remaining = item.clone();
                    remaining.setAmount(item.getAmount() - take);
                    otherInv.setItem(slot, remaining);
                }
                give(p, tax);
                takenFromOther += take;
                totalCollected += take;
            }
        }
        if (totalCollected == 0) {
            PillarsPerks.message(p, "tax_empty");
            return false;
        }
        world.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_YES, 1f, 1f);
        return true;
    }

    private boolean mysteryBundle(Player p) {
        List<BundleEntry> pool = new ArrayList<>(BUNDLE_POOL);
        Collections.shuffle(pool);
        for (int i = 0; i < 3; i++) {
            BundleEntry entry = pool.get(i);
            give(p, new ItemStack(entry.material(), entry.amount()));
        }
        world.playSound(p.getLocation(), Sound.ITEM_BUNDLE_DROP_CONTENTS, 1f, 1f);
        return true;
    }

    private ItemStack validOffhand(Player p) {
        ItemStack off = p.getInventory().getItemInOffHand();
        if (off == null || off.getType().isAir() || PerkItems.type(off) != null) {
            PillarsPerks.message(p, "offhand_required");
            return null;
        }
        return off;
    }

    private static boolean isTaxableBlock(ItemStack item) {
        return item != null
                && !item.getType().isAir()
                && item.getType().isBlock()
                && PerkItems.type(item) == null;
    }

    private void give(Player p, ItemStack item) {
        for (ItemStack leftover : p.getInventory().addItem(item).values()) {
            world.dropItem(p.getLocation(), leftover);
        }
    }

    private void dropLootStack(Location at) {
        List<ItemStack> loot = perks.randomLoot();
        if (loot.isEmpty()) return;
        ItemStack pick = loot.get(ThreadLocalRandom.current().nextInt(loot.size()));
        world.dropItem(at, pick.clone());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void pinataHit(EntityDamageByEntityEvent e) {
        if (closed || perks.paused()) return;
        if (!pinatas.containsKey(e.getEntity().getUniqueId())) return;
        if (perks.attacker(e.getDamager()) == null) return;
        Location at = e.getEntity().getLocation();
        dropLootStack(at);
        world.spawnParticle(Particle.FIREWORK, at.clone().add(0, 1, 0), 12, 0.3, 0.3, 0.3, 0.05);
        world.playSound(at, Sound.ENTITY_LLAMA_HURT, 1f, 1.1f);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void pinataDeath(EntityDeathEvent e) {
        UUID id = e.getEntity().getUniqueId();
        if (pinatas.remove(id) == null) return;
        pinataOwners.remove(id);
        e.getDrops().clear();
        e.setDroppedExp(0);
        Location at = e.getEntity().getLocation();
        dropLootStack(at);
        dropLootStack(at);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void projectileHit(ProjectileHitEvent e) {
        if (closed || !e.getEntity().getWorld().equals(world) || perks.paused()) return;
        if (!butterBalls.remove(e.getEntity().getUniqueId())) return;
        var shooter = e.getEntity().getShooter();
        e.setCancelled(true);
        e.getEntity().remove();
        if (e.getHitEntity() instanceof Player victim
                && !victim.equals(shooter)
                && perks.active(victim)
                && !perks.invulnerable(victim)) {
            ItemStack held = victim.getInventory().getItemInMainHand();
            if (!held.getType().isAir()) {
                victim.getInventory().setItemInMainHand(null);
                double angle = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
                Vector velocity = new Vector(Math.cos(angle) * 0.35, 0.25, Math.sin(angle) * 0.35);
                Item dropped = world.dropItem(victim.getEyeLocation(), held.clone());
                dropped.setVelocity(velocity);
                dropped.setPickupDelay(15);
                PillarsPerks.message(victim, "dropped_item");
                world.playSound(victim.getLocation(), Sound.BLOCK_HONEY_BLOCK_SLIDE, 1f, 1f);
            }
        }
    }

    void playerGone(Player p) {
        UUID playerId = p.getUniqueId();
        for (var it = pinataOwners.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            if (!entry.getValue().equals(playerId)) continue;
            UUID llamaId = entry.getKey();
            pinatas.remove(llamaId);
            Entity entity = Bukkit.getEntity(llamaId);
            if (entity != null) entity.remove();
            it.remove();
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        HandlerList.unregisterAll(this);
        for (UUID id : pinatas.keySet()) {
            Entity entity = Bukkit.getEntity(id);
            if (entity != null) entity.remove();
        }
        pinatas.clear();
        pinataOwners.clear();
        for (UUID id : butterBalls) {
            Entity entity = Bukkit.getEntity(id);
            if (entity != null) entity.remove();
        }
        butterBalls.clear();
    }
}
