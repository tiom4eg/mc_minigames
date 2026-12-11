package me.petr1furious.potatominigames.games.rounds;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemAttributeModifiers;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Trident;
import org.bukkit.entity.WindCharge;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Implements all 18 ROUNDS weapon/gadget cards ({@code W_*}) plus dedicated active gadget items for
 * {@code PHY_QUANTUM_SWAP}, {@code META_TIME_ANCHOR}, and {@code PHY_BOUNCE_PAD}.
 */
final class RoundsWeaponPack {
    static final NamespacedKey CARD_KEY = new NamespacedKey("potatominigames", "rounds_card");

    private static final NamespacedKey PROJECTILE_KEY =
            new NamespacedKey("potatominigames", "rounds_proj");
    private static final NamespacedKey TNT_KEY = new NamespacedKey("potatominigames", "rounds_tnt");
    private static final NamespacedKey TNT_OWNER_KEY =
            new NamespacedKey("potatominigames", "rounds_tnt_owner");

    private static final NamespacedKey SCYTHE_DMG_KEY =
            new NamespacedKey("potatominigames", "rounds_scythe_dmg");
    private static final NamespacedKey SCYTHE_SPD_KEY =
            new NamespacedKey("potatominigames", "rounds_scythe_spd");
    private static final NamespacedKey SPEAR_DMG_KEY =
            new NamespacedKey("potatominigames", "rounds_spear_dmg");
    private static final NamespacedKey SPEAR_REACH_KEY =
            new NamespacedKey("potatominigames", "rounds_spear_reach");
    private static final NamespacedKey BLOOD_AXE_DMG_KEY =
            new NamespacedKey("potatominigames", "rounds_blood_axe_dmg");
    private static final NamespacedKey BLOOD_AXE_SPD_KEY =
            new NamespacedKey("potatominigames", "rounds_blood_axe_spd");

    private static final Material[] WOOL_PALETTE = {
        Material.RED_WOOL,
        Material.BLUE_WOOL,
        Material.LIME_WOOL,
        Material.YELLOW_WOOL,
        Material.CYAN_WOOL,
        Material.MAGENTA_WOOL,
        Material.ORANGE_WOOL,
        Material.PINK_WOOL
    };

    private static final long WIND_REFILL_MS = 8_000L;
    private static final long FROST_REFILL_MS = 2_500L;
    private static final long TNT_REFILL_MS = 4_000L;
    private static final long PEARL_REFILL_MS = 11_000L;

    private final RoundsCombatContext ctx;
    private final Map<UUID, Long> bloodAxeBuffUntilMs = new HashMap<>();
    private final Map<UUID, Long> windRefillAtMs = new HashMap<>();
    private final Map<UUID, Long> frostRefillAtMs = new HashMap<>();
    private final Map<UUID, Long> tntRefillAtMs = new HashMap<>();
    private final Map<UUID, Long> pearlRefillAtMs = new HashMap<>();
    private final Map<UUID, Float> arrowForce = new HashMap<>();
    private final Map<UUID, Location> projOrigin = new HashMap<>();

    RoundsWeaponPack(RoundsCombatContext ctx) {
        this.ctx = Objects.requireNonNull(ctx, "ctx");
    }

    /** Equips hybrid starter armor, drafted weapons, dedicated gadgets, wool, and shears. */
    void equipLoadout(Player player) {
        if (player == null) return;
        UUID id = player.getUniqueId();
        RoundsDraftEngine.PlayerDeck deck = ctx.deck(id);
        RoundsFighterState state = ctx.state(id);
        PlayerInventory inv = player.getInventory();
        inv.clear();

        inv.setHelmet(unbreakable(Material.LEATHER_HELMET));
        inv.setChestplate(unbreakable(Material.IRON_CHESTPLATE));
        inv.setLeggings(unbreakable(Material.IRON_LEGGINGS));
        inv.setBoots(unbreakable(Material.LEATHER_BOOTS));

        if (ctx.hasCard(id, RoundsCard.W_CHAOS_DIE)) {
            state.nextChaosRoll = ctx.random().nextInt(5);
        }

        if (ctx.hasCard(id, RoundsCard.W_AEGIS_SHIELD)) {
            inv.setItemInOffHand(buildCardItem(player, RoundsCard.W_AEGIS_SHIELD, state));
        } else {
            inv.setItemInOffHand(null);
        }

        int slot = 0;
        boolean needsArrows = false;
        boolean hasWindMace = false;

        for (RoundsCard weapon : deck.weapons()) {
            if (weapon == RoundsCard.W_AEGIS_SHIELD) {
                inv.setItemInOffHand(buildCardItem(player, weapon, state));
                continue;
            }
            if (slot <= 3) {
                inv.setItem(slot++, buildCardItem(player, weapon, state));
            }
            if (weapon == RoundsCard.W_RAIL_CROSSBOW || weapon == RoundsCard.W_FLAME_BOW) {
                needsArrows = true;
            }
            if (weapon == RoundsCard.W_MACE_WIND) {
                hasWindMace = true;
            }
        }

        if (!deck.hasMeleeWeapon() && slot <= 3) {
            ItemStack backup = unbreakable(Material.STONE_SWORD);
            backup.editMeta(
                    meta ->
                            meta.displayName(
                                    I18n.tr("rounds.item.backup_sword")
                                            .color(NamedTextColor.GRAY)));
            inv.setItem(slot++, I18n.item(backup, player));
        }

        if (hasWindMace) {
            inv.setItem(slot++, new ItemStack(Material.WIND_CHARGE, 2));
        }

        if (ctx.hasCard(id, RoundsCard.PHY_QUANTUM_SWAP)) {
            inv.setItem(
                    slot++,
                    buildGadgetItem(
                            player,
                            RoundsCard.PHY_QUANTUM_SWAP,
                            gadgetNameKey(RoundsCard.PHY_QUANTUM_SWAP)));
        }
        if (ctx.hasCard(id, RoundsCard.META_TIME_ANCHOR)) {
            inv.setItem(
                    slot++,
                    buildGadgetItem(
                            player,
                            RoundsCard.META_TIME_ANCHOR,
                            gadgetNameKey(RoundsCard.META_TIME_ANCHOR)));
        }
        if (ctx.hasCard(id, RoundsCard.PHY_BOUNCE_PAD)) {
            inv.setItem(
                    slot++,
                    buildGadgetItem(
                            player,
                            RoundsCard.PHY_BOUNCE_PAD,
                            gadgetNameKey(RoundsCard.PHY_BOUNCE_PAD)));
        }

        ItemStack shears = unbreakable(Material.SHEARS);
        shears.editMeta(
                meta ->
                        meta.displayName(
                                I18n.tr("rounds.item.shears").color(NamedTextColor.WHITE)));
        placeUtility(inv, 7, slot, I18n.item(shears, player));

        ItemStack wool = new ItemStack(woolMaterial(id), RoundsBalance.STARTING_WOOL);
        wool.editMeta(
                meta -> meta.displayName(I18n.tr("rounds.item.wool").color(NamedTextColor.WHITE)));
        placeUtility(inv, 8, Math.min(8, slot + 1), I18n.item(wool, player));

        if (needsArrows) {
            inv.setItem(9, new ItemStack(Material.ARROW, 64));
        }
        inv.setHeldItemSlot(0);
    }

