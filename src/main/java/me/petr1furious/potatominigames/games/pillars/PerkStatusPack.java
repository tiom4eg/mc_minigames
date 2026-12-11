package me.petr1furious.potatominigames.games.pillars;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.attribute.AttributeModifier.Operation;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Match-local status, buff, curse, and trap perks driven by the owning perk ticker. */
final class PerkStatusPack implements Listener, AutoCloseable {
    private static final NamespacedKey SHRINK_KEY =
            new NamespacedKey("potatominigames", "perk_shrink");
    private static final NamespacedKey TITAN_SCALE_KEY =
            new NamespacedKey("potatominigames", "perk_titan_scale");
    private static final NamespacedKey TITAN_RANGE_KEY =
            new NamespacedKey("potatominigames", "perk_titan_range");
    private static final NamespacedKey TITAN_HEALTH_KEY =
            new NamespacedKey("potatominigames", "perk_titan_health");
    private static final NamespacedKey TITAN_KB_KEY =
            new NamespacedKey("potatominigames", "perk_titan_kb");
    private static final NamespacedKey STONE_KB_KEY =
            new NamespacedKey("potatominigames", "perk_stone_kb");
    private static final NamespacedKey STONE_JUMP_KEY =
            new NamespacedKey("potatominigames", "perk_stone_jump");
    private static final NamespacedKey HEAVY_KEY =
            new NamespacedKey("potatominigames", "perk_heavy");
    private static final String[] COMPASS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};

    private static final class VampireBuff {
        final long until;
        double healed;

        VampireBuff(long until) {
            this.until = until;
        }
    }

    private record Mimic(UUID owner, Block block, long until) {}

    private final PillarsPerks perks;
    private final Plugin plugin;
    private final World world;
    private final Supplier<List<Player>> players;
    private final PerkTerrain terrain;
    private final Map<UUID, Long> shrinkUntil = new HashMap<>();
    private final Map<UUID, Long> titanUntil = new HashMap<>();
    private final Map<UUID, Long> stoneUntil = new HashMap<>();
    private final Map<UUID, Long> heavyUntil = new HashMap<>();
    private final Map<UUID, Long> chameleonUntil = new HashMap<>();
    private final Map<UUID, VampireBuff> vampireBuffs = new HashMap<>();
    private final Map<UUID, Long> adrenalineCrashAt = new HashMap<>();
    private final Map<UUID, Long> radarUntil = new HashMap<>();
    private final List<Mimic> mimics = new ArrayList<>();
    private long tick;
    private boolean closed;

    PerkStatusPack(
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
        if (closed) return false;
        return switch (type) {
            case SHRINK_RAY -> shrinkRay(p);
            case TITAN_TONIC -> titanTonic(p);
            case CHAMELEON -> chameleon(p);
            case VAMPIRE_FANG -> vampireFang(p);
            case ADRENALINE -> adrenaline(p);
            case STONE_SKIN -> stoneSkin(p);
            case RADAR -> radar(p);
            case SPIN_CURSE -> spinCurse(p);
            case HEAVY_CURSE -> heavyCurse(p);
            case MIMIC_CHEST -> mimicChest(p, e);
            default -> false;
        };
    }

    void tick(long now) {
        if (closed) return;
        tick = now;
        expireModifiers(shrinkUntil, now, this::clearShrink);
        expireModifiers(titanUntil, now, this::clearTitan);
        expireModifiers(stoneUntil, now, this::clearStone);
        expireModifiers(heavyUntil, now, this::clearHeavy);
        chameleonUntil.entrySet().removeIf(entry -> now >= entry.getValue());
        vampireBuffs.entrySet().removeIf(entry -> now >= entry.getValue().until);
        var crashIt = adrenalineCrashAt.entrySet().iterator();
        while (crashIt.hasNext()) {
            var entry = crashIt.next();
            if (now < entry.getValue()) continue;
            crashIt.remove();
            Player p = Bukkit.getPlayer(entry.getKey());
            if (p != null && perks.active(p))
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 0));
        }
        radarUntil.entrySet().removeIf(entry -> now >= entry.getValue());
        if (now % 10 == 0 && !radarUntil.isEmpty()) {
            for (UUID id : List.copyOf(radarUntil.keySet())) {
                Player p = Bukkit.getPlayer(id);
                if (p != null && perks.active(p)) pingRadar(p);
            }
        }
        mimics.removeIf(m -> now >= m.until() || m.block().getType() != Material.CHEST);
    }

    void playerGone(Player p) {
        UUID id = p.getUniqueId();
        if (shrinkUntil.remove(id) != null) clearShrink(p);
        if (titanUntil.remove(id) != null) clearTitan(p);
        if (stoneUntil.remove(id) != null) clearStone(p);
        if (heavyUntil.remove(id) != null) clearHeavy(p);
        cancelChameleon(p);
        vampireBuffs.remove(id);
        adrenalineCrashAt.remove(id);
        radarUntil.remove(id);
        mimics.removeIf(
                m -> {
                    if (!m.owner().equals(id)) return false;
                    terrain.changed(m.block());
                    if (m.block().getType() == Material.CHEST)
                        m.block().setType(Material.AIR, false);
                    return true;
                });
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        HandlerList.unregisterAll(this);
        clearAllModifiers(shrinkUntil, this::clearShrink);
        clearAllModifiers(titanUntil, this::clearTitan);
        clearAllModifiers(stoneUntil, this::clearStone);
        clearAllModifiers(heavyUntil, this::clearHeavy);
        for (UUID id : List.copyOf(chameleonUntil.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.removePotionEffect(PotionEffectType.INVISIBILITY);
        }
        chameleonUntil.clear();
        vampireBuffs.clear();
        adrenalineCrashAt.clear();
        radarUntil.clear();
        for (Mimic m : mimics) {
            terrain.changed(m.block());
            if (m.block().getType() == Material.CHEST) m.block().setType(Material.AIR, false);
        }
        mimics.clear();
    }

    private boolean shrinkRay(Player p) {
        Player target = p.isSneaking() ? p : perks.rayTarget(p, 28);
        if (target == null) {
            PillarsPerks.message(p, "opponent_target");
            return false;
        }
        addModifier(target, Attribute.SCALE, SHRINK_KEY, -0.45, Operation.ADD_NUMBER);
        shrinkUntil.put(target.getUniqueId(), tick + 240);
        world.playSound(target.getLocation(), Sound.ENTITY_PUFFER_FISH_BLOW_OUT, 1f, 1f);
        return true;
    }

    private boolean titanTonic(Player p) {
        addModifier(p, Attribute.SCALE, TITAN_SCALE_KEY, 0.55, Operation.ADD_NUMBER);
        addModifier(
                p, Attribute.ENTITY_INTERACTION_RANGE, TITAN_RANGE_KEY, 1.5, Operation.ADD_NUMBER);
        addModifier(p, Attribute.MAX_HEALTH, TITAN_HEALTH_KEY, 4.0, Operation.ADD_NUMBER);
        addModifier(p, Attribute.KNOCKBACK_RESISTANCE, TITAN_KB_KEY, 0.4, Operation.ADD_NUMBER);
        AttributeInstance maxAttr = p.getAttribute(Attribute.MAX_HEALTH);
        double maxHealth = maxAttr != null ? maxAttr.getValue() : 20.0;
        if (!p.isDead()) p.setHealth(Math.min(maxHealth, p.getHealth() + 4.0));
        titanUntil.put(p.getUniqueId(), tick + 200);
        world.playSound(p.getLocation(), Sound.ENTITY_IRON_GOLEM_REPAIR, 1f, 1f);
        return true;
    }

    private boolean chameleon(Player p) {
        chameleonUntil.put(p.getUniqueId(), tick + 160);
        p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 160, 0, false, false));
        world.playSound(p.getLocation(), Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 0.7f, 1f);
        return true;
    }

    private boolean vampireFang(Player p) {
        vampireBuffs.put(p.getUniqueId(), new VampireBuff(tick + 300));
        world.playSound(p.getLocation(), Sound.ENTITY_PHANTOM_BITE, 1f, 1f);
        return true;
    }

    private boolean adrenaline(Player p) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 160, 1));
        p.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 160, 1));
        adrenalineCrashAt.put(p.getUniqueId(), tick + 160);
        world.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
        return true;
    }

    private boolean stoneSkin(Player p) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 120, 1));
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 120, 1));
        addModifier(p, Attribute.KNOCKBACK_RESISTANCE, STONE_KB_KEY, 0.9, Operation.ADD_NUMBER);
        addModifier(p, Attribute.JUMP_STRENGTH, STONE_JUMP_KEY, -1.0, Operation.MULTIPLY_SCALAR_1);
        stoneUntil.put(p.getUniqueId(), tick + 120);
        world.playSound(p.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.8f, 0.9f);
        return true;
    }

    private boolean radar(Player p) {
        radarUntil.put(p.getUniqueId(), tick + 200);
        return true;
    }

    private boolean spinCurse(Player p) {
        Player target = perks.rayTarget(p, 28);
        if (target == null) {
            PillarsPerks.message(p, "opponent_target");
            return false;
        }
        perks.rotateYaw(target, 180f);
        world.playSound(target.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
        return true;
    }

    private boolean heavyCurse(Player p) {
        Player target = perks.rayTarget(p, 28);
        if (target == null) {
            PillarsPerks.message(p, "opponent_target");
            return false;
        }
        addModifier(target, Attribute.GRAVITY, HEAVY_KEY, 1.0, Operation.MULTIPLY_SCALAR_1);
        heavyUntil.put(target.getUniqueId(), tick + 120);
        world.playSound(target.getLocation(), Sound.BLOCK_ANVIL_PLACE, 1f, 0.8f);
        return true;
    }

    private boolean mimicChest(Player p, PlayerInteractEvent e) {
        if (e.getClickedBlock() == null) return false;
        mimics.removeIf(m -> tick >= m.until() || m.block().getType() != Material.CHEST);
        long activeCount = mimics.stream().filter(m -> m.owner().equals(p.getUniqueId())).count();
        if (activeCount >= 2) {
            PillarsPerks.message(p, "trap_limit");
            return false;
        }
        Block b = e.getClickedBlock().getRelative(e.getBlockFace());
        if (!terrain.put(b, Material.CHEST, tick + 1200, false)) {
            PillarsPerks.message(p, "structure_space");
            return false;
        }
        mimics.add(new Mimic(p.getUniqueId(), b, tick + 1200));
        return true;
    }

    private void pingRadar(Player p) {
        Player nearest = null;
        double bestSq = Double.MAX_VALUE;
        for (Player other : players.get()) {
            if (other.equals(p) || !perks.active(other) || !other.getWorld().equals(world))
                continue;
            double dSq = p.getLocation().distanceSquared(other.getLocation());
            if (dSq < bestSq) {
                bestSq = dSq;
                nearest = other;
            }
        }
        if (nearest == null) {
            PillarsPerks.message(p, "radar_none");
            return;
        }
        int dist = (int) Math.round(Math.sqrt(bestSq));
        String dir = compassDirection(p.getLocation(), nearest.getLocation());
        PillarsPerks.message(p, "radar_ping", dist, dir);
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.35f, 1.2f);
        nearest.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 15, 0, false, false));
    }

    private static String compassDirection(Location from, Location to) {
        double angle = Math.toDegrees(Math.atan2(to.getX() - from.getX(), from.getZ() - to.getZ()));
        return COMPASS[(int) Math.round(angle / 45.0) & 7];
    }

    private void cancelChameleon(Player p) {
        if (chameleonUntil.remove(p.getUniqueId()) != null)
            p.removePotionEffect(PotionEffectType.INVISIBILITY);
    }

    private static void addModifier(
            Player p, Attribute attribute, NamespacedKey key, double amount, Operation op) {
        AttributeInstance attr = p.getAttribute(attribute);
        if (attr == null) return;
        if (attr.getModifier(key) != null) attr.removeModifier(key);
        attr.addTransientModifier(new AttributeModifier(key, amount, op));
    }

    private static void removeModifier(Player p, Attribute attribute, NamespacedKey key) {
        AttributeInstance attr = p.getAttribute(attribute);
        if (attr != null && attr.getModifier(key) != null) attr.removeModifier(key);
    }

    private void expireModifiers(Map<UUID, Long> map, long now, Consumer<Player> clear) {
        var it = map.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (now < entry.getValue()) continue;
            Player p = Bukkit.getPlayer(entry.getKey());
            if (p != null) clear.accept(p);
            it.remove();
        }
    }

    private void clearAllModifiers(Map<UUID, Long> map, Consumer<Player> clear) {
        for (UUID id : map.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) clear.accept(p);
        }
        map.clear();
    }

    private void clearShrink(Player p) {
        removeModifier(p, Attribute.SCALE, SHRINK_KEY);
    }

    private void clearTitan(Player p) {
        removeModifier(p, Attribute.SCALE, TITAN_SCALE_KEY);
        removeModifier(p, Attribute.ENTITY_INTERACTION_RANGE, TITAN_RANGE_KEY);
        removeModifier(p, Attribute.MAX_HEALTH, TITAN_HEALTH_KEY);
        removeModifier(p, Attribute.KNOCKBACK_RESISTANCE, TITAN_KB_KEY);
        AttributeInstance maxAttr = p.getAttribute(Attribute.MAX_HEALTH);
        if (maxAttr != null && !p.isDead()) {
            double maxHealth = maxAttr.getValue();
            if (p.getHealth() > maxHealth) p.setHealth(maxHealth);
        }
    }

    private void clearStone(Player p) {
        removeModifier(p, Attribute.KNOCKBACK_RESISTANCE, STONE_KB_KEY);
        removeModifier(p, Attribute.JUMP_STRENGTH, STONE_JUMP_KEY);
    }

    private void clearHeavy(Player p) {
        removeModifier(p, Attribute.GRAVITY, HEAVY_KEY);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamageByEntity(EntityDamageByEntityEvent e) {
        if (closed || !e.getEntity().getWorld().equals(world)) return;
        Player owner = perks.attacker(e.getDamager());
        if (owner == null) return;
        cancelChameleon(owner);
        if (perks.paused()) return;
        VampireBuff buff = vampireBuffs.get(owner.getUniqueId());
        if (buff != null
                && tick < buff.until
                && perks.active(owner)
                && e.getEntity() instanceof Player victim
                && !victim.equals(owner)
                && e.getFinalDamage() > 0) {
            double heal = Math.min(8.0 - buff.healed, e.getFinalDamage() * 0.4);
            if (heal > 0 && !owner.isDead()) {
                AttributeInstance maxAttr = owner.getAttribute(Attribute.MAX_HEALTH);
                double maxHealth = maxAttr != null ? maxAttr.getValue() : 20.0;
                owner.setHealth(Math.min(maxHealth, owner.getHealth() + heal));
                buff.healed += heal;
                world.spawnParticle(
                        Particle.HEART, owner.getLocation().add(0, 1.2, 0), 5, 0.3, 0.3, 0.3, 0);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (closed || !e.getEntity().getWorld().equals(world)) return;
        if (e.getEntity() instanceof Player p) cancelChameleon(p);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent e) {
        if (!closed && e.getBlock().getWorld().equals(world)) cancelChameleon(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent e) {
        if (!closed && e.getBlock().getWorld().equals(world)) cancelChameleon(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent e) {
        if (!closed
                && e.getEntity().getWorld().equals(world)
                && e.getEntity().getShooter() instanceof Player p) cancelChameleon(p);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent e) {
        if (closed || perks.paused() || !e.getAction().isRightClick()) return;
        Block b = e.getClickedBlock();
        if (b == null || !b.getWorld().equals(world)) return;
        Player victim = e.getPlayer();
        if (!perks.active(victim)) return;
        for (var it = mimics.iterator(); it.hasNext(); ) {
            Mimic m = it.next();
            if (tick >= m.until()) {
                it.remove();
                continue;
            }
            if (!m.block().equals(b)) continue;
            if (m.owner().equals(victim.getUniqueId())) return;
            e.setCancelled(true);
            it.remove();
            terrain.changed(b);
            b.setType(Material.AIR, false);
            if (!perks.invulnerable(victim)) {
                Player owner = Bukkit.getPlayer(m.owner());
                if (owner != null) victim.damage(5.0, owner);
                else victim.damage(5.0);
            }
            victim.setVelocity(new Vector(0, 0.75, 0));
            Location at = b.getLocation().add(0.5, 0.5, 0.5);
            world.spawnParticle(Particle.EXPLOSION, at, 2, 0.2, 0.2, 0.2, 0);
            world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1f);
            PillarsPerks.message(victim, "mimic_boom");
            return;
        }
    }
}
