package me.petr1furious.potatominigames.games.pubg;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;

import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Predicate;

/** PUBG chest loot, hitscan weapons and consumable healing. The owner routes interactions. */
public final class PubgEquipment {
    private static final List<Gun> GUNS =
            List.of(
                    new Gun(
                            "pistol",
                            Material.CARROT_ON_A_STICK,
                            Material.IRON_NUGGET,
                            6,
                            24,
                            10,
                            1.6f),
                    new Gun("smg", Material.BOW, Material.GOLD_NUGGET, 4, 21, 3, 1.9f),
                    new Gun("rifle", Material.CROSSBOW, Material.GOLD_INGOT, 8, 32, 8, 1.35f),
                    new Gun("sniper", Material.TRIDENT, Material.DIAMOND, 15, 58, 28, .8f));

    private final NamespacedKey kindKey;
    private final NamespacedKey gunKey;
    private final Map<UUID, Long> nextShot = new HashMap<>();
    private final Map<UUID, Long> nextHeal = new HashMap<>();

    public PubgEquipment(JavaPlugin plugin) {
        kindKey = new NamespacedKey(plugin, "pubg_kind");
        gunKey = new NamespacedKey(plugin, "pubg_gun");
    }

    /** Adds a weighted assortment of vanilla-labeled loot to a physical chest. */
    public void populate(Inventory chest, Random random) {
        if (chest.getSize() >= 2) {
            Gun guaranteed = GUNS.get(random.nextInt(GUNS.size()));
            putGunAndAmmo(chest, random, guaranteed, 8);
        }
        for (int i = 0; i < chest.getSize(); i++) {
            if (chest.getItem(i) != null) continue;
            if (random.nextDouble() > .38) continue;
            double roll = random.nextDouble();
            ItemStack loot;
            if (roll < .24) {
                Gun gun = GUNS.get(random.nextInt(GUNS.size()));
                loot = tagged(gun.material, "weapon", gun.id);
            } else if (roll < .57) {
                Gun gun = GUNS.get(random.nextInt(GUNS.size()));
                loot = tagged(gun.ammo, "ammo", gun.id, 6 + random.nextInt(13));
            } else if (roll < .75) {
                loot = tagged(Material.PAPER, "bandage", "bandage", 1 + random.nextInt(3));
            } else if (roll < .84) {
                loot = tagged(Material.HONEY_BOTTLE, "medkit", "medkit");
            } else if (roll < .96) {
                Material[] armor = {
                    Material.LEATHER_CHESTPLATE,
                    Material.CHAINMAIL_CHESTPLATE,
                    Material.IRON_CHESTPLATE
                };
                loot = new ItemStack(armor[random.nextInt(armor.length)]);
            } else {
                loot = new ItemStack(Material.SHIELD);
            }
            chest.setItem(i, loot);
        }
    }

    /**
     * Fills an airdrop with guaranteed premium weaponry, matching ammunition, healing and armor.
     */
    public void populateSupply(Inventory chest, Random random) {
        if (chest.getSize() < 4) {
            throw new IllegalArgumentException(
                    "PUBG supply inventory must have at least four slots");
        }
        Gun gun = random.nextBoolean() ? GUNS.get(2) : GUNS.get(3);
        ArrayList<Integer> slots = new ArrayList<>();
        for (int i = 0; i < chest.getSize(); i++) slots.add(i);
        Collections.shuffle(slots, random);
        chest.setItem(slots.get(0), tagged(gun.material, "weapon", gun.id));
        chest.setItem(slots.get(1), tagged(gun.ammo, "ammo", gun.id, 24));
        chest.setItem(slots.get(2), tagged(Material.HONEY_BOTTLE, "medkit", "medkit"));
        chest.setItem(slots.get(3), new ItemStack(Material.IRON_CHESTPLATE));
    }

    private void putGunAndAmmo(Inventory chest, Random random, Gun gun, int ammoCount) {
        ArrayList<Integer> slots = new ArrayList<>();
        for (int i = 0; i < chest.getSize(); i++) slots.add(i);
        Collections.shuffle(slots, random);
        chest.setItem(slots.get(0), tagged(gun.material, "weapon", gun.id));
        chest.setItem(slots.get(1), tagged(gun.ammo, "ammo", gun.id, ammoCount));
    }

    /** Viewer-local description for an action bar; returns null for ordinary items. */
    public Component describe(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        var data = item.getItemMeta().getPersistentDataContainer();
        String kind = data.get(kindKey, PersistentDataType.STRING);
        String id = data.get(gunKey, PersistentDataType.STRING);
        if ("weapon".equals(kind)) {
            Gun gun = GUNS.stream().filter(g -> g.id.equals(id)).findFirst().orElse(null);
            if (gun == null) return null;
            return I18n.tr(
                    "pubg.equipment.weapon",
                    I18n.tr("pubg.equipment.gun." + id),
                    I18n.tr("pubg.equipment.ammo_type." + id));
        }
        if ("ammo".equals(kind))
            return I18n.tr(
                    "pubg.equipment.ammo", I18n.tr("pubg.equipment.gun." + id), item.getAmount());
        if ("bandage".equals(kind)) return I18n.tr("pubg.equipment.bandage", item.getAmount());
        if ("medkit".equals(kind)) return I18n.tr("pubg.equipment.medkit");
        return null;
    }

