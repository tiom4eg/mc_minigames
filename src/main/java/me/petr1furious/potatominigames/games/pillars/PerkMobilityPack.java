package me.petr1furious.potatominigames.games.pillars;

import me.petr1furious.potatominigames.i18n.I18n;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

final class PerkMobilityPack implements Listener, AutoCloseable {
    private record BeaconPoint(UUID owner, Block block, long until, boolean broken) {}

    private record PendingPortal(Location at, long until) {}

    private record PortalPair(Location a, Location b, long until) {}

    private record OrbitalStrike(UUID owner, Location at, long when) {}

    private static final NamespacedKey VAULT_STEP_KEY =
            new NamespacedKey("potatominigames", "perk_vault_step");
    private static final double[] EXPLOSION_OFFSETS = {6.0, 2.0, -2.0};

    private final PillarsPerks perks;
    private final Plugin plugin;
    private final World world;
    private final Supplier<List<Player>> players;
    private final PerkTerrain terrain;

    private final Map<UUID, Long> dashReady = new HashMap<>();
    private final Map<UUID, Long> parachutes = new HashMap<>();
    private final Map<String, BeaconPoint> beacons = new HashMap<>();
    private final Set<UUID> vaultWearers = new HashSet<>();
    private final Map<UUID, PendingPortal> pendingPortals = new HashMap<>();
    private final List<PortalPair> portals = new ArrayList<>();
    private final Map<UUID, Long> portalCooldown = new HashMap<>();
    private final List<OrbitalStrike> strikes = new ArrayList<>();

    private long tick;
    private boolean closed;