    /**
     * Equips the dedicated right-click gadget item for {@code PHY_QUANTUM_SWAP}, {@code
     * META_TIME_ANCHOR}, or {@code PHY_BOUNCE_PAD} if the player does not already hold it.
     */
    void ensureGadgetEquipped(Player player, RoundsCard card) {
        if (player == null || card == null || hasCardInInventory(player, card)) return;
        String nameKey = gadgetNameKey(card);
        if (nameKey == null) return;
        ItemStack gadget = buildGadgetItem(player, card, nameKey);
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack existing = inv.getItem(i);
            if (existing == null || existing.getType().isAir()) {
                inv.setItem(i, gadget);
                return;
            }
        }
        inv.addItem(gadget);
    }

    /** Returns {@code true} if {@code proj} is a Cryo Orb snowball. */
    static boolean isCryoOrb(Projectile proj) {
        return hasProjectileTag(proj, "cryo_orb");
    }

    /** Returns {@code true} if {@code proj} is a Spider Cocoon snowball. */
    static boolean isWebCocoon(Projectile proj) {
        return hasProjectileTag(proj, "web_cocoon");
    }

    /** Returns the {@link RoundsCard} tagged onto an item via PDC, or {@code null}. */
    RoundsCard cardOf(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        String id =
                item.getItemMeta()
                        .getPersistentDataContainer()
                        .get(CARD_KEY, PersistentDataType.STRING);
        return RoundsCard.byId(id);
    }

    /** Handles active right-click weapon and gadget abilities. */
    boolean onInteract(Player player, PlayerInteractEvent event) {
        if (player == null || event == null || !ctx.isFighting(player)) return false;
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return false;

        ItemStack item = event.getItem();
        RoundsCard card = cardOf(item);
        if (card == null) return false;

        EquipmentSlot hand = event.getHand() != null ? event.getHand() : EquipmentSlot.HAND;
        UUID id = player.getUniqueId();
        long now = ctx.nowMs();
        RoundsFighterState state = ctx.state(id);

        return switch (card) {
            case W_TNT_SATCHEL -> activateTntSatchel(player, state, hand, item, now, event);
            case W_FROST_ORBS -> activateFrostOrb(player, state, hand, item, now, event);
            case W_SPIDER_COCOON -> activateSpiderCocoon(player, state, now, event);
            case W_GRAVITY_STAFF -> activateGravityStaff(player, state, now, event);
            case W_BLOOD_AXE -> activateBloodAxe(player, state, now, event);
            case W_CHAOS_DIE -> activateChaosDie(player, state, hand, item, now, event);
            case W_LIGHTNING_ROD -> activateLightningRod(player, state, now, event);
            case W_BLINK_DAGGER -> activateBlinkDagger(player, state, now, event);
            case PHY_QUANTUM_SWAP -> activateQuantumSwap(player, state, now, event);
            case META_TIME_ANCHOR -> activateTimeAnchor(player, state, now, event);
            case PHY_BOUNCE_PAD -> activateBouncePad(player, state, now, event);
            default -> false;
        };
    }

    /** Handles {@code W_GRAPPLE_HOOK} terrain zipping and enemy yanking. */
    void onFish(PlayerFishEvent event) {
        if (event == null) return;
        Player player = event.getPlayer();
        if (!ctx.isFighting(player)) return;
        PlayerInventory inv = player.getInventory();
        if (cardOf(inv.getItemInMainHand()) != RoundsCard.W_GRAPPLE_HOOK
                && cardOf(inv.getItemInOffHand()) != RoundsCard.W_GRAPPLE_HOOK) {
            return;
        }

        UUID id = player.getUniqueId();
        long now = ctx.nowMs();
        RoundsFighterState state = ctx.state(id);
        PlayerFishEvent.State fishState = event.getState();

        if (fishState == PlayerFishEvent.State.FISHING) {
            if (!state.isReady(RoundsCard.W_GRAPPLE_HOOK, now)) {
                sendCooldown(player, state.remainingMs(RoundsCard.W_GRAPPLE_HOOK, now));
                event.setCancelled(true);
            }
            return;
        }

        FishHook hook = event.getHook();
        if (fishState == PlayerFishEvent.State.CAUGHT_ENTITY) {
            if (event.getCaught() instanceof Player target
                    && !target.equals(player)
                    && ctx.isFighting(target)) {
                if (!state.isReady(RoundsCard.W_GRAPPLE_HOOK, now)) {
                    sendCooldown(player, state.remainingMs(RoundsCard.W_GRAPPLE_HOOK, now));
                    event.setCancelled(true);
                    hook.remove();
                    return;
                }
                Vector yank =
                        yankVelocity(
                                target.getLocation().toVector(), player.getLocation().toVector());
                target.setVelocity(yank);
                ctx.tagKnockback(target, player, Math.hypot(yank.getX(), yank.getZ()));
                target.getWorld()
                        .playSound(
                                target.getLocation(),
                                Sound.ENTITY_FISHING_BOBBER_RETRIEVE,
                                1.0f,
                                0.8f);
                state.setCooldown(RoundsCard.W_GRAPPLE_HOOK, now, 5_000L, ctx.playerCdr(id), false);
                ctx.onActiveGadgetUsed(player, RoundsCard.W_GRAPPLE_HOOK, 5_000L);
                hook.remove();
            }
            return;
        }

        boolean anchored =
                fishState == PlayerFishEvent.State.IN_GROUND
                        || ((fishState == PlayerFishEvent.State.REEL_IN
                                        || fishState == PlayerFishEvent.State.FAILED_ATTEMPT)
                                && isNearSolidBlock(hook.getLocation()));
        if (!anchored) return;

        if (ctx.hasCard(id, RoundsCard.PHY_HEAVY_CURSE)) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            hook.remove();
            return;
        }
        if (!state.isReady(RoundsCard.W_GRAPPLE_HOOK, now)) {
            sendCooldown(player, state.remainingMs(RoundsCard.W_GRAPPLE_HOOK, now));
            event.setCancelled(true);
            hook.remove();
            return;
        }

        Vector zip = zipVelocity(player.getLocation().toVector(), hook.getLocation().toVector());
        player.setVelocity(zip);
        player.getWorld()
                .playSound(player.getLocation(), Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 1.0f, 1.3f);
        ctx.onMobilityTrigger(player);
        state.setCooldown(RoundsCard.W_GRAPPLE_HOOK, now, 4_000L, ctx.playerCdr(id), false);
        ctx.onActiveGadgetUsed(player, RoundsCard.W_GRAPPLE_HOOK, 4_000L);
        hook.remove();
    }

    /** Optional hook to record exact bow force when {@link EntityShootBowEvent} is forwarded. */
    void onShootBow(EntityShootBowEvent event) {
        if (event != null && event.getProjectile() != null) {
            arrowForce.put(event.getProjectile().getUniqueId(), event.getForce());
        }
    }

    /** Tracks launched Void Pearls, Harpoon safety returns, Wind Charges, and special arrows. */
    void onProjectileLaunch(ProjectileLaunchEvent event) {
        if (event == null) return;
        Projectile proj = event.getEntity();
        if (!(proj.getShooter() instanceof Player player) || !ctx.isFighting(player)) return;

        UUID id = player.getUniqueId();
        long now = ctx.nowMs();
        ctx.trackEntity(proj);

        if (proj instanceof EnderPearl && ctx.hasCard(id, RoundsCard.W_VOID_PEARLS)) {
            proj.getPersistentDataContainer()
                    .set(PROJECTILE_KEY, PersistentDataType.STRING, "void_pearl");
            pearlRefillAtMs.putIfAbsent(id, now + PEARL_REFILL_MS);
            ctx.onMobilityTrigger(player);
            return;
        }

        if (proj instanceof Trident trident && ctx.hasCard(id, RoundsCard.W_HARPOON)) {
            trident.getPersistentDataContainer()
                    .set(PROJECTILE_KEY, PersistentDataType.STRING, "harpoon");
            projOrigin.put(trident.getUniqueId(), player.getLocation().clone());
            BukkitTask safety =
                    Bukkit.getScheduler()
                            .runTaskLater(
                                    ctx.plugin(),
                                    () -> {
                                        projOrigin.remove(trident.getUniqueId());
                                        if (trident.isValid()) {
                                            trident.remove();
                                        }
                                        if (ctx.isFighting(player)
                                                && !hasCardInInventory(
                                                        player, RoundsCard.W_HARPOON)) {
                                            player.getInventory()
                                                    .addItem(
                                                            buildCardItem(
                                                                    player,
                                                                    RoundsCard.W_HARPOON,
                                                                    ctx.state(id)));
                                        }
                                    },
                                    24L);
            ctx.trackTask(safety);
            return;
        }

        if (proj instanceof WindCharge && ctx.hasCard(id, RoundsCard.W_MACE_WIND)) {
            if (ctx.hasCard(id, RoundsCard.PHY_HEAVY_CURSE)) {
                event.setCancelled(true);
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                return;
            }
            windRefillAtMs.putIfAbsent(id, now + WIND_REFILL_MS);
            ctx.onMobilityTrigger(player);
            return;
        }

        if (proj instanceof AbstractArrow) {
            RoundsCard main = cardOf(player.getInventory().getItemInMainHand());
            RoundsCard off = cardOf(player.getInventory().getItemInOffHand());
            if (main == RoundsCard.W_RAIL_CROSSBOW || off == RoundsCard.W_RAIL_CROSSBOW) {
                proj.getPersistentDataContainer()
                        .set(PROJECTILE_KEY, PersistentDataType.STRING, "rail_arrow");
                projOrigin.put(proj.getUniqueId(), player.getLocation().clone());
                proj.setVelocity(proj.getVelocity().multiply(1.35));
            } else if (main == RoundsCard.W_FLAME_BOW || off == RoundsCard.W_FLAME_BOW) {
                proj.getPersistentDataContainer()
                        .set(PROJECTILE_KEY, PersistentDataType.STRING, "flame_arrow");
            }
        }
    }

    /** Handles Frost Orb hits, Spider Cocoon web traps, and Void Pearl teleports. */
    void onProjectileHit(ProjectileHitEvent event) {
        if (event == null) return;
        Projectile proj = event.getEntity();
        String tag =
                proj.getPersistentDataContainer().get(PROJECTILE_KEY, PersistentDataType.STRING);
        if (tag == null) return;
        if (!(proj.getShooter() instanceof Player shooter) || !ctx.isFighting(shooter)) return;

        switch (tag) {
            case "cryo_orb" -> handleCryoOrbHit(shooter, proj, event);
            case "web_cocoon" -> handleWebCocoonHit(shooter, proj, event);
            case "void_pearl" -> handleVoidPearlHit(shooter, proj, event);
            default -> {}
        }
    }

    /** Cancels block destruction and applies custom Satchel / Swap TNT damage and knockback. */
    void onEntityExplode(EntityExplodeEvent event) {
        if (event == null) return;
        Entity entity = event.getEntity();
        String kind = entity.getPersistentDataContainer().get(TNT_KEY, PersistentDataType.STRING);
        if (kind == null) return;

        event.blockList().clear();
        String ownerRaw =
                entity.getPersistentDataContainer().get(TNT_OWNER_KEY, PersistentDataType.STRING);
        Player owner = null;
        if (ownerRaw != null) {
            try {
                owner = ctx.player(UUID.fromString(ownerRaw));
            } catch (IllegalArgumentException ignored) {
                owner = null;
            }
        }
        if (owner == null || !ctx.isFighting(owner)) return;

        boolean satchel = "satchel".equals(kind);
        double maxDmg = satchel ? 6.5 : 3.5;
        double radius = satchel ? 4.5 : 3.5;
        Location center = entity.getLocation();
        center.getWorld()
                .playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 1.0f, satchel ? 1.0f : 1.3f);
        center.getWorld().spawnParticle(Particle.EXPLOSION, center, 2, 0.35, 0.35, 0.35, 0.0);

        for (Player target : ctx.aliveFighters()) {
            if (!target.getWorld().equals(center.getWorld())) continue;
            double dist = target.getLocation().distance(center);
            if (dist > radius) continue;

            if (target.equals(owner)) {
                if (satchel && !ctx.hasCard(owner.getUniqueId(), RoundsCard.PHY_HEAVY_CURSE)) {
                    Vector push = horizontalPush(center, target.getLocation(), 0.75, 0.55);
                    target.setVelocity(push);
                    ctx.onMobilityTrigger(owner);
                }
                continue;
            }

            double scale = Math.clamp(1.0 - (dist / radius) * 0.65, 0.35, 1.0);
            double dmg = maxDmg * scale;
            ctx.dealAbilityDamage(owner, target, dmg, "explosion", false);

            if (ctx.isFighting(target)) {
                double horiz = satchel ? 0.85 : 0.65;
                Vector push = horizontalPush(center, target.getLocation(), horiz, 0.50);
                target.setVelocity(push);
                ctx.tagKnockback(target, owner, Math.hypot(push.getX(), push.getZ()));
            }
        }
        ctx.notifyExplosionPull(owner, event.getLocation());
    }

    /**
     * Applies weapon-specific hit modifiers for Mace, Katana, Crossbow, Bow, Harpoon, Scythe,
     * Spear, and Blood Axe.
     */
    void onAttackModifiers(
            RoundsCombatContext.HitCalculation hit, EntityDamageByEntityEvent event) {
        if (hit == null || hit.attacker == null || hit.victim == null) return;
        UUID attackerId = hit.attacker.getUniqueId();
        RoundsFighterState attackerState = ctx.state(attackerId);
        long now = ctx.nowMs();

        if (hit.melee) {
            RoundsCard mainCard = cardOf(hit.attacker.getInventory().getItemInMainHand());
            if (mainCard == RoundsCard.W_MACE_WIND
                    || (mainCard == null
                            && hit.attacker.getInventory().getItemInMainHand().getType()
                                    == Material.MACE
                            && ctx.hasCard(attackerId, RoundsCard.W_MACE_WIND))) {
                double smash = RoundsBalance.maceSmashBonus(hit.attacker.getFallDistance());
                hit.baseDamage = Math.min(hit.baseDamage, 6.0);
                hit.flatBonus += smash;
                if (smash > 0.0) {
                    hit.victim
                            .getWorld()
                            .spawnParticle(
                                    Particle.GUST,
                                    hit.victim.getLocation().add(0, 1, 0),
                                    4,
                                    0.3,
                                    0.3,
                                    0.3,
                                    0);
                    hit.victim
                            .getWorld()
                            .playSound(
                                    hit.victim.getLocation(),
                                    Sound.ITEM_MACE_SMASH_GROUND,
                                    0.9f,
                                    1.1f);
                    ctx.onConditionalProc(hit.attacker, RoundsCard.W_MACE_WIND);
                }
                return;
            }

            if (mainCard == RoundsCard.W_KATANA) {
                if (now > attackerState.katanaWindowUntilMs) {
                    attackerState.katanaHits = 0;
                }
                attackerState.katanaHits++;
                attackerState.katanaWindowUntilMs = now + 5_000L;
                if (attackerState.katanaHits >= 3) {
                    attackerState.katanaHits = 0;
                    hit.flatBonus += 3.5;
                    hit.attacker.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 30, 1));
                    hit.victim
                            .getWorld()
                            .spawnParticle(
                                    Particle.SWEEP_ATTACK,
                                    hit.victim.getLocation().add(0, 1.0, 0),
                                    2,
                                    0.2,
                                    0.2,
                                    0.2,
                                    0);
                    hit.victim
                            .getWorld()
                            .playSound(
                                    hit.victim.getLocation(),
                                    Sound.ENTITY_PLAYER_ATTACK_SWEEP,
                                    1.0f,
                                    1.3f);
                    ctx.onConditionalProc(hit.attacker, RoundsCard.W_KATANA);
                }
                return;
            }

            if (mainCard == RoundsCard.W_SOUL_SCYTHE) {
                if (attackerState.isReady(RoundsCard.W_SOUL_SCYTHE, now)) {
                    attackerState.setCooldown(RoundsCard.W_SOUL_SCYTHE, now, 3_500L, 0.0, true);
                    hit.victim.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 60, 1));
                    ctx.grantHeal(hit.attacker, 1.0);
                    ctx.onConditionalProc(hit.attacker, RoundsCard.W_SOUL_SCYTHE);
                }
                return;
            }

            if (mainCard == RoundsCard.W_CHARGE_SPEAR) {
                Vector vel = hit.attacker.getVelocity();
                double speed = Math.hypot(vel.getX(), vel.getZ());
                if (hit.attacker.isSprinting()) {
                    speed = Math.max(speed, 0.28);
                    if (hit.attacker.hasPotionEffect(PotionEffectType.SPEED)) {
                        speed = Math.max(speed, 0.36);
                    }
                }
                if (now < attackerState.dashBuffUntilMs) {
                    speed = Math.max(speed, 0.55);
                }
                if (speed >= 0.25) {
                    double t = Math.clamp((speed - 0.28) / (0.55 - 0.28), 0.0, 1.0);
                    hit.flatBonus += 2.0 + 1.5 * t;
                    ctx.onConditionalProc(hit.attacker, RoundsCard.W_CHARGE_SPEAR);
                }
                return;
            }

            if (mainCard == RoundsCard.W_BLOOD_AXE
                    && now < bloodAxeBuffUntilMs.getOrDefault(attackerId, 0L)) {
                hit.multiplier += 0.20;
                ctx.onConditionalProc(hit.attacker, RoundsCard.W_BLOOD_AXE);
            }
            return;
        }

        if (hit.projectile && event != null) {
            Entity damager = event.getDamager();
            String tag =
                    damager.getPersistentDataContainer()
                            .get(PROJECTILE_KEY, PersistentDataType.STRING);
            if ("rail_arrow".equals(tag)) {
                double dist = hitDistance(damager, hit.attacker, hit.victim, hit.distance);
                if (dist >= 12.0) {
                    hit.flatBonus += 3.5;
                    hit.victim.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 80, 0));
                    ctx.onConditionalProc(hit.attacker, RoundsCard.W_RAIL_CROSSBOW);
                }
            } else if ("flame_arrow".equals(tag)) {
                float force = resolveBowForce(damager);
                if (force >= RoundsBalance.MIN_BOW_FORCE) {
                    hit.victim.setFireTicks(Math.max(hit.victim.getFireTicks(), 70));
                    ctx.onConditionalProc(hit.attacker, RoundsCard.W_FLAME_BOW);
                }
            } else if ("harpoon".equals(tag) || damager instanceof Trident) {
                double dist = hitDistance(damager, hit.attacker, hit.victim, hit.distance);
                if (dist >= 6.0 && ctx.hasCard(attackerId, RoundsCard.W_HARPOON)) {
                    hit.flatBonus += 3.0;
                    hit.victim.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 60, 0));
                    hit.knockbackMultiplier = 0.0;
                    Location attackerLoc = hit.attacker.getLocation().clone();
                    Player victim = hit.victim;
                    Player attacker = hit.attacker;
                    BukkitTask pullTask =
                            Bukkit.getScheduler()
                                    .runTaskLater(
                                            ctx.plugin(),
                                            () -> {
                                                if (!ctx.isFighting(victim)
                                                        || !victim.getWorld()
                                                                .equals(attackerLoc.getWorld())) {
                                                    return;
                                                }
                                                Vector pull =
                                                        attackerLoc
                                                                .toVector()
                                                                .subtract(
                                                                        victim.getLocation()
                                                                                .toVector());
                                                double horiz =
                                                        Math.hypot(pull.getX(), pull.getZ()) * 0.35;
                                                Vector flat = pull.clone().setY(0);
                                                Vector vel =
                                                        flat.lengthSquared() > 1.0e-6
                                                                ? flat.normalize()
                                                                        .multiply(
                                                                                Math.clamp(
                                                                                        horiz
                                                                                                * 0.18,
                                                                                        0.25,
                                                                                        1.15))
                                                                : new Vector();
                                                vel.setY(
                                                        Math.clamp(
                                                                pull.getY() * 0.15 + 0.18,
                                                                0.12,
                                                                0.42));
                                                victim.setVelocity(vel);
                                                ctx.tagKnockback(
                                                        victim,
                                                        attacker,
                                                        Math.hypot(vel.getX(), vel.getZ()));
                                            },
                                            1L);
                    ctx.trackTask(pullTask);
                    ctx.onConditionalProc(hit.attacker, RoundsCard.W_HARPOON);
                }
            }
        }
    }

    /** Drains shield stamina on block, breaks shield on depletion, or triggers Aegis knockback. */
    void onShieldBlock(
            Player defender,
            Player attacker,
            double blockedDamage,
            boolean isAxe,
            boolean hasPierce) {
        if (defender == null || !ctx.isFighting(defender)) return;
        long now = ctx.nowMs();
        UUID defId = defender.getUniqueId();
        RoundsFighterState state = ctx.state(defId);
        double drain = Math.max(0.0, blockedDamage) + (isAxe ? 5.0 : 0.0) + (hasPierce ? 2.5 : 0.0);
        state.shieldStamina = Math.max(0.0, state.shieldStamina - drain);

        if (state.shieldStamina <= 0.0) {
            state.shieldBrokenUntilMs = now + RoundsBalance.SHIELD_BREAK_MS;
            defender.setCooldown(Material.SHIELD, 80);
            defender.getWorld()
                    .playSound(defender.getLocation(), Sound.ITEM_SHIELD_BREAK, 1.0f, 0.9f);
            ctx.sendActionBar(
                    defender, I18n.tr("rounds.proc.shield_broken").color(NamedTextColor.RED));
            return;
        }

        if (ctx.hasCard(defId, RoundsCard.W_AEGIS_SHIELD)
                && state.isReady(RoundsCard.W_AEGIS_SHIELD, now)) {
            state.setCooldown(RoundsCard.W_AEGIS_SHIELD, now, 3_000L, 0.0, true);
            defender.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 30, 0));
            if (attacker != null
                    && ctx.isFighting(attacker)
                    && attacker.getWorld().equals(defender.getWorld())) {
                Vector push =
                        horizontalPush(defender.getLocation(), attacker.getLocation(), 0.75, 0.28);
                attacker.setVelocity(push);
                ctx.tagKnockback(attacker, defender, 0.75);
            }
            defender.getWorld()
                    .playSound(defender.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1.0f, 1.25f);
            ctx.onConditionalProc(defender, RoundsCard.W_AEGIS_SHIELD);
        }
    }

    /** Triggers Soul Scythe kill heal (+3.0 HP). */
    void onKill(Player killer, Player victim) {
        if (killer == null || !ctx.isFighting(killer)) return;
        if (ctx.hasCard(killer.getUniqueId(), RoundsCard.W_SOUL_SCYTHE)) {
            ctx.grantHeal(killer, 3.0);
            ctx.onConditionalProc(killer, RoundsCard.W_SOUL_SCYTHE);
        }
    }

    /** Refills ammo/gadgets and regenerates shield stamina once per second. */
    void tickSecond(long nowMs) {
        for (Player player : ctx.aliveFighters()) {
            UUID id = player.getUniqueId();
            RoundsFighterState state = ctx.state(id);

            if (ctx.hasCard(id, RoundsCard.W_MACE_WIND)) {
                tickRefill(
                        player,
                        windRefillAtMs,
                        nowMs,
                        WIND_REFILL_MS,
                        3,
                        Material.WIND_CHARGE,
                        null);
            }
            if (ctx.hasCard(id, RoundsCard.W_FROST_ORBS)) {
                tickRefill(
                        player,
                        frostRefillAtMs,
                        nowMs,
                        FROST_REFILL_MS,
                        4,
                        Material.SNOWBALL,
                        () -> buildCardItem(player, RoundsCard.W_FROST_ORBS, state));
            }
            if (ctx.hasCard(id, RoundsCard.W_TNT_SATCHEL)) {
                tickRefill(
                        player,
                        tntRefillAtMs,
                        nowMs,
                        TNT_REFILL_MS,
                        3,
                        Material.TNT,
                        () -> buildCardItem(player, RoundsCard.W_TNT_SATCHEL, state));
            }
            if (ctx.hasCard(id, RoundsCard.W_VOID_PEARLS)) {
                tickRefill(
                        player,
                        pearlRefillAtMs,
                        nowMs,
                        PEARL_REFILL_MS,
                        1,
                        Material.ENDER_PEARL,
                        () -> buildCardItem(player, RoundsCard.W_VOID_PEARLS, state));
            }

            if (ctx.hasCard(id, RoundsCard.W_RAIL_CROSSBOW)
                    || ctx.hasCard(id, RoundsCard.W_FLAME_BOW)) {
                replenishArrows(player);
            }

            if (!player.isBlocking() && !state.isShieldBroken(nowMs)) {
                state.shieldStamina =
                        Math.min(RoundsBalance.SHIELD_MAX_STAMINA, state.shieldStamina + 2.0);
            }
        }
    }

    /** Clears per-round weapon state. */
    void clearRound() {
        bloodAxeBuffUntilMs.clear();
        windRefillAtMs.clear();
        frostRefillAtMs.clear();
        tntRefillAtMs.clear();
        pearlRefillAtMs.clear();
        arrowForce.clear();
        projOrigin.clear();
    }

    private boolean activateTntSatchel(
            Player player,
            RoundsFighterState state,
            EquipmentSlot hand,
            ItemStack item,
            long now,
            PlayerInteractEvent event) {
        event.setCancelled(true);
        if (item == null || item.getAmount() <= 0) return true;
        if (!state.isReady(RoundsCard.W_TNT_SATCHEL, now)) {
            sendCooldown(player, state.remainingMs(RoundsCard.W_TNT_SATCHEL, now));
            return true;
        }
        Location eye = player.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        Location spawnLoc = eye.clone().add(dir.clone().multiply(0.55));
        TNTPrimed tnt =
                player.getWorld()
                        .spawn(
                                spawnLoc,
                                TNTPrimed.class,
                                charge -> {
                                    charge.setSource(player);
                                    charge.setFuseTicks(28);
                                    charge.setYield(0.0f);
                                    charge.setIsIncendiary(false);
                                    charge.setPersistent(false);
                                    charge.setVelocity(
                                            dir.clone().multiply(1.05).add(new Vector(0, 0.14, 0)));
                                    charge.getPersistentDataContainer()
                                            .set(TNT_KEY, PersistentDataType.STRING, "satchel");
                                    charge.getPersistentDataContainer()
                                            .set(
                                                    TNT_OWNER_KEY,
                                                    PersistentDataType.STRING,
                                                    player.getUniqueId().toString());
                                });
        if (!tnt.isValid()) return true;
        ctx.trackEntity(tnt);
        consumeOne(player, hand, item);
        tntRefillAtMs.putIfAbsent(player.getUniqueId(), now + TNT_REFILL_MS);
        player.getWorld().playSound(spawnLoc, Sound.ENTITY_TNT_PRIMED, 0.9f, 1.1f);
        completeActiveUse(player, state, RoundsCard.W_TNT_SATCHEL, 3_500L, now, null);
        return true;
    }

    private boolean activateFrostOrb(
            Player player,
            RoundsFighterState state,
            EquipmentSlot hand,
            ItemStack item,
            long now,
            PlayerInteractEvent event) {
        event.setCancelled(true);
        if (item == null || item.getAmount() <= 0) return true;
        if (!state.isReady(RoundsCard.W_FROST_ORBS, now)) {
            sendCooldown(player, state.remainingMs(RoundsCard.W_FROST_ORBS, now));
            return true;
        }
        Vector velocity = player.getEyeLocation().getDirection().normalize().multiply(1.65);
        Snowball ball =
                player.launchProjectile(
                        Snowball.class,
                        velocity,
                        b ->
                                b.getPersistentDataContainer()
                                        .set(
                                                PROJECTILE_KEY,
                                                PersistentDataType.STRING,
                                                "cryo_orb"));
        ctx.trackEntity(ball);
        consumeOne(player, hand, item);
        frostRefillAtMs.putIfAbsent(player.getUniqueId(), now + FROST_REFILL_MS);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_SNOWBALL_THROW, 0.9f, 1.2f);
        completeActiveUse(player, state, RoundsCard.W_FROST_ORBS, 650L, now, Material.SNOWBALL);
        return true;
    }

    private boolean activateSpiderCocoon(
            Player player, RoundsFighterState state, long now, PlayerInteractEvent event) {
        event.setCancelled(true);
        if (!state.isReady(RoundsCard.W_SPIDER_COCOON, now)) {
            sendCooldown(player, state.remainingMs(RoundsCard.W_SPIDER_COCOON, now));
            return true;
        }
        Vector velocity = player.getEyeLocation().getDirection().normalize().multiply(1.50);
        Snowball ball =
                player.launchProjectile(
                        Snowball.class,
                        velocity,
                        b ->
                                b.getPersistentDataContainer()
                                        .set(
                                                PROJECTILE_KEY,
                                                PersistentDataType.STRING,
                                                "web_cocoon"));
        ctx.trackEntity(ball);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_SPIDER_AMBIENT, 0.9f, 1.3f);
        completeActiveUse(player, state, RoundsCard.W_SPIDER_COCOON, 4_500L, now, Material.COBWEB);
        return true;
    }

    private boolean activateGravityStaff(
            Player player, RoundsFighterState state, long now, PlayerInteractEvent event) {
        event.setCancelled(true);
        if (!state.isReady(RoundsCard.W_GRAVITY_STAFF, now)) {
            sendCooldown(player, state.remainingMs(RoundsCard.W_GRAVITY_STAFF, now));
            return true;
        }
        Location eye = player.getEyeLocation();
        RayTraceResult hit =
                player.getWorld()
                        .rayTraceBlocks(
                                eye, eye.getDirection(), 16.0, FluidCollisionMode.NEVER, true);
        if (hit == null || hit.getHitBlock() == null || !hit.getHitBlock().isSolid()) {
            ctx.sendActionBar(
                    player, I18n.tr("rounds.proc.no_target").color(NamedTextColor.YELLOW));
            return true;
        }
        BlockFace face = hit.getHitBlockFace() != null ? hit.getHitBlockFace() : BlockFace.UP;
        Location center =
                hit.getHitPosition()
                        .toLocation(player.getWorld())
                        .add(face.getDirection().multiply(0.45));
        if (!player.getWorld().getWorldBorder().isInside(center) || !ctx.arena().contains(center)) {
            ctx.sendActionBar(
                    player, I18n.tr("rounds.proc.no_target").color(NamedTextColor.YELLOW));
            return true;
        }

        center.getWorld().playSound(center, Sound.BLOCK_BEACON_DEACTIVATE, 1.0f, 0.65f);
        int[] elapsed = {0};
        BukkitTask[] holder = {null};
        holder[0] =
                Bukkit.getScheduler()
                        .runTaskTimer(
                                ctx.plugin(),
                                () -> {
                                    if (!ctx.isFighting(player)
                                            || !player.getWorld().equals(center.getWorld())) {
                                        if (holder[0] != null) holder[0].cancel();
                                        return;
                                    }
                                    elapsed[0] += 4;
                                    double ringRadius =
                                            5.5 * Math.max(0.2, 1.0 - elapsed[0] / 62.5);
                                    for (int i = 0; i < 16; i++) {
                                        double angle = i * Math.PI / 8.0 + elapsed[0] * 0.2;
                                        center.getWorld()
                                                .spawnParticle(
                                                        Particle.PORTAL,
                                                        center.getX()
                                                                + Math.cos(angle) * ringRadius,
                                                        center.getY() + 0.4,
                                                        center.getZ()
                                                                + Math.sin(angle) * ringRadius,
                                                        1,
                                                        0,
                                                        0,
                                                        0,
                                                        0);
                                    }
                                    if (elapsed[0] < 50) {
                                        for (Player enemy : ctx.aliveFighters()) {
                                            if (enemy.equals(player)
                                                    || !enemy.getWorld().equals(center.getWorld())
                                                    || enemy.getLocation().distanceSquared(center)
                                                            > 5.5 * 5.5
                                                    || !exposed(center, enemy)) {
                                                continue;
                                            }
                                            enemy.setVelocity(
                                                    vortexPull(
                                                            enemy.getLocation().toVector(),
                                                            center.toVector()));
                                        }
                                        return;
                                    }
                                    if (holder[0] != null) holder[0].cancel();
                                    center.getWorld()
                                            .playSound(
                                                    center,
                                                    Sound.ENTITY_SHULKER_BULLET_HIT,
                                                    1.0f,
                                                    0.55f);
                                    center.getWorld()
                                            .spawnParticle(
                                                    Particle.EXPLOSION,
                                                    center,
                                                    2,
                                                    0.4,
                                                    0.4,
                                                    0.4,
                                                    0);
                                    for (Player enemy : ctx.aliveFighters()) {
                                        if (!ctx.isFighting(player)) break;
                                        if (enemy.equals(player)
                                                || !enemy.getWorld().equals(center.getWorld())
                                                || enemy.getLocation().distanceSquared(center)
                                                        > 5.5 * 5.5
                                                || !exposed(center, enemy)) {
                                            continue;
                                        }
                                        ctx.dealAbilityDamage(player, enemy, 3.5, "gravity", true);
                                        if (ctx.isFighting(enemy)) {
                                            Vector v = enemy.getVelocity();
                                            enemy.setVelocity(
                                                    new Vector(
                                                            v.getX() * 0.4, 0.38, v.getZ() * 0.4));
                                        }
                                    }
                                },
                                1L,
                                4L);
        ctx.trackTask(holder[0]);
        completeActiveUse(
                player, state, RoundsCard.W_GRAVITY_STAFF, 11_000L, now, Material.ENDER_EYE);
        return true;
    }

    private boolean activateBloodAxe(
            Player player, RoundsFighterState state, long now, PlayerInteractEvent event) {
        event.setCancelled(true);
        if (!state.isReady(RoundsCard.W_BLOOD_AXE, now)) {
            sendCooldown(player, state.remainingMs(RoundsCard.W_BLOOD_AXE, now));
            return true;
        }
        if (player.getHealth() <= 2.5) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return true;
        }
        player.setHealth(Math.max(0.5, player.getHealth() - 2.0));
        ctx.notifySelfNonDotHit(player, 2.0);
        bloodAxeBuffUntilMs.put(player.getUniqueId(), now + 4_000L);
        player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 80, 0));
        player.getWorld()
                .playSound(player.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 1.0f, 1.2f);
        player.getWorld()
                .spawnParticle(
                        Particle.DAMAGE_INDICATOR,
                        player.getLocation().add(0, 1.0, 0),
                        8,
                        0.3,
                        0.4,
                        0.3,
                        0.05);
        completeActiveUse(player, state, RoundsCard.W_BLOOD_AXE, 11_000L, now, null);
        return true;
    }

    private boolean activateChaosDie(
            Player player,
            RoundsFighterState state,
            EquipmentSlot hand,
            ItemStack item,
            long now,
            PlayerInteractEvent event) {
        event.setCancelled(true);
        if (!state.isReady(RoundsCard.W_CHAOS_DIE, now)) {
            sendCooldown(player, state.remainingMs(RoundsCard.W_CHAOS_DIE, now));
            return true;
        }

        int roll = Math.floorMod(state.nextChaosRoll, 5);
        switch (roll) {
            case 0 -> {
                player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 70, 1));
                player.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 70, 1));
                player.getWorld()
                        .playSound(
                                player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.9f, 1.4f);
            }
            case 1 -> {
                ctx.grantAbsorption(player, 3.5, 120);
                player.getWorld()
                        .playSound(
                                player.getLocation(),
                                Sound.BLOCK_ENCHANTMENT_TABLE_USE,
                                1.0f,
                                1.2f);
            }
            case 2 -> {
                Location origin = player.getLocation();
                origin.getWorld().playSound(origin, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.3f);
                origin.getWorld()
                        .spawnParticle(
                                Particle.FLAME,
                                origin.clone().add(0, 1, 0),
                                22,
                                1.4,
                                0.4,
                                1.4,
                                0.05);
                for (Player enemy : ctx.aliveFighters()) {
                    if (enemy.equals(player)
                            || !enemy.getWorld().equals(origin.getWorld())
                            || enemy.getLocation().distanceSquared(origin) > 5.0 * 5.0
                            || !exposed(origin.clone().add(0, 0.8, 0), enemy)) {
                        continue;
                    }
                    ctx.dealAbilityDamage(player, enemy, 3.0, "chaos", false);
                    if (ctx.isFighting(enemy)) {
                        Vector push = horizontalPush(origin, enemy.getLocation(), 0.85, 0.35);
                        enemy.setVelocity(push);
                        ctx.tagKnockback(enemy, player, Math.hypot(push.getX(), push.getZ()));
                    }
                }
            }
            case 3 -> {
                fireHomingSparks(player);
            }
            default -> {
                Location blinkDest = forwardBlinkTarget(player, 5.0);
                player.getWorld()
                        .spawnParticle(
                                Particle.PORTAL,
                                player.getLocation().add(0, 1, 0),
                                16,
                                0.3,
                                0.5,
                                0.3,
                                0.1);
                ctx.safeTeleport(player, blinkDest);
                ctx.onMobilityTrigger(player);
                player.getWorld()
                        .playSound(
                                player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.9f, 1.3f);
            }
        }

        state.nextChaosRoll = ctx.random().nextInt(5);
        if (item != null) {
            item.editMeta(
                    meta ->
                            meta.displayName(
                                    I18n.tr(
                                                    "rounds.item.chaos_die",
                                                    I18n.tr(
                                                            "rounds.chaos.roll."
                                                                    + state.nextChaosRoll))
                                            .color(RoundsCard.W_CHAOS_DIE.rarity.color)));
            ItemStack updated = I18n.item(item, player);
            if (hand == EquipmentSlot.OFF_HAND) {
                player.getInventory().setItemInOffHand(updated);
            } else {
                player.getInventory().setItemInMainHand(updated);
            }
        }

        completeActiveUse(
                player, state, RoundsCard.W_CHAOS_DIE, 7_500L, now, Material.AMETHYST_SHARD);
        return true;
    }

    private boolean activateLightningRod(
            Player player, RoundsFighterState state, long now, PlayerInteractEvent event) {
        event.setCancelled(true);
        if (!state.isReady(RoundsCard.W_LIGHTNING_ROD, now)) {
            sendCooldown(player, state.remainingMs(RoundsCard.W_LIGHTNING_ROD, now));
            return true;
        }
        Location eye = player.getEyeLocation();
        RayTraceResult hit =
                player.getWorld()
                        .rayTraceBlocks(
                                eye, eye.getDirection(), 20.0, FluidCollisionMode.NEVER, true);
        if (hit == null || hit.getHitBlock() == null) {
            ctx.sendActionBar(
                    player, I18n.tr("rounds.proc.no_target").color(NamedTextColor.YELLOW));
            return true;
        }
        Location strike = hit.getHitBlock().getLocation().add(0.5, 1.05, 0.5);
        if (!player.getWorld().getWorldBorder().isInside(strike) || !ctx.arena().contains(strike)) {
            ctx.sendActionBar(
                    player, I18n.tr("rounds.proc.no_target").color(NamedTextColor.YELLOW));
            return true;
        }

        strike.getWorld().playSound(strike, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.7f, 1.8f);
        Particle.DustOptions gold = new Particle.DustOptions(Color.fromRGB(0xFFD700), 1.3f);
        int[] ticks = {0};
        BukkitTask[] holder = {null};
        holder[0] =
                Bukkit.getScheduler()
                        .runTaskTimer(
                                ctx.plugin(),
                                () -> {
                                    if (!ctx.isFighting(player)
                                            || !player.getWorld().equals(strike.getWorld())) {
                                        if (holder[0] != null) holder[0].cancel();
                                        return;
                                    }
                                    if (ticks[0] < 17) {
                                        for (int i = 0; i < 18; i++) {
                                            double angle = i * Math.PI / 9.0;
                                            strike.getWorld()
                                                    .spawnParticle(
                                                            Particle.DUST,
                                                            strike.getX() + Math.cos(angle) * 3.0,
                                                            strike.getY() + 0.15,
                                                            strike.getZ() + Math.sin(angle) * 3.0,
                                                            1,
                                                            0,
                                                            0,
                                                            0,
                                                            0,
                                                            gold);
                                        }
                                        ticks[0] += 3;
                                        return;
                                    }
                                    if (holder[0] != null) holder[0].cancel();
                                    strike.getWorld().strikeLightningEffect(strike);
                                    for (Player enemy : ctx.aliveFighters()) {
                                        if (enemy.equals(player)
                                                || !enemy.getWorld().equals(strike.getWorld())
                                                || enemy.getLocation().distanceSquared(strike)
                                                        > 3.0 * 3.0
                                                || !exposed(strike, enemy)) {
                                            continue;
                                        }
                                        ctx.dealAbilityDamage(
                                                player, enemy, 4.5, "lightning", false);
                                        if (ctx.isFighting(enemy)) {
                                            enemy.addPotionEffect(
                                                    new PotionEffect(
                                                            PotionEffectType.GLOWING, 80, 0));
                                        }
                                    }
                                },
                                0L,
                                3L);
        ctx.trackTask(holder[0]);
        completeActiveUse(
                player, state, RoundsCard.W_LIGHTNING_ROD, 9_000L, now, Material.LIGHTNING_ROD);
        return true;
    }

    private boolean activateBlinkDagger(
            Player player, RoundsFighterState state, long now, PlayerInteractEvent event) {
        event.setCancelled(true);
        if (!state.isReady(RoundsCard.W_BLINK_DAGGER, now)) {
            sendCooldown(player, state.remainingMs(RoundsCard.W_BLINK_DAGGER, now));
            return true;
        }
        Location from = player.getLocation().clone();
        Location dest = forwardBlinkTarget(player, 6.0);
        from.getWorld()
                .spawnParticle(
                        Particle.LARGE_SMOKE,
                        from.clone().add(0, 0.2, 0),
                        10,
                        0.25,
                        0.2,
                        0.25,
                        0.02);
        ctx.safeTeleport(player, dest);
        ctx.maskEquipment(player, 24);
        ctx.onMobilityTrigger(player);
        player.getWorld()
                .spawnParticle(
                        Particle.LARGE_SMOKE,
                        player.getLocation().add(0, 0.2, 0),
                        10,
                        0.25,
                        0.2,
                        0.25,
                        0.02);
        player.getWorld()
                .playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.5f);
        completeActiveUse(player, state, RoundsCard.W_BLINK_DAGGER, 7_000L, now, null);
        return true;
    }

    private boolean activateQuantumSwap(
            Player player, RoundsFighterState state, long now, PlayerInteractEvent event) {
        event.setCancelled(true);
        if (!state.isReady(RoundsCard.PHY_QUANTUM_SWAP, now)) {
            sendCooldown(player, state.remainingMs(RoundsCard.PHY_QUANTUM_SWAP, now));
            return true;
        }
        Player target = selectAimedTarget(player, 18.0);
        if (target == null) {
            ctx.sendActionBar(
                    player, I18n.tr("rounds.proc.no_target").color(NamedTextColor.YELLOW));
            return true;
        }
        if (!isGroundedInBorder(player) || !isGroundedInBorder(target)) {
            ctx.sendActionBar(
                    player, I18n.tr("rounds.proc.swap_unsafe").color(NamedTextColor.YELLOW));
            return true;
        }

        ctx.sendActionBar(
                player, I18n.tr("rounds.proc.swap_telegraph").color(NamedTextColor.LIGHT_PURPLE));
        player.getWorld().playSound(player.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.6f);

        int[] ticks = {0};
        BukkitTask[] holder = {null};
        holder[0] =
                Bukkit.getScheduler()
                        .runTaskTimer(
                                ctx.plugin(),
                                () -> {
                                    if (!ctx.isFighting(player) || !ctx.isFighting(target)) {
                                        if (holder[0] != null) holder[0].cancel();
                                        return;
                                    }
                                    if (ticks[0] < 8) {
                                        spawnBeam(
                                                player.getEyeLocation(),
                                                target.getEyeLocation(),
                                                Particle.WITCH);
                                        ticks[0] += 2;
                                        return;
                                    }
                                    if (holder[0] != null) holder[0].cancel();
                                    if (!isGroundedInBorder(player)
                                            || !isGroundedInBorder(target)) {
                                        ctx.sendActionBar(
                                                player,
                                                I18n.tr("rounds.proc.swap_unsafe")
                                                        .color(NamedTextColor.YELLOW));
                                        return;
                                    }
                                    Location casterOld = player.getLocation().clone();
                                    Location targetOld = target.getLocation().clone();
                                    ctx.safeTeleport(player, targetOld);
                                    ctx.safeTeleport(target, casterOld);
                                    casterOld
                                            .getWorld()
                                            .playSound(
                                                    casterOld,
                                                    Sound.ENTITY_ENDERMAN_TELEPORT,
                                                    1.0f,
                                                    1.2f);
                                    targetOld
                                            .getWorld()
                                            .playSound(
                                                    targetOld,
                                                    Sound.ENTITY_ENDERMAN_TELEPORT,
                                                    1.0f,
                                                    1.2f);
                                    TNTPrimed mini =
                                            casterOld
                                                    .getWorld()
                                                    .spawn(
                                                            casterOld.clone().add(0, 0.25, 0),
                                                            TNTPrimed.class,
                                                            tnt -> {
                                                                tnt.setSource(player);
                                                                tnt.setFuseTicks(22);
                                                                tnt.setYield(0.0f);
                                                                tnt.setIsIncendiary(false);
                                                                tnt.setPersistent(false);
                                                                tnt.getPersistentDataContainer()
                                                                        .set(
                                                                                TNT_KEY,
                                                                                PersistentDataType
                                                                                        .STRING,
                                                                                "swap");
                                                                tnt.getPersistentDataContainer()
                                                                        .set(
                                                                                TNT_OWNER_KEY,
                                                                                PersistentDataType
                                                                                        .STRING,
                                                                                player.getUniqueId()
                                                                                        .toString());
                                                            });
                                    if (mini.isValid()) {
                                        ctx.trackEntity(mini);
                                    }
                                },
                                0L,
                                2L);
        ctx.trackTask(holder[0]);

        state.setCooldown(
                RoundsCard.PHY_QUANTUM_SWAP,
                now,
                11_000L,
                ctx.playerCdr(player.getUniqueId()),
                true);
        ctx.onActiveGadgetUsed(player, RoundsCard.PHY_QUANTUM_SWAP, 11_000L);
        long rem = state.remainingMs(RoundsCard.PHY_QUANTUM_SWAP, now);
        if (rem > 0L) {
            player.setCooldown(Material.CHORUS_FRUIT, (int) Math.ceil(rem / 50.0));
        }
        return true;
    }

    private boolean activateTimeAnchor(
            Player player, RoundsFighterState state, long now, PlayerInteractEvent event) {
        event.setCancelled(true);
        if (!state.isReady(RoundsCard.META_TIME_ANCHOR, now)) {
            sendCooldown(player, state.remainingMs(RoundsCard.META_TIME_ANCHOR, now));
            return true;
        }
        RoundsFighterState.HistoryPoint snapshot = state.historyAtOrBefore(now - 3_500L);
        if (snapshot == null
                || snapshot.location() == null
                || !ctx.arena().contains(snapshot.location())
                || !player.getWorld().getWorldBorder().isInside(snapshot.location())) {
            ctx.sendActionBar(
                    player, I18n.tr("rounds.proc.no_target").color(NamedTextColor.YELLOW));
            return true;
        }

        double lost = Math.min(3.5, state.healthLostInLast(now, 3_500L, player.getHealth()));
        Location from = player.getLocation();
        from.getWorld()
                .spawnParticle(
                        Particle.PORTAL, from.clone().add(0, 1, 0), 18, 0.35, 0.5, 0.35, 0.1);
        ctx.safeTeleport(player, snapshot.location());
        player.setFireTicks(0);
        if (lost > 0.0) {
            ctx.grantHeal(player, lost);
        }
        player.getWorld()
                .spawnParticle(
                        Particle.END_ROD,
                        player.getLocation().add(0, 1, 0),
                        16,
                        0.3,
                        0.5,
                        0.3,
                        0.05);
        player.getWorld()
                .playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 1.4f);

        state.setCooldown(
                RoundsCard.META_TIME_ANCHOR,
                now,
                18_000L,
                ctx.playerCdr(player.getUniqueId()),
                true);
        ctx.onActiveGadgetUsed(player, RoundsCard.META_TIME_ANCHOR, 18_000L);
        long rem = state.remainingMs(RoundsCard.META_TIME_ANCHOR, now);
        if (rem > 0L) {
            player.setCooldown(Material.RECOVERY_COMPASS, (int) Math.ceil(rem / 50.0));
        }
        return true;
    }

    private boolean activateBouncePad(
            Player player, RoundsFighterState state, long now, PlayerInteractEvent event) {
        event.setCancelled(true);
        if (ctx.hasCard(player.getUniqueId(), RoundsCard.PHY_HEAVY_CURSE)) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return true;
        }
        if (!state.isReady(RoundsCard.PHY_BOUNCE_PAD, now)) {
            sendCooldown(player, state.remainingMs(RoundsCard.PHY_BOUNCE_PAD, now));
            return true;
        }

        Vector vel = player.getVelocity();
        player.setVelocity(new Vector(vel.getX(), 0.85, vel.getZ()));
        Block beneath = player.getLocation().subtract(0, 0.2, 0).getBlock();
        if (beneath.getType() != Material.BARRIER && ctx.arena().contains(beneath.getLocation())) {
            ctx.arena()
                    .addTempBlock(
                            player.getUniqueId(), beneath, Material.SLIME_BLOCK, now + 4_000L, 2);
        }
        player.getWorld()
                .playSound(player.getLocation(), Sound.BLOCK_SLIME_BLOCK_PLACE, 1.0f, 1.2f);
        ctx.onMobilityTrigger(player);
        completeActiveUse(
                player, state, RoundsCard.PHY_BOUNCE_PAD, 6_000L, now, Material.HONEY_BLOCK);
        return true;
    }

    private void completeActiveUse(
            Player player,
            RoundsFighterState state,
            RoundsCard card,
            long baseCdMs,
            long nowMs,
            Material cooldownMaterial) {
        state.setCooldown(card, nowMs, baseCdMs, ctx.playerCdr(player.getUniqueId()), false);
        ctx.onActiveGadgetUsed(player, card, baseCdMs);
        if (cooldownMaterial != null) {
            long rem = state.remainingMs(card, nowMs);
            if (rem > 0L) {
                player.setCooldown(cooldownMaterial, (int) Math.ceil(rem / 50.0));
            }
        }
    }

    private void handleCryoOrbHit(Player shooter, Projectile proj, ProjectileHitEvent event) {
        if (event.getHitEntity() instanceof Player victim
                && !victim.equals(shooter)
                && ctx.isFighting(victim)) {
            ctx.dealAbilityDamage(shooter, victim, 1.5, "frost", false);
            if (ctx.isFighting(victim)) {
                ctx.applyControl(victim, new PotionEffect(PotionEffectType.SLOWNESS, 40, 1));
                victim.getWorld()
                        .spawnParticle(
                                Particle.SNOWFLAKE,
                                victim.getLocation().add(0, 1, 0),
                                12,
                                0.3,
                                0.4,
                                0.3,
                                0.02);
                victim.getWorld()
                        .playSound(victim.getLocation(), Sound.BLOCK_GLASS_BREAK, 0.8f, 1.6f);
            }
        }
    }

    private void handleWebCocoonHit(Player shooter, Projectile proj, ProjectileHitEvent event) {
        Location impact =
                event.getHitEntity() != null
                        ? event.getHitEntity().getLocation()
                        : (event.getHitBlock() != null
                                ? event.getHitBlock()
                                        .getRelative(
                                                event.getHitBlockFace() != null
                                                        ? event.getHitBlockFace()
                                                        : BlockFace.UP)
                                        .getLocation()
                                        .add(0.5, 0.0, 0.5)
                                : proj.getLocation());

        long expiresAt = ctx.nowMs() + 4_000L;
        Block center = impact.getBlock();
        int[][] offsets = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int placed = 0;
        for (int[] offset : offsets) {
            if (placed >= 3) break;
            Block cell = center.getRelative(offset[0], 0, offset[1]);
            if (ctx.arena().canPlace(cell) && cell.getType().isAir()) {
                ctx.arena()
                        .addTempBlock(shooter.getUniqueId(), cell, Material.COBWEB, expiresAt, 6);
                placed++;
            }
        }
        impact.getWorld().spawnParticle(Particle.CLOUD, impact, 14, 0.7, 0.3, 0.7, 0.02);
        impact.getWorld().playSound(impact, Sound.BLOCK_COBWEB_PLACE, 1.0f, 0.9f);

        Entity hitEntity = event.getHitEntity();
        for (Player enemy : ctx.aliveFighters()) {
            if (enemy.equals(shooter) || !enemy.getWorld().equals(impact.getWorld())) continue;
            if (enemy.equals(hitEntity)
                    || enemy.getLocation().distanceSquared(impact) <= 2.5 * 2.5) {
                ctx.dealAbilityDamage(shooter, enemy, 2.5, "poison", true);
                if (ctx.isFighting(enemy)) {
                    enemy.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 60, 1));
                }
            }
        }
    }

    private void handleVoidPearlHit(Player shooter, Projectile proj, ProjectileHitEvent event) {
        event.setCancelled(true);
        proj.remove();
        Location dest = proj.getLocation().clone();
        dest.setYaw(shooter.getLocation().getYaw());
        dest.setPitch(shooter.getLocation().getPitch());
        ctx.safeTeleport(shooter, dest);
        if (shooter.getHealth() > 1.0) {
            shooter.setHealth(Math.max(1.0, shooter.getHealth() - 2.0));
        }
        shooter.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 30, 0));
        ctx.onMobilityTrigger(shooter);
        dest.getWorld().playSound(dest, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.1f);
        dest.getWorld()
                .spawnParticle(
                        Particle.PORTAL, dest.clone().add(0, 1, 0), 20, 0.35, 0.5, 0.35, 0.1);
    }

    private void fireHomingSparks(Player caster) {
        for (int i = 0; i < 2; i++) {
            long delay = i * 5L;
            BukkitTask task =
                    Bukkit.getScheduler()
                            .runTaskLater(
                                    ctx.plugin(),
                                    () -> {
                                        if (!ctx.isFighting(caster)) return;
                                        Player target = nearestVisibleEnemy(caster, 16.0);
                                        if (target == null) {
                                            Location ahead =
                                                    caster.getEyeLocation()
                                                            .add(
                                                                    caster.getEyeLocation()
                                                                            .getDirection()
                                                                            .multiply(4.0));
                                            spawnBeam(
                                                    caster.getEyeLocation(),
                                                    ahead,
                                                    Particle.ELECTRIC_SPARK);
                                            caster.getWorld()
                                                    .playSound(
                                                            caster.getLocation(),
                                                            Sound.ENTITY_FIREWORK_ROCKET_TWINKLE,
                                                            0.8f,
                                                            1.4f);
                                            return;
                                        }
                                        spawnBeam(
                                                caster.getEyeLocation(),
                                                target.getEyeLocation(),
                                                Particle.ELECTRIC_SPARK);
                                        caster.getWorld()
                                                .playSound(
                                                        target.getLocation(),
                                                        Sound.ENTITY_FIREWORK_ROCKET_BLAST,
                                                        0.8f,
                                                        1.6f);
                                        ctx.dealAbilityDamage(
                                                caster, target, 2.5, "lightning", false);
                                    },
                                    delay);
            ctx.trackTask(task);
        }
    }

    private void tickRefill(
            Player player,
            Map<UUID, Long> timers,
            long nowMs,
            long intervalMs,
            int cap,
            Material material,
            java.util.function.Supplier<ItemStack> itemFactory) {
        UUID id = player.getUniqueId();
        int owned = countMaterial(player, material);
        if (owned >= cap) {
            timers.remove(id);
            return;
        }
        Long nextAt = timers.get(id);
        if (nextAt == null) {
            timers.put(id, nowMs + intervalMs);
            return;
        }
        if (nowMs < nextAt) return;

        ItemStack stack = itemFactory != null ? itemFactory.get() : new ItemStack(material, 1);
        player.getInventory().addItem(stack);
        if (owned + 1 >= cap) {
            timers.remove(id);
        } else {
            timers.put(id, Math.max(nowMs + 500L, nextAt + intervalMs));
        }
    }

    private static void replenishArrows(Player player) {
        PlayerInventory inv = player.getInventory();
        int count = countMaterial(player, Material.ARROW);
        if (count >= 16) return;
        int slot = inv.first(Material.ARROW);
        if (slot >= 0) {
            ItemStack arrows = inv.getItem(slot);
            if (arrows != null) {
                arrows.setAmount(64);
                inv.setItem(slot, arrows);
            }
            return;
        }
        ItemStack slot9 = inv.getItem(9);
        if (slot9 == null || slot9.getType().isAir()) {
            inv.setItem(9, new ItemStack(Material.ARROW, 64));
        } else {
            inv.addItem(new ItemStack(Material.ARROW, 64));
        }
    }

    private ItemStack buildCardItem(Player player, RoundsCard card, RoundsFighterState state) {
        int amount =
                switch (card) {
                    case W_FROST_ORBS -> 4;
                    case W_TNT_SATCHEL -> 3;
                    default -> 1;
                };
        ItemStack item = new ItemStack(card.icon, amount);
        item.editMeta(
                meta -> {
                    if (card.icon.getMaxStackSize() == 1) {
                        meta.setUnbreakable(true);
                    }
                    Component name =
                            card == RoundsCard.W_CHAOS_DIE
                                    ? I18n.tr(
                                                    "rounds.item.chaos_die",
                                                    I18n.tr(
                                                            "rounds.chaos.roll."
                                                                    + state.nextChaosRoll))
                                            .color(card.rarity.color)
                                    : card.title();
                    meta.displayName(name);
                    meta.lore(List.of(card.description().color(NamedTextColor.GRAY)));
                    meta.getPersistentDataContainer()
                            .set(CARD_KEY, PersistentDataType.STRING, card.id());
                });

        switch (card) {
            case W_RAIL_CROSSBOW -> item.editMeta(m -> m.addEnchant(Enchantment.PIERCING, 2, true));
            case W_FLAME_BOW -> item.editMeta(m -> m.addEnchant(Enchantment.FLAME, 1, true));
            case W_HARPOON -> item.editMeta(m -> m.addEnchant(Enchantment.LOYALTY, 3, true));
            case W_SOUL_SCYTHE -> {
                var modifiers = copyNonWeaponModifiers(item, true, true);
                modifiers.addModifier(
                        Attribute.ATTACK_DAMAGE,
                        new AttributeModifier(
                                SCYTHE_DMG_KEY,
                                5.0,
                                AttributeModifier.Operation.ADD_NUMBER,
                                EquipmentSlotGroup.MAINHAND));
                modifiers.addModifier(
                        Attribute.ATTACK_SPEED,
                        new AttributeModifier(
                                SCYTHE_SPD_KEY,
                                -2.4,
                                AttributeModifier.Operation.ADD_NUMBER,
                                EquipmentSlotGroup.MAINHAND));
                item.setData(DataComponentTypes.ATTRIBUTE_MODIFIERS, modifiers.build());
            }
            case W_CHARGE_SPEAR -> {
                var modifiers = copyNonWeaponModifiers(item, true, false);
                modifiers.addModifier(
                        Attribute.ATTACK_DAMAGE,
                        new AttributeModifier(
                                SPEAR_DMG_KEY,
                                4.5,
                                AttributeModifier.Operation.ADD_NUMBER,
                                EquipmentSlotGroup.MAINHAND));
                modifiers.addModifier(
                        Attribute.ENTITY_INTERACTION_RANGE,
                        new AttributeModifier(
                                SPEAR_REACH_KEY,
                                0.25,
                                AttributeModifier.Operation.ADD_NUMBER,
                                EquipmentSlotGroup.MAINHAND));
                item.setData(DataComponentTypes.ATTRIBUTE_MODIFIERS, modifiers.build());
            }
            case W_BLOOD_AXE -> {
                var modifiers = copyNonWeaponModifiers(item, true, true);
                modifiers.addModifier(
                        Attribute.ATTACK_DAMAGE,
                        new AttributeModifier(
                                BLOOD_AXE_DMG_KEY,
                                6.0,
                                AttributeModifier.Operation.ADD_NUMBER,
                                EquipmentSlotGroup.MAINHAND));
                modifiers.addModifier(
                        Attribute.ATTACK_SPEED,
                        new AttributeModifier(
                                BLOOD_AXE_SPD_KEY,
                                -2.9,
                                AttributeModifier.Operation.ADD_NUMBER,
                                EquipmentSlotGroup.MAINHAND));
                item.setData(DataComponentTypes.ATTRIBUTE_MODIFIERS, modifiers.build());
            }
            default -> {}
        }

        return I18n.item(item, player);
    }

    private static String gadgetNameKey(RoundsCard card) {
        return switch (card) {
            case PHY_QUANTUM_SWAP -> "rounds.item.swap_gadget";
            case META_TIME_ANCHOR -> "rounds.item.anchor_gadget";
            case PHY_BOUNCE_PAD -> "rounds.item.bounce_gadget";
            default -> null;
        };
    }

    private static boolean hasProjectileTag(Projectile proj, String expected) {
        return proj != null
                && expected.equals(
                        proj.getPersistentDataContainer()
                                .get(PROJECTILE_KEY, PersistentDataType.STRING));
    }

    private static ItemStack buildGadgetItem(Player player, RoundsCard card, String nameKey) {
        ItemStack item = new ItemStack(card.icon, 1);
        item.editMeta(
                meta -> {
                    meta.displayName(I18n.tr(nameKey).color(card.rarity.color));
                    meta.lore(List.of(card.description().color(NamedTextColor.GRAY)));
                    meta.getPersistentDataContainer()
                            .set(CARD_KEY, PersistentDataType.STRING, card.id());
                });
        return I18n.item(item, player);
    }

    private static ItemAttributeModifiers.Builder copyNonWeaponModifiers(
            ItemStack item, boolean skipDamage, boolean skipSpeed) {
        var builder = ItemAttributeModifiers.itemAttributes();
        var original = item.getData(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        if (original != null) {
            for (var entry : original.modifiers()) {
                if (skipDamage && entry.attribute() == Attribute.ATTACK_DAMAGE) continue;
                if (skipSpeed && entry.attribute() == Attribute.ATTACK_SPEED) continue;
                builder.addModifier(
                        entry.attribute(), entry.modifier(), entry.getGroup(), entry.display());
            }
        }
        return builder;
    }

    private static ItemStack unbreakable(Material material) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> meta.setUnbreakable(true));
        return item;
    }

    private static void placeUtility(
            PlayerInventory inv, int preferredSlot, int fallbackSlot, ItemStack item) {
        ItemStack existing = inv.getItem(preferredSlot);
        if (existing == null || existing.getType().isAir()) {
            inv.setItem(preferredSlot, item);
        } else if (fallbackSlot < 9
                && (inv.getItem(fallbackSlot) == null
                        || inv.getItem(fallbackSlot).getType().isAir())) {
            inv.setItem(fallbackSlot, item);
        } else {
            inv.addItem(item);
        }
    }

    private static Material woolMaterial(UUID playerId) {
        int index = Math.floorMod(playerId.hashCode(), WOOL_PALETTE.length);
        return WOOL_PALETTE[index];
    }

    private boolean hasCardInInventory(Player player, RoundsCard card) {
        for (ItemStack stack : player.getInventory().getContents()) {
            if (cardOf(stack) == card) return true;
        }
        return false;
    }

    private static int countMaterial(Player player, Material material) {
        int total = 0;
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == material) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    private static void consumeOne(Player player, EquipmentSlot hand, ItemStack item) {
        int next = item.getAmount() - 1;
        if (hand == EquipmentSlot.OFF_HAND) {
            if (next <= 0) {
                player.getInventory().setItemInOffHand(null);
            } else {
                item.setAmount(next);
                player.getInventory().setItemInOffHand(item);
            }
        } else {
            if (next <= 0) {
                player.getInventory().setItemInMainHand(null);
            } else {
                item.setAmount(next);
                player.getInventory().setItemInMainHand(item);
            }
        }
    }

    private void sendCooldown(Player player, long remainingMs) {
        String formatted = String.format(Locale.ROOT, "%.1f", Math.max(0.1, remainingMs / 1000.0));
        ctx.sendActionBar(
                player, I18n.tr("rounds.proc.cooldown", formatted).color(NamedTextColor.YELLOW));
    }

    private Location forwardBlinkTarget(Player player, double maxRange) {
        Location eye = player.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        RayTraceResult hit =
                player.getWorld()
                        .rayTraceBlocks(eye, dir, maxRange, FluidCollisionMode.NEVER, true);
        double dist =
                hit == null
                        ? maxRange
                        : Math.max(0.0, hit.getHitPosition().distance(eye.toVector()) - 0.65);
        Location dest = player.getLocation().clone().add(dir.multiply(dist));
        dest.setYaw(player.getLocation().getYaw());
        dest.setPitch(player.getLocation().getPitch());
        return dest;
    }

    private Player selectAimedTarget(Player caster, double range) {
        Player selected = null;
        double bestAlign = 0.75;
        double bestDistSq = Double.MAX_VALUE;
        Location eye = caster.getEyeLocation();
        Vector facing = eye.getDirection();
        for (Player p : ctx.aliveFighters()) {
            if (p.equals(caster)
                    || !p.getWorld().equals(caster.getWorld())
                    || !caster.hasLineOfSight(p)) {
                continue;
            }
            Vector delta = p.getEyeLocation().toVector().subtract(eye.toVector());
            double distSq = delta.lengthSquared();
            if (distSq > range * range || distSq < 1.0e-6) continue;
            double align = delta.normalize().dot(facing);
            if (align > bestAlign || (align == bestAlign && distSq < bestDistSq)) {
                bestAlign = align;
                bestDistSq = distSq;
                selected = p;
            }
        }
        return selected;
    }

    private Player nearestVisibleEnemy(Player caster, double range) {
        Player nearest = null;
        double bestSq = range * range;
        for (Player p : ctx.aliveFighters()) {
            if (p.equals(caster)
                    || !p.getWorld().equals(caster.getWorld())
                    || !caster.hasLineOfSight(p)) {
                continue;
            }
            double distSq = caster.getLocation().distanceSquared(p.getLocation());
            if (distSq <= bestSq) {
                bestSq = distSq;
                nearest = p;
            }
        }
        return nearest;
    }

    private boolean isGroundedInBorder(Player player) {
        Location loc = player.getLocation();
        return ctx.arena().contains(loc)
                && player.getWorld().getWorldBorder().isInside(loc)
                && ctx.arena().heightAboveGround(loc) <= 0.5;
    }

    private double hitDistance(Entity proj, Player attacker, Player victim, double fallback) {
        Location origin = projOrigin.remove(proj.getUniqueId());
        if (origin != null && origin.getWorld().equals(victim.getWorld())) {
            return origin.distance(victim.getLocation());
        }
        if (fallback > 0.0) return fallback;
        return attacker.getWorld().equals(victim.getWorld())
                ? attacker.getLocation().distance(victim.getLocation())
                : 0.0;
    }

    private float resolveBowForce(Entity proj) {
        Float recorded = arrowForce.remove(proj.getUniqueId());
        if (recorded != null) return recorded;
        return (float) (proj.getVelocity().length() / 3.0);
    }

    private static boolean isNearSolidBlock(Location loc) {
        if (loc.getBlock().isSolid()) return true;
        for (int dx = -1; dx <= 1; dx += 2) {
            if (loc.clone().add(dx * 0.45, 0, 0).getBlock().isSolid()) return true;
            if (loc.clone().add(0, dx * 0.45, 0).getBlock().isSolid()) return true;
            if (loc.clone().add(0, 0, dx * 0.45).getBlock().isSolid()) return true;
        }
        return false;
    }

    private static boolean exposed(Location point, LivingEntity target) {
        Location from = point.clone().add(0, 0.2, 0);
        Vector direction =
                target.getLocation()
                        .add(0, Math.min(0.8, target.getHeight() / 2.0), 0)
                        .toVector()
                        .subtract(from.toVector());
        double distance = direction.length();
        return distance < 1.0e-6
                || point.getWorld()
                                .rayTraceBlocks(
                                        from,
                                        direction.normalize(),
                                        distance,
                                        FluidCollisionMode.NEVER,
                                        true)
                        == null;
    }

    private static Vector vortexPull(Vector victim, Vector center) {
        Vector toward = center.clone().subtract(victim);
        double dist = toward.length();
        if (dist < 0.6) return new Vector(0, 0.04, 0);
        return toward.normalize().multiply(Math.clamp(dist * 0.09 + 0.18, 0.22, 0.52)).setY(0.08);
    }

    private static Vector zipVelocity(Vector from, Vector to) {
        Vector delta = to.clone().subtract(from);
        Vector horiz = delta.clone().setY(0);
        double dist = horiz.length();
        Vector out =
                dist > 1.0e-6
                        ? horiz.normalize().multiply(Math.clamp(dist * 0.13 + 0.45, 0.55, 1.45))
                        : new Vector();
        double y = Math.clamp(delta.getY() * 0.16 + 0.38, 0.30, 0.85);
        return out.setY(y);
    }

    private static Vector yankVelocity(Vector victim, Vector grappler) {
        Vector delta = grappler.clone().subtract(victim).setY(0);
        if (delta.lengthSquared() < 1.0e-6) return new Vector(0, 0.25, 0);
        return delta.normalize().multiply(1.15).setY(0.32);
    }

    private static Vector horizontalPush(
            Location from, Location to, double horizSpeed, double yVel) {
        Vector away = to.toVector().subtract(from.toVector()).setY(0);
        if (away.lengthSquared() < 1.0e-6) away = new Vector(0, 0, 1);
        return away.normalize().multiply(horizSpeed).setY(yVel);
    }

    private static void spawnBeam(Location from, Location to, Particle particle) {
        if (!from.getWorld().equals(to.getWorld())) return;
        Vector delta = to.toVector().subtract(from.toVector());
        double dist = delta.length();
        if (dist < 1.0e-4) return;
        Vector step = delta.normalize().multiply(0.5);
        Location cur = from.clone();
        for (double d = 0.0; d <= dist; d += 0.5) {
            from.getWorld().spawnParticle(particle, cur, 1, 0, 0, 0, 0);
            cur.add(step);
        }
    }
}
