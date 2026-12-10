package me.petr1furious.potatominigames.games.party;

import net.kyori.adventure.text.Component;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Temporary loyal undead summoned by the Necromancer; never attack or hurt their owner. */
final class PvpMinions {
    static final int MAX_PER_OWNER = 2;
    static final int LIFETIME_SECONDS = 14;
    static final double HEALTH = 10;
    static final double SPEED = .28;
    static final double ATTACK_DAMAGE = 3.5;

    private static final class Minion {
        final Player owner;
        final Zombie entity;
        final long expiresAt;

        Minion(Player owner, Zombie entity, long expiresAt) {
            this.owner = owner;
            this.entity = entity;
            this.expiresAt = expiresAt;
        }
    }

    private final Map<UUID, List<Minion>> byOwner = new HashMap<>();
    private final Map<UUID, Minion> byEntity = new HashMap<>();
    private BukkitTask task;
    private long currentSecond;
    private Predicate<Player> fightingCheck = p -> false;
    private Supplier<List<Player>> targetSupplier = List::of;

    boolean summon(
            Player owner,
            long now,
            Plugin plugin,
            Predicate<Player> fighting,
            Supplier<List<Player>> opponents) {
        currentSecond = now;
        fightingCheck = fighting;
        targetSupplier = opponents;
        remove(owner.getUniqueId());
        List<Minion> spawned = new ArrayList<>();
        double[][] offsets = {{1.2, 0}, {-1.2, 0}};
        for (int i = 0; i < MAX_PER_OWNER; i++) {
            Location base = owner.getLocation();
            Location at = base.clone().add(offsets[i][0], 0, offsets[i][1]);
            if (!at.getBlock().isPassable() || !at.clone().add(0, 1, 0).getBlock().isPassable())
                at = base.clone();
            Zombie zombie =
                    owner.getWorld()
                            .spawn(
                                    at,
                                    Zombie.class,
                                    mob -> {
                                        mob.setAdult();
                                        mob.setShouldBurnInDay(false);
                                        mob.setCanPickupItems(false);
                                        mob.setPersistent(false);
                                        mob.setRemoveWhenFarAway(false);
                                        mob.setLootTable(null);
                                        mob.customName(
                                                Component.translatable("entity.minecraft.zombie")
                                                        .append(
                                                                Component.text(
                                                                        " • " + owner.getName())));
                                        var maxHealth = mob.getAttribute(Attribute.MAX_HEALTH);
                                        if (maxHealth != null) maxHealth.setBaseValue(HEALTH);
                                        mob.setHealth(HEALTH);
                                        var speed = mob.getAttribute(Attribute.MOVEMENT_SPEED);
                                        if (speed != null) speed.setBaseValue(SPEED);
                                        var damage = mob.getAttribute(Attribute.ATTACK_DAMAGE);
                                        if (damage != null) damage.setBaseValue(ATTACK_DAMAGE);
                                        ItemStack helmet = PvpClass.item(Material.LEATHER_HELMET);
                                        helmet.editMeta(
                                                LeatherArmorMeta.class,
                                                meta -> meta.setColor(Color.fromRGB(0x4A1D6E)));
                                        var equipment = mob.getEquipment();
                                        if (equipment != null) {
                                            equipment.setHelmet(helmet);
                                            equipment.setHelmetDropChance(0);
                                            equipment.setItemInMainHand(
                                                    PvpClass.item(Material.STONE_SWORD));
                                            equipment.setItemInMainHandDropChance(0);
                                        }
                                    });
            if (!zombie.isValid()) continue;
            Minion minion = new Minion(owner, zombie, now + LIFETIME_SECONDS);
            spawned.add(minion);
            byEntity.put(zombie.getUniqueId(), minion);
            at.getWorld()
                    .spawnParticle(Particle.SOUL, at.clone().add(0, 1, 0), 10, .3, .4, .3, .02);
        }
        if (spawned.isEmpty()) return false;
        byOwner.put(owner.getUniqueId(), spawned);
        owner.getWorld().playSound(owner.getLocation(), Sound.ENTITY_WITHER_SPAWN, .35f, 1.6f);
        retarget(spawned);
        if (task == null) task = Bukkit.getScheduler().runTaskTimer(plugin, this::maintain, 10, 10);
        return true;
    }

    void tick(long now) {
        currentSecond = now;
    }

    private void maintain() {
        for (UUID ownerId : List.copyOf(byOwner.keySet())) {
            List<Minion> owned = byOwner.get(ownerId);
            if (owned == null) continue;
            owned.removeIf(
                    minion -> {
                        boolean expired =
                                !minion.entity.isValid()
                                        || minion.entity.isDead()
                                        || !fightingCheck.test(minion.owner)
                                        || currentSecond >= minion.expiresAt;
                        if (expired) {
                            byEntity.remove(minion.entity.getUniqueId());
                            if (minion.entity.isValid()) minion.entity.remove();
                        }
                        return expired;
                    });
            if (owned.isEmpty()) byOwner.remove(ownerId);
            else retarget(owned);
        }
        if (byOwner.isEmpty()) cancelTask();
    }

    private void retarget(List<Minion> owned) {
        List<Player> candidates = targetSupplier.get();
        for (Minion minion : owned) {
            Player nearest = null;
            double best = Double.MAX_VALUE;
            for (Player candidate : candidates) {
                if (candidate.getUniqueId().equals(minion.owner.getUniqueId())
                        || !fightingCheck.test(candidate)
                        || !candidate.getWorld().equals(minion.entity.getWorld())) continue;
                double dist = candidate.getLocation().distanceSquared(minion.entity.getLocation());
                if (dist < best) {
                    best = dist;
                    nearest = candidate;
                }
            }
            minion.entity.setTarget(nearest);
        }
    }

    Player owner(Entity entity) {
        if (entity == null) return null;
        Minion minion = byEntity.get(entity.getUniqueId());
        return minion == null ? null : minion.owner;
    }

    boolean mayDamage(Entity entity, Player attacker) {
        Player owner = owner(entity);
        return owner != null && attacker != null && !owner.equals(attacker);
    }

    void untrack(Entity entity) {
        if (entity == null) return;
        Minion minion = byEntity.remove(entity.getUniqueId());
        if (minion == null) return;
        List<Minion> owned = byOwner.get(minion.owner.getUniqueId());
        if (owned != null) {
            owned.remove(minion);
            if (owned.isEmpty()) byOwner.remove(minion.owner.getUniqueId());
        }
        if (byOwner.isEmpty()) cancelTask();
    }

    void remove(UUID owner) {
        List<Minion> owned = byOwner.remove(owner);
        if (owned == null) return;
        for (Minion minion : owned) {
            byEntity.remove(minion.entity.getUniqueId());
            if (minion.entity.isValid()) minion.entity.remove();
        }
        if (byOwner.isEmpty()) cancelTask();
    }

    void clear() {
        for (UUID owner : List.copyOf(byOwner.keySet())) remove(owner);
        byEntity.clear();
        cancelTask();
    }

    private void cancelTask() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }
}