    PerkMobilityPack(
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
            case DASH -> useDash(p);
            case PARACHUTE -> useParachute(p);
            case BEACON_TP -> useBeacon(p, e);
            case ROPE -> useRope(p, e);
            case PORTAL_GUN -> usePortalGun(p);
            case ORBITAL_BEAM -> useOrbitalBeam(p);
            default -> false;
        };
    }

    void tick(long now) {
        if (closed) return;
        this.tick = now;
        tickParachutes(now);
        tickVaultBoots(now);
        tickPortals(now);
        tickOrbitalStrikes(now);
    }

    void playerGone(Player p) {
        UUID id = p.getUniqueId();
        dashReady.remove(id);
        if (parachutes.remove(id) != null) {
            p.removePotionEffect(PotionEffectType.SLOW_FALLING);
        }
        beacons.values().removeIf(b -> b.owner().equals(id));
        removeStepModifier(p);
        vaultWearers.remove(id);
        pendingPortals.remove(id);
        portalCooldown.remove(id);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        HandlerList.unregisterAll(this);
        for (UUID id : parachutes.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.removePotionEffect(PotionEffectType.SLOW_FALLING);
        }
        parachutes.clear();
        for (UUID id : vaultWearers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) removeStepModifier(p);
        }
        for (Player p : players.get()) {
            removeStepModifier(p);
        }
        vaultWearers.clear();
        dashReady.clear();
        beacons.clear();
        pendingPortals.clear();
        portals.clear();
        portalCooldown.clear();
        strikes.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent e) {
        if (closed) return;
        if (e.getEntity() instanceof FishHook hook
                && hook.getShooter() instanceof Player p
                && p.getWorld().equals(world)
                && perks.active(p)
                && PerkItems.type(p.getInventory().getItemInMainHand()) == PerkType.GRAPPLE) {
            perks.track(hook, p, 200);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (closed) return;
        Player p = e.getPlayer();
        if (!p.getWorld().equals(world)) return;
        ItemStack rod = p.getInventory().getItemInMainHand();
        if (PerkItems.type(rod) != PerkType.GRAPPLE) return;
        if (!perks.active(p)) {
            e.setCancelled(true);
            e.getHook().remove();
            return;
        }
        if (e.getState() == PlayerFishEvent.State.CAUGHT_FISH) {
            e.setCancelled(true);
            return;
        }
        if (e.getState() != PlayerFishEvent.State.IN_GROUND
                && e.getState() != PlayerFishEvent.State.REEL_IN) {
            return;
        }
        if (PerkItems.charges(rod) <= 0) return;
        FishHook hook = e.getHook();
        if (!hook.getWorld().equals(world) || !anchored(hook)) return;
        Vector delta = hook.getLocation().toVector().subtract(p.getLocation().toVector());
        double dist = delta.length();
        if (dist > 26) return;
        double rawY = delta.getY();
        Vector dir = dist < 1e-4 ? new Vector(0, 0, 0) : delta.normalize();
        Vector pull =
                dir.multiply(Math.min(1.6, 0.7 + dist * 0.06))
                        .setY(Math.max(0.45, Math.min(1.1, rawY * 0.14 + 0.45)));
        p.setVelocity(pull);
        perks.protectFall(p, 80);
        p.setFallDistance(0);
        world.playSound(p.getLocation(), Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 1.0f, 1.0f);
        e.setCancelled(true);
        hook.remove();
        perks.consumeHand(p, PerkItems.string(rod, PerkItems.SERIAL));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (closed) return;
        if (e.getEntity() instanceof Player p && parachutes.remove(p.getUniqueId()) != null) {
            p.removePotionEffect(PotionEffectType.SLOW_FALLING);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent e) {
        if (closed) return;
        Block broken = e.getBlock();
        if (!broken.getWorld().equals(world)) return;
        for (var entry : beacons.entrySet()) {
            BeaconPoint bp = entry.getValue();
            if (!bp.broken() && bp.block().equals(broken)) {
                entry.setValue(new BeaconPoint(bp.owner(), bp.block(), bp.until(), true));
                Player owner = Bukkit.getPlayer(bp.owner());
                if (owner != null && perks.alive(owner)) {
                    PillarsPerks.message(owner, "beacon_broken");
                }
            }
        }
    }

    private boolean anchored(FishHook hook) {
        if (hook.isOnGround()) return true;
        Location loc = hook.getLocation();
        int minX = (int) Math.floor(loc.getX() - 1.5);
        int maxX = (int) Math.floor(loc.getX() + 1.5);
        int minY = (int) Math.floor(loc.getY() - 1.5);
        int maxY = (int) Math.floor(loc.getY() + 1.5);
        int minZ = (int) Math.floor(loc.getZ() - 1.5);
        int maxZ = (int) Math.floor(loc.getZ() + 1.5);
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                if (y < world.getMinHeight() || y >= world.getMaxHeight()) continue;
                for (int z = minZ; z <= maxZ; z++) {
                    if (world.getBlockAt(x, y, z).isPassable()) continue;
                    double dx = Math.max(0, Math.max(x - loc.getX(), loc.getX() - (x + 1)));
                    double dy = Math.max(0, Math.max(y - loc.getY(), loc.getY() - (y + 1)));
                    double dz = Math.max(0, Math.max(z - loc.getZ(), loc.getZ() - (z + 1)));
                    if (dx * dx + dy * dy + dz * dz <= 2.25) return true;
                }
            }
        }
        return false;
    }

    private static Vector horizontalLook(Player p) {
        Vector dir = p.getEyeLocation().getDirection().setY(0);
        if (dir.lengthSquared() < 1e-6) {
            double yaw = Math.toRadians(p.getLocation().getYaw());
            dir = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        }
        return dir.normalize();
    }

    private boolean useDash(Player p) {
        long ready = dashReady.getOrDefault(p.getUniqueId(), 0L);
        if (tick < ready) {
            PillarsPerks.message(p, "perk_cooldown", (ready - tick + 19) / 20);
            return false;
        }
        dashReady.put(p.getUniqueId(), tick + 60);
        Vector vel = horizontalLook(p).multiply(1.45).setY(0.25);
        p.setVelocity(vel);
        p.setFallDistance(0);
        perks.protectFall(p, 40);
        world.spawnParticle(
                Particle.CLOUD, p.getLocation().add(0, 0.5, 0), 16, 0.35, 0.25, 0.35, 0.05);
        world.playSound(p.getLocation(), Sound.ENTITY_BREEZE_JUMP, 1.0f, 1.1f);
        return true;
    }

    private boolean useParachute(Player p) {
        parachutes.put(p.getUniqueId(), tick + 200);
        p.addPotionEffect(
                new PotionEffect(PotionEffectType.SLOW_FALLING, 200, 0, false, true, true));
        return true;
    }

    private void tickParachutes(long now) {
        for (Iterator<Map.Entry<UUID, Long>> it = parachutes.entrySet().iterator();
                it.hasNext(); ) {
            var entry = it.next();
            Player p = Bukkit.getPlayer(entry.getKey());
            if (now >= entry.getValue() || p == null || !perks.active(p) || p.isOnGround()) {
                it.remove();
                if (p != null) p.removePotionEffect(PotionEffectType.SLOW_FALLING);
                continue;
            }
            Vector vel = p.getVelocity();
            Vector steer = horizontalLook(p).multiply(0.35);
            double vy = Math.max(-0.15, vel.getY());
            p.setVelocity(
                    new Vector(
                            vel.getX() * 0.7 + steer.getX() * 0.3,
                            vy,
                            vel.getZ() * 0.7 + steer.getZ() * 0.3));
            if (now % 4 == 0) {
                world.spawnParticle(
                        Particle.CLOUD, p.getLocation().add(0, 2.1, 0), 4, 0.35, 0.05, 0.35, 0.01);
            }
        }
    }

    private boolean useBeacon(Player p, PlayerInteractEvent e) {
        String serial = PerkItems.string(e.getItem(), PerkItems.SERIAL);
        if (serial == null) return false;
        BeaconPoint entry = beacons.get(serial);
        if (entry == null) {
            Block target =
                    e.getClickedBlock() != null
                            ? e.getClickedBlock().getRelative(e.getBlockFace())
                            : p.getLocation().getBlock();
            if (!terrain.put(target, Material.BEACON, tick + 500, false)) {
                PillarsPerks.message(p, "structure_space");
                return false;
            }
            beacons.put(serial, new BeaconPoint(p.getUniqueId(), target, tick + 500, false));
            PillarsPerks.message(p, "beacon_set");
            world.playSound(
                    target.getLocation().add(0.5, 0.5, 0.5),
                    Sound.BLOCK_BEACON_ACTIVATE,
                    1.0f,
                    1.0f);
            return false;
        }
        if (tick < entry.until() - 490) return false;
        beacons.remove(serial);
        if (entry.broken() || tick >= entry.until() || entry.block().getType() != Material.BEACON) {
            PillarsPerks.message(p, "beacon_broken");
            return true;
        }
        Location playerLoc = p.getLocation();
        Location dest = entry.block().getLocation().add(0.5, 1, 0.5);
        dest.setYaw(playerLoc.getYaw());
        dest.setPitch(playerLoc.getPitch());
        entry.block().setType(Material.AIR, false);
        terrain.changed(entry.block());
        Location target = dest;
        if (!perks.fits(target)) {
            target = entry.block().getLocation().add(0.5, 0, 0.5);
            target.setYaw(playerLoc.getYaw());
            target.setPitch(playerLoc.getPitch());
        }
        if (!perks.fits(target)) {
            PillarsPerks.message(p, "structure_space");
            return false;
        }
        perks.teleport(p, target);
        world.playSound(target, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.0f);
        return true;
    }

    private boolean useRope(Player p, PlayerInteractEvent e) {
        if (e.getClickedBlock() == null) {
            PillarsPerks.message(p, "structure_space");
            return false;
        }
        Block start = e.getClickedBlock().getRelative(e.getBlockFace());
        List<Block> placed = new ArrayList<>(16);
        for (int i = 0; i < 16; i++) {
            Block b = start.getRelative(0, -i, 0);
            if (!terrain.inside(b) || !PerkTerrain.air(b) || b.getY() < perks.deathHeight() - 4) {
                break;
            }
            placed.add(b);
        }
        if (placed.isEmpty()) {
            PillarsPerks.message(p, "structure_space");
            return false;
        }
        for (int i = 0; i < placed.size(); i++) {
            Block b = placed.get(i);
            Material mat =
                    (i == placed.size() - 1)
                            ? Material.WEEPING_VINES
                            : Material.WEEPING_VINES_PLANT;
            b.setType(mat, false);
            terrain.changed(b);
        }
        world.playSound(
                start.getLocation().add(0.5, 0.5, 0.5),
                Sound.BLOCK_WEEPING_VINES_PLACE,
                1.0f,
                1.0f);
        return true;
    }

    private void tickVaultBoots(long now) {
        Set<UUID> activeWearers = new HashSet<>();
        String prefix = perks.matchId() + ":";
        for (Player p : players.get()) {
            if (!perks.active(p)) continue;
            ItemStack boots = p.getInventory().getBoots();
            if (PerkItems.type(boots) != PerkType.VAULT_BOOTS || PerkItems.charges(boots) <= 0) {
                continue;
            }
            if (PerkItems.number(boots, PerkItems.STARTED, 0) == 0) {
                boots = boots.clone();
                PerkItems.setNumber(boots, PerkItems.STARTED, 1);
                PerkItems.tag(boots, PerkItems.EXPIRES, prefix + (now + 300));
                PerkItems.charges(boots, 1);
                p.getInventory().setBoots(I18n.item(boots, p));
            }
            String until = PerkItems.string(boots, PerkItems.EXPIRES);
            long deadline = -1;
            if (until != null && until.startsWith(prefix)) {
                try {
                    deadline = Long.parseLong(until.substring(prefix.length()));
                } catch (NumberFormatException ignored) {
                }
            }
            if (now >= deadline) {
                removeStepModifier(p);
                boots = boots.clone();
                PerkItems.charges(boots, 0);
                p.getInventory().setBoots(I18n.item(boots, p));
                continue;
            }
            applyStepModifier(p);
            activeWearers.add(p.getUniqueId());
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 30, 0, false, true, true));
        }
        for (UUID id : List.copyOf(vaultWearers)) {
            if (!activeWearers.contains(id)) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) removeStepModifier(p);
                vaultWearers.remove(id);
            }
        }
        vaultWearers.addAll(activeWearers);
    }

    private static void applyStepModifier(Player p) {
        AttributeInstance attr = p.getAttribute(Attribute.STEP_HEIGHT);
        if (attr == null || attr.getModifier(VAULT_STEP_KEY) != null) return;
        attr.addTransientModifier(
                new AttributeModifier(VAULT_STEP_KEY, 1.5, AttributeModifier.Operation.ADD_NUMBER));
    }

    private static void removeStepModifier(Player p) {
        AttributeInstance attr = p.getAttribute(Attribute.STEP_HEIGHT);
        if (attr != null) attr.removeModifier(VAULT_STEP_KEY);
    }

    private boolean usePortalGun(Player p) {
        RayTraceResult hit = p.rayTraceBlocks(24, FluidCollisionMode.NEVER);
        if (hit == null || hit.getHitBlock() == null || hit.getHitBlockFace() == null) {
            PillarsPerks.message(p, "expansion_target");
            return false;
        }
        Location spot =
                hit.getHitBlock().getRelative(hit.getHitBlockFace()).getLocation().add(0.5, 0, 0.5);
        if (!perks.fits(spot)) {
            PillarsPerks.message(p, "structure_space");
            return false;
        }
        PendingPortal first = pendingPortals.get(p.getUniqueId());
        if (first == null || tick >= first.until()) {
            pendingPortals.put(p.getUniqueId(), new PendingPortal(spot, tick + 400));
            PillarsPerks.message(p, "portal_first");
            world.playSound(spot, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.2f);
            return true;
        }
        pendingPortals.remove(p.getUniqueId());
        if (portals.size() >= 6) portals.removeFirst();
        portals.add(new PortalPair(first.at(), spot, tick + 400));
        PillarsPerks.message(p, "portal_linked");
        world.playSound(spot, Sound.BLOCK_END_PORTAL_SPAWN, 0.8f, 1.3f);
        return true;
    }

    private void tickPortals(long now) {
        pendingPortals.values().removeIf(pp -> now >= pp.until());
        portals.removeIf(pair -> now >= pair.until());
        portalCooldown.values().removeIf(until -> now >= until);

        if (now % 4 == 0) {
            var aqua = new Particle.DustOptions(Color.AQUA, 1.4f);
            var orange = new Particle.DustOptions(Color.ORANGE, 1.4f);
            for (PendingPortal pp : pendingPortals.values()) {
                world.spawnParticle(
                        Particle.DUST, pp.at().clone().add(0, 0.9, 0), 4, 0.2, 0.4, 0.2, aqua);
            }
            for (PortalPair pair : portals) {
                world.spawnParticle(
                        Particle.DUST, pair.a().clone().add(0, 0.9, 0), 6, 0.25, 0.45, 0.25, aqua);
                world.spawnParticle(
                        Particle.DUST,
                        pair.b().clone().add(0, 0.9, 0),
                        6,
                        0.25,
                        0.45,
                        0.25,
                        orange);
            }
        }
        if (portals.isEmpty()) return;
        for (Player target : players.get()) {
            if (!perks.active(target)) continue;
            if (now < portalCooldown.getOrDefault(target.getUniqueId(), 0L)) continue;
            Location loc = target.getLocation();
            if (!loc.getWorld().equals(world)) continue;
            for (PortalPair pair : portals) {
                Location exit = null;
                if (loc.distanceSquared(pair.a()) <= 1.21) {
                    exit = pair.b();
                } else if (loc.distanceSquared(pair.b()) <= 1.21) {
                    exit = pair.a();
                }
                if (exit == null) continue;
                Location dest = exit.clone();
                dest.setYaw(loc.getYaw());
                dest.setPitch(loc.getPitch());
                if (!perks.fits(dest)) continue;
                perks.teleport(target, dest);
                portalCooldown.put(target.getUniqueId(), now + 30);
                world.playSound(dest, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.2f);
                break;
            }
        }
    }

    private boolean useOrbitalBeam(Player p) {
        RayTraceResult hit = p.rayTraceBlocks(64, FluidCollisionMode.NEVER);
        if (hit == null || hit.getHitBlock() == null) {
            PillarsPerks.message(p, "expansion_target");
            return false;
        }
        Location at = hit.getHitBlock().getLocation().add(0.5, 0, 0.5);
        strikes.add(new OrbitalStrike(p.getUniqueId(), at, tick + 60));
        world.playSound(at, Sound.BLOCK_BEACON_POWER_SELECT, 1.5f, 1.0f);
        return true;
    }

    private void tickOrbitalStrikes(long now) {
        for (Iterator<OrbitalStrike> it = strikes.iterator(); it.hasNext(); ) {
            OrbitalStrike strike = it.next();
            if (now < strike.when()) {
                if (now % 3 == 0) {
                    for (double dy = 0; dy <= 32; dy += 1.5) {
                        Location pt = strike.at().clone().add(0, dy, 0);
                        world.spawnParticle(Particle.END_ROD, pt, 2, 0.15, 0.1, 0.15, 0.01);
                        world.spawnParticle(Particle.FLAME, pt, 1, 0.15, 0.1, 0.15, 0.01);
                    }
                }
                if (now % 10 == 0) {
                    float progress = 1.0f - Math.clamp((strike.when() - now) / 60.0f, 0.0f, 1.0f);
                    world.playSound(
                            strike.at(),
                            Sound.BLOCK_NOTE_BLOCK_PLING,
                            1.5f,
                            0.7f + progress * 1.2f);
                }
                continue;
            }
            it.remove();
            Player owner = Bukkit.getPlayer(strike.owner());
            boolean ownerAlive = owner != null && perks.alive(owner);
            for (double dy : EXPLOSION_OFFSETS) {
                Location loc = strike.at().clone().add(0, dy, 0);
                if (ownerAlive) world.createExplosion(owner, loc, 3.0f, true, true);
                else world.createExplosion(loc, 3.0f, true, true);
            }
            world.strikeLightningEffect(strike.at());
        }
    }
}