    /** Handles a recognized PUBG item; returns false for every ordinary item. */
    public boolean use(Player player, Predicate<Player> target, long tick) {
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held.getType().isAir() || !held.hasItemMeta()) return false;
        String kind =
                held.getItemMeta()
                        .getPersistentDataContainer()
                        .get(kindKey, PersistentDataType.STRING);
        if (kind == null) return false;
        if (kind.equals("weapon")) {
            String gunId =
                    held.getItemMeta()
                            .getPersistentDataContainer()
                            .get(gunKey, PersistentDataType.STRING);
            Gun gun = GUNS.stream().filter(g -> g.id.equals(gunId)).findFirst().orElse(null);
            if (gun == null) return true;
            UUID id = player.getUniqueId();
            if (tick < nextShot.getOrDefault(id, 0L)) return true;
            nextShot.put(id, tick + gun.cooldown);
            if (!consume(player, gun.id)) {
                player.playSound(player.getLocation(), Sound.BLOCK_DISPENSER_FAIL, .7f, .8f);
                return true;
            }
            fire(player, target, gun);
            return true;
        }
        if (kind.equals("bandage") || kind.equals("medkit")) {
            double heal = kind.equals("bandage") ? 5 : 12;
            UUID id = player.getUniqueId();
            if (tick < nextHeal.getOrDefault(id, 0L)) return true;
            double maxHealth = player.getAttribute(Attribute.MAX_HEALTH).getValue();
            if (player.getHealth() >= maxHealth) return true;
            nextHeal.put(id, tick + (kind.equals("bandage") ? 12 : 24));
            player.setHealth(Math.min(maxHealth, player.getHealth() + heal));
            held.setAmount(held.getAmount() - 1);
            player.getInventory()
                    .setItem(
                            player.getInventory().getHeldItemSlot(),
                            held.getAmount() > 0 ? held : null);
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, .6f, 1.4f);
            player.spawnParticle(
                    Particle.HAPPY_VILLAGER, player.getLocation().add(0, 1, 0), 8, .3, .4, .3);
            return true;
        }
        return kind.equals("ammo");
    }

    public void clear(UUID player) {
        nextShot.remove(player);
        nextHeal.remove(player);
    }

    /** Whether an item is one of the tagged PUBG guns. */
    public boolean isGun(ItemStack item) {
        return item != null
                && item.hasItemMeta()
                && "weapon"
                        .equals(
                                item.getItemMeta()
                                        .getPersistentDataContainer()
                                        .get(kindKey, PersistentDataType.STRING));
    }

    private void fire(Player shooter, Predicate<Player> allowed, Gun gun) {
        Location eye = shooter.getEyeLocation();
        Vector direction = eye.getDirection().normalize();
        RayTraceResult block =
                shooter.getWorld()
                        .rayTraceBlocks(eye, direction, gun.range, FluidCollisionMode.NEVER, true);
        double range =
                block == null
                        ? gun.range
                        : Math.max(0, eye.toVector().distance(block.getHitPosition()) - .05);
        RayTraceResult hit =
                shooter.getWorld()
                        .rayTraceEntities(
                                eye,
                                direction,
                                range,
                                .1,
                                entity ->
                                        entity instanceof Player p
                                                && p != shooter
                                                && p.isValid()
                                                && !p.isDead()
                                                && p.getGameMode() != GameMode.SPECTATOR
                                                && allowed.test(p));
        shooter.getWorld().playSound(eye, Sound.ENTITY_FIREWORK_ROCKET_BLAST, .35f, gun.soundPitch);
        if (hit == null || !(hit.getHitEntity() instanceof Player victim)) return;
        // Bukkit's attributed damage event preserves the shooter for kill credit and listeners.
        victim.setNoDamageTicks(0);
        victim.damage(gun.damage, shooter);
        Vector point = hit.getHitPosition();
        shooter.getWorld()
                .spawnParticle(
                        Particle.CRIT,
                        new Location(shooter.getWorld(), point.getX(), point.getY(), point.getZ()),
                        6,
                        .08,
                        .08,
                        .08,
                        .02);
    }

    private boolean consume(Player player, String gunId) {
        for (int i = 0; i < player.getInventory().getSize(); i++) {
            ItemStack item = player.getInventory().getItem(i);
            if (item == null || !item.hasItemMeta()) continue;
            String kind =
                    item.getItemMeta()
                            .getPersistentDataContainer()
                            .get(kindKey, PersistentDataType.STRING);
            String ammo =
                    item.getItemMeta()
                            .getPersistentDataContainer()
                            .get(gunKey, PersistentDataType.STRING);
            if ("ammo".equals(kind) && gunId.equals(ammo)) {
                item.setAmount(item.getAmount() - 1);
                player.getInventory().setItem(i, item);
                return true;
            }
        }
        return false;
    }

    private ItemStack tagged(Material material, String kind, String id) {
        return tagged(material, kind, id, 1);
    }

    private ItemStack tagged(Material material, String kind, String id, int amount) {
        ItemStack item = new ItemStack(material, amount);
        item.editMeta(
                meta -> {
                    meta.getPersistentDataContainer().set(kindKey, PersistentDataType.STRING, kind);
                    meta.getPersistentDataContainer().set(gunKey, PersistentDataType.STRING, id);
                });
        return item;
    }

    private record Gun(
            String id,
            Material material,
            Material ammo,
            double damage,
            double range,
            long cooldown,
            float soundPitch) {}
}
