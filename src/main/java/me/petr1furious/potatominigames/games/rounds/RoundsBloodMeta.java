package me.petr1furious.potatominigames.games.rounds;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Runtime card handler for Blood/Risk ({@code BLD_*}) and Meta/Balatro Joker ({@code META_*})
 * cards, plus cross-cutting stance/mobility hooks for ROUNDS.
 */
final class RoundsBloodMeta {
    private static final int MAX_ROULETTE_HELD = 2;
    private static final long MIRROR_INTERVAL_MS = 12_000L;
    private static final long ROULETTE_INTERVAL_MS = 14_000L;
    private static final long PACIFIST_THRESHOLD_MS = 12_000L;

    private static final Material[] ROULETTE_POOL = {
        Material.WIND_CHARGE,
        Material.ENDER_PEARL,
        Material.COBWEB,
        Material.SPLASH_POTION,
        Material.FIRE_CHARGE
    };

    private final RoundsCombatContext ctx;
    private final NamespacedKey rouletteKey;
    private Consumer<UUID> onMartyrKill;

    private final Set<UUID> plagiarismFallback = new HashSet<>();
    private final Set<UUID> pacifistTriggered = new HashSet<>();
    private final List<BukkitTask> martyrTasks = new ArrayList<>();
    private long nextMirrorAtMs = MIRROR_INTERVAL_MS;
    private long nextRouletteAtMs = ROULETTE_INTERVAL_MS;

    RoundsBloodMeta(RoundsCombatContext ctx) {
        this(ctx, null);
    }

    RoundsBloodMeta(RoundsCombatContext ctx, Consumer<UUID> onMartyrKill) {
        this.ctx = Objects.requireNonNull(ctx, "ctx");
        this.rouletteKey = new NamespacedKey(ctx.plugin(), "rounds_roulette");
        this.onMartyrKill = onMartyrKill;
    }

    void setOnMartyrKill(Consumer<UUID> onMartyrKill) {
        this.onMartyrKill = onMartyrKill;
    }

    boolean hasPlagiarismFallback(UUID id) {
        return id != null && plagiarismFallback.contains(id);
    }

    boolean isRouletteItem(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) return false;
        ItemMeta meta = stack.getItemMeta();
        return meta != null
                && meta.getPersistentDataContainer().has(rouletteKey, PersistentDataType.BYTE);
    }

    void clearRound() {
        plagiarismFallback.clear();
        pacifistTriggered.clear();
        for (BukkitTask task : martyrTasks) {
            if (task != null) task.cancel();
        }
        martyrTasks.clear();
        nextMirrorAtMs = MIRROR_INTERVAL_MS;
        nextRouletteAtMs = ROULETTE_INTERVAL_MS;
    }

    void onRoundStart(List<Player> fighters) {
        if (fighters == null || fighters.isEmpty()) return;

        for (Player p : fighters) {
            if (p == null) continue;
            UUID id = p.getUniqueId();
            RoundsFighterState state = ctx.state(id);
            RoundsDraftEngine.PlayerDeck deck = ctx.deck(id);
            if (state == null || deck == null) continue;

            if (deck.has(RoundsCard.META_PLAGIARISM)) {
                applyPlagiarism(p, state, deck);
            }

            if (deck.has(RoundsCard.META_MIRROR_CARD)) {
                rollMirrorCard(p, state, deck, false);
            }
        }

        // Apply Blood Pact starting HP after any round-start max-HP modifiers (e.g. Plagiarism).
        for (Player p : fighters) {
            if (p == null) continue;
            UUID id = p.getUniqueId();
            if (ctx.hasCard(id, RoundsCard.BLD_BLOOD_PACT)) {
                double maxHp = maxHealth(p);
                double startHp = Math.min(maxHp, Math.max(6.0, maxHp * 0.65));
                p.setHealth(startHp);
            }
        }
    }

    void tickSecond(long nowMs, long roundElapsedMs) {
        List<Player> fighters = ctx.aliveFighters();
        if (fighters.isEmpty()) return;

        if (roundElapsedMs >= nextMirrorAtMs) {
            while (roundElapsedMs >= nextMirrorAtMs) {
                nextMirrorAtMs += MIRROR_INTERVAL_MS;
            }
            for (Player p : fighters) {
                UUID id = p.getUniqueId();
                RoundsFighterState state = ctx.state(id);
                RoundsDraftEngine.PlayerDeck deck = ctx.deck(id);
                if (state != null && deck != null && deck.has(RoundsCard.META_MIRROR_CARD)) {
                    rollMirrorCard(p, state, deck, true);
                }
            }
        }

        if (roundElapsedMs >= nextRouletteAtMs) {
            while (roundElapsedMs >= nextRouletteAtMs) {
                nextRouletteAtMs += ROULETTE_INTERVAL_MS;
            }
            for (Player p : fighters) {
                if (ctx.hasCard(p.getUniqueId(), RoundsCard.META_SLOP_ROULETTE)) {
                    grantRouletteItem(p);
                }
            }
        }

        if (roundElapsedMs >= PACIFIST_THRESHOLD_MS) {
            for (Player p : fighters) {
                UUID id = p.getUniqueId();
                if (!ctx.hasCard(id, RoundsCard.META_PACIFIST_CURSE)) continue;
                if (pacifistTriggered.add(id)) {
                    ctx.grantAbsorption(p, 2.0, 200);
                }
                p.addPotionEffect(
                        new PotionEffect(PotionEffectType.SPEED, 45, 0, true, false, true));
            }
        }

        showExecutionerCues(fighters, nowMs);
    }

    void onAttackModifiers(RoundsCombatContext.HitCalculation hit) {
        if (hit == null || hit.attacker == null || hit.victim == null) return;
        UUID attackerId = hit.attacker.getUniqueId();
        UUID victimId = hit.victim.getUniqueId();
        RoundsFighterState state = ctx.state(attackerId);
        if (state == null) return;
        RoundsDraftEngine.PlayerDeck deck = ctx.deck(attackerId);
        long nowMs = ctx.nowMs();
        long roundElapsedMs = ctx.roundElapsedMs();

        int adrenalineStacks = ctx.effectiveStacks(attackerId, RoundsCard.BLD_ADRENALINE);
        if (adrenalineStacks > 0) {
            double attackerMaxHp = maxHealth(hit.attacker);
            double missingHearts = Math.max(0.0, (attackerMaxHp - hit.attacker.getHealth()) / 2.0);
            double perHeart = adrenalineStacks == 1 ? 0.06 : 0.09;
            double cap = adrenalineStacks == 1 ? 0.40 : 0.50;
            hit.multiplier += Math.min(cap, missingHearts * perHeart);
        }

        if (ctx.hasCard(attackerId, RoundsCard.BLD_REVENGE)
                && nowMs - state.lastDamagedMs <= 2_500L
                && state.lastDamageTaken > 0.0
                && state.isReady(RoundsCard.BLD_REVENGE, nowMs)) {
            hit.flatBonus += Math.min(5.0, state.lastDamageTaken * 0.40);
            ctx.grantHeal(hit.attacker, 2.0);
            state.lastDamageTaken = 0.0;
            state.setCooldown(
                    RoundsCard.BLD_REVENGE, nowMs, 3_500L, ctx.playerCdr(attackerId), false);
            ctx.onConditionalProc(hit.attacker, RoundsCard.BLD_REVENGE);
        }

        if (ctx.hasCard(attackerId, RoundsCard.BLD_VAMP_FEAST)
                && hit.melee
                && state.vampFeastStacks > 0) {
            hit.flatBonus += state.vampFeastStacks * 1.5;
        }

        if (ctx.hasCard(attackerId, RoundsCard.BLD_BLOOD_PACT)) {
            hit.multiplier += 0.22;
        }

        if (ctx.hasCard(attackerId, RoundsCard.BLD_GLASS_CANNON)) {
            hit.multiplier += 0.35;
        }

        double victimMaxHp = maxHealth(hit.victim);
        if (ctx.hasCard(attackerId, RoundsCard.BLD_EXECUTIONER)
                && victimMaxHp > 0.0
                && (hit.victim.getHealth() / victimMaxHp) < 0.40) {
            hit.multiplier += 0.25;
            ctx.onConditionalProc(hit.attacker, RoundsCard.BLD_EXECUTIONER);
        }

        if (ctx.hasCard(attackerId, RoundsCard.META_RESONANCE) && state.resonanceStacks > 0) {
            hit.multiplier += Math.min(6, state.resonanceStacks) * 0.07;
        }

        if (ctx.hasCard(attackerId, RoundsCard.META_CURSE_COLLECTOR) && deck != null) {
            hit.multiplier += deck.cursedCount() * 0.14;
        }

        int giantStacks = ctx.effectiveStacks(attackerId, RoundsCard.META_GIANT_SLAYER);
        if (giantStacks > 0) {
            double attackerMaxHp = maxHealth(hit.attacker);
            double attackerHpPct =
                    attackerMaxHp > 0.0 ? hit.attacker.getHealth() / attackerMaxHp : 1.0;
            double victimHpPct = victimMaxHp > 0.0 ? hit.victim.getHealth() / victimMaxHp : 1.0;
            UUID bountyLeader = ctx.standings() != null ? ctx.standings().bountyLeader() : null;
            boolean isLeader = victimId.equals(bountyLeader);
            if (isLeader || victimHpPct > attackerHpPct + 0.15 || victimMaxHp > attackerMaxHp) {
                hit.multiplier += (giantStacks == 1 ? 0.25 : 0.38);
                ctx.onConditionalProc(hit.attacker, RoundsCard.META_GIANT_SLAYER);
            }
        }

        if (ctx.hasCard(attackerId, RoundsCard.META_SYNERGY_SPARK)
                && state.sparkArmed
                && nowMs <= state.sparkUntilMs
                && state.isReady(RoundsCard.META_SYNERGY_SPARK, nowMs)) {
            state.sparkArmed = false;
            hit.flatBonus += 2.5;
            applyRandomSparkStatus(hit.victim);
            state.setCooldown(
                    RoundsCard.META_SYNERGY_SPARK, nowMs, 3_500L, ctx.playerCdr(attackerId), false);
            ctx.onConditionalProc(hit.attacker, RoundsCard.META_SYNERGY_SPARK);
        }

        if (ctx.hasCard(attackerId, RoundsCard.META_PACIFIST_CURSE)) {
            if (roundElapsedMs < PACIFIST_THRESHOLD_MS) {
                hit.multiplier -= 0.50;
            } else {
                hit.multiplier += 0.25;
            }
        }

        if (ctx.hasCard(attackerId, RoundsCard.META_PACK_RAT) && deck != null) {
            hit.multiplier += Math.min(3, deck.weaponCount()) * 0.10;
        }

        if (plagiarismFallback.contains(attackerId)) {
            hit.multiplier += 0.10;
        }
    }

    double incomingDamageMultiplier(Player victim, String damageType) {
        if (victim == null) return 1.0;
        UUID victimId = victim.getUniqueId();
        RoundsFighterState victimState = ctx.state(victimId);
        long nowMs = ctx.nowMs();

        double mult = 1.0;
        if (ctx.hasCard(victimId, RoundsCard.META_PACIFIST_CURSE)
                && ctx.roundElapsedMs() < PACIFIST_THRESHOLD_MS) {
            mult *= 1.20;
        }

        double passiveDr = 0.0;
        if (victimState != null
                && ctx.hasCard(victimId, RoundsCard.META_ADAPTIVE_ARMOR)
                && damageType != null
                && damageType.equals(victimState.adaptiveType)
                && nowMs <= victimState.adaptiveUntilMs) {
            passiveDr += 0.30;
        }

        if (ctx.hasCard(victimId, RoundsCard.POS_CRAB_STANCE)
                && victim.isSneaking()
                && !victim.isBlocking()) {
            passiveDr += 0.20;
        }

        double clampedDr = RoundsBalance.clampPassiveDr(passiveDr);
        return mult * (1.0 - clampedDr);
    }

    void onDamagedByEnemy(
            Player victim,
            Player attacker,
            double finalDamage,
            String damageType,
            boolean isMelee) {
        if (victim == null) return;
        UUID victimId = victim.getUniqueId();
        RoundsFighterState victimState = ctx.state(victimId);
        if (victimState == null) return;

        long nowMs = ctx.nowMs();
        victimState.lastDamagedMs = nowMs;
        victimState.lastDamageTaken = finalDamage;

        int thornsStacks = ctx.effectiveStacks(victimId, RoundsCard.BLD_THORNS_RAGE);
        if (thornsStacks > 0
                && attacker != null
                && !attacker.equals(victim)
                && ctx.isFighting(attacker)
                && victimState.isReady(RoundsCard.BLD_THORNS_RAGE, nowMs)) {
            if (isMelee) {
                double recoil = thornsStacks == 1 ? 2.0 : 3.0;
                victimState.setCooldown(
                        RoundsCard.BLD_THORNS_RAGE, nowMs, 2_500L, ctx.playerCdr(victimId), false);
                ctx.dealAbilityDamage(victim, attacker, recoil, "thorns", false);
                if (ctx.isFighting(attacker)) {
                    Vector push =
                            attacker.getLocation()
                                    .toVector()
                                    .subtract(victim.getLocation().toVector())
                                    .setY(0.0);
                    if (push.lengthSquared() > 1e-6) {
                        push.normalize().multiply(0.35).setY(0.18);
                        attacker.setVelocity(attacker.getVelocity().add(push));
                    }
                }
                ctx.onConditionalProc(victim, RoundsCard.BLD_THORNS_RAGE);
            } else if (attacker.getWorld().equals(victim.getWorld())
                    && attacker.getLocation().distanceSquared(victim.getLocation()) <= 144.0) {
                victimState.setCooldown(
                        RoundsCard.BLD_THORNS_RAGE, nowMs, 2_500L, ctx.playerCdr(victimId), false);
                ctx.dealAbilityDamage(victim, attacker, 1.5, "thorns_spark", false);
                if (ctx.isFighting(attacker)) {
                    spawnCounterSparkParticles(victim.getEyeLocation(), attacker.getEyeLocation());
                }
                ctx.onConditionalProc(victim, RoundsCard.BLD_THORNS_RAGE);
            }
        }

        if (ctx.hasCard(victimId, RoundsCard.BLD_NOVA_LOW)
                && victimState.isReady(RoundsCard.BLD_NOVA_LOW, nowMs)) {
            double maxHp = maxHealth(victim);
            double threshold = ctx.hasCard(victimId, RoundsCard.BLD_BLOOD_PACT) ? 0.65 : 0.40;
            if (maxHp > 0.0 && (victim.getHealth() / maxHp) < threshold) {
                victimState.setCooldown(
                        RoundsCard.BLD_NOVA_LOW, nowMs, 6_000L, ctx.playerCdr(victimId), false);
                triggerNovaLow(victim);
                ctx.onConditionalProc(victim, RoundsCard.BLD_NOVA_LOW);
            }
        }

        if (finalDamage >= 2.0
                && ctx.hasCard(victimId, RoundsCard.BLD_BERSERK_TEMPO)
                && victimState.isReady(RoundsCard.BLD_BERSERK_TEMPO, nowMs)) {
            victimState.setCooldown(
                    RoundsCard.BLD_BERSERK_TEMPO, nowMs, 4_000L, ctx.playerCdr(victimId), false);
            victimState.reduceNonProtectedCooldowns(1_500L);
            ctx.onConditionalProc(victim, RoundsCard.BLD_BERSERK_TEMPO);
        }

        recordAdaptiveDamage(victim, damageType);
    }

    /** Records {@code damageType} for {@code META_ADAPTIVE_ARMOR} across all damage sources. */
    void recordAdaptiveDamage(Player victim, String damageType) {
        if (victim == null || damageType == null || !ctx.isFighting(victim)) return;
        UUID victimId = victim.getUniqueId();
        if (!ctx.hasCard(victimId, RoundsCard.META_ADAPTIVE_ARMOR)) return;
        RoundsFighterState victimState = ctx.state(victimId);
        if (victimState == null) return;

        long nowMs = ctx.nowMs();
        if (!victimState.isReady(RoundsCard.META_ADAPTIVE_ARMOR, nowMs)) return;

        victimState.setCooldown(
                RoundsCard.META_ADAPTIVE_ARMOR, nowMs, 5_000L, ctx.playerCdr(victimId), false);
        victimState.adaptiveType = damageType;
        victimState.adaptiveUntilMs = nowMs + 4_000L;
        ctx.onConditionalProc(victim, RoundsCard.META_ADAPTIVE_ARMOR);
    }

    void onSelfNonDotHit(Player player, double amount) {
        if (player == null || amount < 2.0) return;
        UUID id = player.getUniqueId();
        RoundsFighterState state = ctx.state(id);
        long nowMs = ctx.nowMs();
        if (state != null
                && ctx.hasCard(id, RoundsCard.BLD_BERSERK_TEMPO)
                && state.isReady(RoundsCard.BLD_BERSERK_TEMPO, nowMs)) {
            state.setCooldown(
                    RoundsCard.BLD_BERSERK_TEMPO, nowMs, 4_000L, ctx.playerCdr(id), false);
            state.reduceNonProtectedCooldowns(1_500L);
            ctx.onConditionalProc(player, RoundsCard.BLD_BERSERK_TEMPO);
        }
    }

    void onPostHit(Player attacker, Player victim) {
        if (attacker == null || victim == null || attacker.equals(victim)) return;
        UUID attackerId = attacker.getUniqueId();
        UUID victimId = victim.getUniqueId();
        RoundsFighterState attackerState = ctx.state(attackerId);
        RoundsFighterState victimState = ctx.state(victimId);
        if (attackerState == null || victimState == null) return;

        long nowMs = ctx.nowMs();
        if (ctx.hasCard(attackerId, RoundsCard.META_DISPELLER)
                && attackerState.isReady(RoundsCard.META_DISPELLER, nowMs)) {
            attackerState.setCooldown(
                    RoundsCard.META_DISPELLER, nowMs, 6_000L, ctx.playerCdr(attackerId), false);

            victim.removePotionEffect(PotionEffectType.ABSORPTION);
            victim.removePotionEffect(PotionEffectType.SPEED);
            victim.removePotionEffect(PotionEffectType.STRENGTH);
            victim.removePotionEffect(PotionEffectType.INVISIBILITY);
            victim.setAbsorptionAmount(0.0);
            victimState.invisibleUntilMs = 0L;
            ctx.unmaskEquipment(victim);

            addNonProtectedCooldowns(victimState, nowMs, 2_000L);
            ctx.onConditionalProc(attacker, RoundsCard.META_DISPELLER);
        }
    }

    boolean tryCheatDeath(Player victim, Player killer) {
        if (victim == null) return false;
        UUID victimId = victim.getUniqueId();
        RoundsFighterState victimState = ctx.state(victimId);
        if (victimState == null || victimState.cheatDeathUsed) return false;

        long nowMs = ctx.nowMs();
        double maxHp = maxHealth(victim);

        if (ctx.hasCard(victimId, RoundsCard.BLD_LAST_BREATH)) {
            Location rawTarget;
            if (killer != null && killer.getWorld().equals(victim.getWorld())) {
                Vector dir = killer.getLocation().getDirection().setY(0.0);
                if (dir.lengthSquared() < 1e-6) {
                    dir =
                            killer.getLocation()
                                    .toVector()
                                    .subtract(victim.getLocation().toVector())
                                    .setY(0.0);
                }
                if (dir.lengthSquared() < 1e-6) {
                    dir = new Vector(1.0, 0.0, 0.0);
                } else {
                    dir.normalize();
                }
                rawTarget = killer.getLocation().clone().subtract(dir.multiply(4.0));
                rawTarget.setDirection(dir);
            } else {
                rawTarget = victim.getLocation().clone();
            }

            Location dest = ctx.arena().safeLocationInBorder(rawTarget);
            victimState.cheatDeathUsed = true;
            victim.setHealth(Math.max(0.5, Math.min(3.0, maxHp)));
            victim.setFireTicks(0);
            ctx.safeTeleport(victim, dest);
            victimState.invulnNoAttackUntilMs = nowMs + 800L;

            World world = dest.getWorld();
            if (world != null) {
                world.spawnParticle(
                        Particle.TOTEM_OF_UNDYING,
                        dest.clone().add(0.0, 1.0, 0.0),
                        35,
                        0.45,
                        0.6,
                        0.45,
                        0.15);
                world.playSound(dest, Sound.ITEM_TOTEM_USE, SoundCategory.PLAYERS, 1.0f, 1.1f);
            }
            ctx.sendActionBar(victim, I18n.tr("rounds.proc.last_breath"));
            ctx.onConditionalProc(victim, RoundsCard.BLD_LAST_BREATH);
            return true;
        }

        if (ctx.hasCard(victimId, RoundsCard.META_TIME_ANCHOR)
                && victimState.isReady(RoundsCard.META_TIME_ANCHOR, nowMs)) {
            RoundsFighterState.HistoryPoint point = victimState.historyAtOrBefore(nowMs - 3_500L);
            Location rawTarget =
                    point != null && point.location() != null
                            ? point.location()
                            : victim.getLocation();
            Location dest = ctx.arena().safeLocationInBorder(rawTarget);

            victimState.cheatDeathUsed = true;
            victimState.setCooldown(
                    RoundsCard.META_TIME_ANCHOR, nowMs, 18_000L, ctx.playerCdr(victimId), true);
            victim.setHealth(Math.max(0.5, Math.min(3.5, maxHp)));
            victim.setFireTicks(0);
            ctx.safeTeleport(victim, dest);

            World world = dest.getWorld();
            if (world != null) {
                world.spawnParticle(
                        Particle.REVERSE_PORTAL,
                        dest.clone().add(0.0, 1.0, 0.0),
                        30,
                        0.4,
                        0.6,
                        0.4,
                        0.08);
                world.playSound(
                        dest, Sound.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, 1.0f, 1.25f);
            }
            ctx.onConditionalProc(victim, RoundsCard.META_TIME_ANCHOR);
            return true;
        }

        return false;
    }

    void onElimination(Player victim, Location deathLoc, Player killer) {
        if (victim == null) return;
        UUID victimId = victim.getUniqueId();
        UUID killerId = killer != null ? killer.getUniqueId() : null;
        Location effectiveDeathLoc = deathLoc != null ? deathLoc : victim.getLocation();
        long nowMs = ctx.nowMs();

        if (killer != null && !killer.equals(victim) && ctx.isFighting(killer)) {
            RoundsFighterState killerState = ctx.state(killerId);
            if (killerState != null && ctx.hasCard(killerId, RoundsCard.BLD_VAMP_FEAST)) {
                ctx.grantHeal(killer, 5.0);
                killerState.vampFeastStacks = Math.min(3, killerState.vampFeastStacks + 1);
                ctx.refreshAttributes(killer);
            }
        }

        if (ctx.hasCard(victimId, RoundsCard.BLD_MARTYR_BOMB)) {
            scheduleMartyrBomb(victim, effectiveDeathLoc);
        }

        RoundsFighterState victimState = ctx.state(victimId);
        List<UUID> assisters =
                victimState != null
                        ? victimState.recentAssisters(killerId, nowMs, 5_000L)
                        : List.of();
        World deathWorld = effectiveDeathLoc.getWorld();
        if (deathWorld == null) return;

        for (Player p : ctx.aliveFighters()) {
            UUID pid = p.getUniqueId();
            if (pid.equals(victimId)) continue;
            if (!pid.equals(killerId) && !assisters.contains(pid)) continue;
            if (!p.getWorld().equals(deathWorld)
                    || p.getLocation().distanceSquared(effectiveDeathLoc) > 100.0) {
                continue;
            }
            if (!ctx.hasCard(pid, RoundsCard.META_VULTURE)) continue;

            RoundsFighterState pState = ctx.state(pid);
            if (pState == null || !pState.isReady(RoundsCard.META_VULTURE, nowMs)) continue;

            pState.setCooldown(RoundsCard.META_VULTURE, nowMs, 5_000L, ctx.playerCdr(pid), false);
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 50, 1, false, true, true));
            ctx.grantHeal(p, 2.5);
            pState.reduceNonProtectedCooldowns(3_000L);
            ctx.onConditionalProc(p, RoundsCard.META_VULTURE);
        }
    }

    void onConditionalProc(Player p, RoundsCard card) {
        if (p == null || card == RoundsCard.META_RESONANCE) return;
        UUID id = p.getUniqueId();
        RoundsFighterState state = ctx.state(id);
        long nowMs = ctx.nowMs();
        if (state != null
                && ctx.hasCard(id, RoundsCard.META_RESONANCE)
                && state.isReady(RoundsCard.META_RESONANCE, nowMs)) {
            state.setCooldown(RoundsCard.META_RESONANCE, nowMs, 1_500L, ctx.playerCdr(id), false);
            state.resonanceStacks = Math.min(6, state.resonanceStacks + 1);
        }
    }

    void onMobilityTrigger(Player p) {
        if (p == null) return;
        UUID id = p.getUniqueId();
        RoundsFighterState state = ctx.state(id);
        if (state == null) return;
        long nowMs = ctx.nowMs();

        if (ctx.hasCard(id, RoundsCard.META_SYNERGY_SPARK)) {
            state.sparkArmed = true;
            state.sparkUntilMs = nowMs + 2_500L;
        }
        state.dashBuffUntilMs = nowMs + 1_500L;
    }

    void onActiveGadgetUsed(Player p, RoundsCard card, long baseCooldownMs) {
        if (p == null || card == null || baseCooldownMs <= 0L) return;
        UUID id = p.getUniqueId();
        if (!ctx.hasCard(id, RoundsCard.META_ECHO)) return;
        RoundsFighterState state = ctx.state(id);
        if (state == null) return;

        state.echoUseCounter++;
        if (state.echoUseCounter % 3 != 0) return;

        long nowMs = ctx.nowMs();
        if (!state.isReady(RoundsCard.META_ECHO, nowMs)) return;

        long currentUntil = state.perkIcdUntil.getOrDefault(card, 0L);
        if (currentUntil > nowMs && isNonProtectedCooldown(state, card)) {
            long refundMs = baseCooldownMs / 2L;
            state.perkIcdUntil.put(card, Math.max(nowMs, currentUntil - refundMs));
            state.setCooldown(RoundsCard.META_ECHO, nowMs, 3_000L, ctx.playerCdr(id), false);
            p.playSound(
                    p.getLocation(),
                    Sound.BLOCK_AMETHYST_BLOCK_CHIME,
                    SoundCategory.PLAYERS,
                    1.0f,
                    1.25f);
            ctx.sendActionBar(p, I18n.tr("rounds.proc.echo", card.title()));
            ctx.onConditionalProc(p, RoundsCard.META_ECHO);
        }
    }

    void onWeaponSwitch(Player p) {
        if (p == null) return;
        UUID id = p.getUniqueId();
        RoundsFighterState state = ctx.state(id);
        long nowMs = ctx.nowMs();
        if (state != null
                && ctx.hasCard(id, RoundsCard.META_PACK_RAT)
                && state.isReady(RoundsCard.META_PACK_RAT, nowMs)) {
            state.setCooldown(RoundsCard.META_PACK_RAT, nowMs, 3_000L, ctx.playerCdr(id), false);
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 20, 0, false, true, true));
            state.reduceNonProtectedCooldowns(500L);
            ctx.onConditionalProc(p, RoundsCard.META_PACK_RAT);
        }
    }

    double computeCdr(UUID id) {
        if (id == null) return 0.0;
        double cdr = 0.0;
        if (ctx.hasCard(id, RoundsCard.META_OVERCLOCK)) {
            cdr += 0.15;
        }
        if (ctx.hasCard(id, RoundsCard.BLD_GLASS_CANNON)) {
            cdr += 0.15;
        }
        if (ctx.activeMutator() == RoundsMutator.OVERCLOCKED_ARENA) {
            cdr += 0.20;
        }
        return Math.clamp(cdr, 0.0, RoundsBalance.MAX_CDR);
    }

    private void applyPlagiarism(
            Player p, RoundsFighterState state, RoundsDraftEngine.PlayerDeck deck) {
        UUID selfId = p.getUniqueId();
        RoundsStandings standings = ctx.standings();
        List<UUID> ranked = standings != null ? standings.ranked() : List.of();

        UUID targetId = null;
        if (!ranked.isEmpty()) {
            UUID leader = ranked.getFirst();
            if (!selfId.equals(leader)) {
                targetId = leader;
            } else if (ranked.size() >= 2) {
                targetId = ranked.get(1);
            }
        }

        List<RoundsCard> eligible = new ArrayList<>();
        if (targetId != null) {
            RoundsDraftEngine.PlayerDeck targetDeck = ctx.deck(targetId);
            if (targetDeck != null) {
                boolean hasProj = deck.hasProjectileWeapon();
                for (RoundsCard candidate : targetDeck.perks().keySet()) {
                    if (candidate == RoundsCard.META_PLAGIARISM) continue;
                    if (candidate.isWeapon()) continue;
                    if (candidate.rarity != CardRarity.RARE
                            && candidate.rarity != CardRarity.EPIC
                            && candidate.rarity != CardRarity.LEGENDARY) {
                        continue;
                    }
                    if (deck.stacks(candidate) >= candidate.maxStacks) continue;
                    if (candidate.requiresProjectile && !hasProj) continue;
                    eligible.add(candidate);
                }
            }
        }

        if (!eligible.isEmpty()) {
            RoundsCard copied = eligible.get(ctx.random().nextInt(eligible.size()));
            state.plagiarizedCard = copied;
            ctx.refreshAttributes(p);
            ctx.sendActionBar(p, I18n.tr("rounds.proc.plagiarism", copied.title()));
        } else {
            plagiarismFallback.add(selfId);
            ctx.refreshAttributes(p);
            double maxHp = maxHealth(p);
            p.setHealth(Math.min(maxHp, p.getHealth() + 2.0));
            ctx.sendActionBar(
                    p, I18n.tr("rounds.proc.plagiarism", Component.text("+10% DMG / +2 HP")));
        }
    }

    private void rollMirrorCard(
            Player p,
            RoundsFighterState state,
            RoundsDraftEngine.PlayerDeck deck,
            boolean avoidCurrent) {
        boolean hasProj = deck.hasProjectileWeapon();
        List<RoundsCard> pool = new ArrayList<>();
        for (RoundsCard card : RoundsCard.values()) {
            if (!card.mirrorWhitelist || deck.has(card)) continue;
            if (card.requiresProjectile && !hasProj) continue;
            if (ctx.mode().duel && !card.duelAllowed) continue;
            pool.add(card);
        }
        if (pool.isEmpty()) return;
        if (avoidCurrent && state.mirroredCard != null && pool.size() > 1) {
            pool.remove(state.mirroredCard);
        }
        RoundsCard rolled = pool.get(ctx.random().nextInt(pool.size()));
        state.mirroredCard = rolled;
        ctx.refreshAttributes(p);
        ctx.sendActionBar(p, I18n.tr("rounds.proc.mirror", rolled.title()));
    }

    private void grantRouletteItem(Player p) {
        if (countRouletteItems(p) >= MAX_ROULETTE_HELD) return;
        Material mat = ROULETTE_POOL[ctx.random().nextInt(ROULETTE_POOL.length)];
        ItemStack item = new ItemStack(mat, 1);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            if (mat == Material.SPLASH_POTION && meta instanceof PotionMeta potionMeta) {
                potionMeta.setBasePotionType(PotionType.HEALING);
            }
            meta.getPersistentDataContainer().set(rouletteKey, PersistentDataType.BYTE, (byte) 1);
            item.setItemMeta(meta);
        }
        p.getInventory().addItem(item);
        ctx.sendActionBar(p, I18n.tr("rounds.proc.supply", Component.translatable(mat)));
    }

    private int countRouletteItems(Player p) {
        int count = 0;
        for (ItemStack stack : p.getInventory().getContents()) {
            if (isRouletteItem(stack)) {
                count += stack.getAmount();
            }
        }
        return count;
    }

    private void showExecutionerCues(List<Player> fighters, long nowMs) {
        Particle.DustOptions redDust = new Particle.DustOptions(Color.fromRGB(205, 32, 32), 0.9f);
        for (Player viewer : fighters) {
            if (!ctx.hasCard(viewer.getUniqueId(), RoundsCard.BLD_EXECUTIONER)) continue;
            for (Player enemy : fighters) {
                if (enemy.equals(viewer) || !enemy.getWorld().equals(viewer.getWorld())) continue;
                RoundsFighterState enemyState = ctx.state(enemy.getUniqueId());
                if (enemy.hasPotionEffect(PotionEffectType.INVISIBILITY)
                        || (enemyState != null && enemyState.invisibleUntilMs > nowMs)) {
                    continue;
                }
                double enemyMaxHp = maxHealth(enemy);
                if (enemyMaxHp > 0.0 && (enemy.getHealth() / enemyMaxHp) < 0.35) {
                    viewer.spawnParticle(
                            Particle.DUST,
                            enemy.getLocation().add(0.0, enemy.getHeight() + 0.35, 0.0),
                            4,
                            0.18,
                            0.10,
                            0.18,
                            0.0,
                            redDust);
                }
            }
        }
    }

    private void applyRandomSparkStatus(Player victim) {
        switch (ctx.random().nextInt(3)) {
            case 0 -> victim.setFireTicks(Math.max(victim.getFireTicks(), 40));
            case 1 ->
                    ctx.applyControl(
                            victim,
                            new PotionEffect(PotionEffectType.SLOWNESS, 40, 0, false, true, true));
            default ->
                    victim.addPotionEffect(
                            new PotionEffect(PotionEffectType.GLOWING, 60, 0, false, true, true));
        }
    }

    private void triggerNovaLow(Player victim) {
        Location origin = victim.getLocation().clone().add(0.0, 1.0, 0.0);
        World world = origin.getWorld();
        if (world != null) {
            for (int i = 0; i < 6; i++) {
                double angle = (Math.PI * 2.0 * i) / 6.0;
                Location burst =
                        origin.clone().add(Math.cos(angle) * 1.8, 0.0, Math.sin(angle) * 1.8);
                world.spawnParticle(Particle.FLAME, burst, 6, 0.15, 0.15, 0.15, 0.04);
                world.spawnParticle(Particle.GUST, burst, 1, 0.1, 0.1, 0.1, 0.0);
            }
            world.playSound(origin, Sound.ENTITY_BLAZE_SHOOT, SoundCategory.PLAYERS, 0.9f, 1.15f);
        }

        Location base = victim.getLocation();
        for (Player enemy : ctx.aliveFighters()) {
            if (enemy.equals(victim) || !enemy.getWorld().equals(base.getWorld())) continue;
            if (enemy.getLocation().distanceSquared(base) > 20.25) continue;

            ctx.dealAbilityDamage(victim, enemy, 3.5, "explosion", false);
            if (ctx.isFighting(enemy)) {
                Vector push = enemy.getLocation().toVector().subtract(base.toVector()).setY(0.0);
                if (push.lengthSquared() < 1e-6) {
                    push = new Vector(1.0, 0.0, 0.0);
                } else {
                    push.normalize();
                }
                double horizontalSpeed = 0.85;
                enemy.setVelocity(
                        enemy.getVelocity().add(push.multiply(horizontalSpeed).setY(0.38)));
                ctx.tagKnockback(enemy, victim, horizontalSpeed);
            }
        }
    }

    private void spawnCounterSparkParticles(Location from, Location to) {
        World world = from.getWorld();
        if (world == null || !world.equals(to.getWorld())) return;
        Vector step = to.toVector().subtract(from.toVector());
        int points = 8;
        Vector delta = step.multiply(1.0 / points);
        Location cursor = from.clone();
        for (int i = 0; i <= points; i++) {
            world.spawnParticle(Particle.ELECTRIC_SPARK, cursor, 1, 0.03, 0.03, 0.03, 0.0);
            cursor.add(delta);
        }
        world.playSound(from, Sound.ENTITY_BLAZE_HURT, SoundCategory.PLAYERS, 0.7f, 1.5f);
    }

    private void scheduleMartyrBomb(Player victim, Location deathLoc) {
        UUID victimId = victim.getUniqueId();
        Location deathSpot = deathLoc.clone();
        World world = deathSpot.getWorld();
        if (world != null) {
            world.spawnParticle(
                    Particle.SMOKE,
                    deathSpot.clone().add(0.0, 0.8, 0.0),
                    12,
                    0.35,
                    0.35,
                    0.35,
                    0.03);
            world.playSound(deathSpot, Sound.ENTITY_TNT_PRIMED, SoundCategory.PLAYERS, 1.0f, 1.3f);
        }

        BukkitTask task =
                Bukkit.getScheduler()
                        .runTaskLater(
                                ctx.plugin(),
                                () -> {
                                    List<Player> alive = ctx.aliveFighters();
                                    if (alive.isEmpty() || world == null) return;

                                    world.spawnParticle(
                                            Particle.EXPLOSION_EMITTER,
                                            deathSpot.clone().add(0.0, 0.5, 0.0),
                                            1,
                                            0.0,
                                            0.0,
                                            0.0,
                                            0.0);
                                    world.spawnParticle(
                                            Particle.FLAME,
                                            deathSpot.clone().add(0.0, 0.5, 0.0),
                                            24,
                                            1.2,
                                            0.6,
                                            1.2,
                                            0.08);
                                    world.playSound(
                                            deathSpot,
                                            Sound.ENTITY_GENERIC_EXPLODE,
                                            SoundCategory.PLAYERS,
                                            1.1f,
                                            1.0f);

                                    for (Player enemy : List.copyOf(alive)) {
                                        if (enemy.getUniqueId().equals(victimId)) continue;
                                        if (!ctx.isFighting(enemy)
                                                || !enemy.getWorld().equals(world)) {
                                            continue;
                                        }
                                        if (enemy.getLocation().distanceSquared(deathSpot) > 16.0) {
                                            continue;
                                        }
                                        boolean wasAlive =
                                                !enemy.isDead()
                                                        && ctx.standings()
                                                                .isAlive(enemy.getUniqueId());
                                        ctx.dealAbilityDamage(
                                                victim, enemy, 6.0, "explosion", false);
                                        boolean killed =
                                                wasAlive
                                                        && (!ctx.isFighting(enemy)
                                                                || enemy.isDead()
                                                                || enemy.getHealth() <= 0.0
                                                                || !ctx.standings()
                                                                        .isAlive(
                                                                                enemy
                                                                                        .getUniqueId()));
                                        if (killed && onMartyrKill != null) {
                                            onMartyrKill.accept(victimId);
                                        }
                                    }
                                },
                                12L);
        martyrTasks.add(task);
        ctx.trackTask(task);
    }

    /**
     * Probes non-protected cooldowns via {@link RoundsFighterState#reduceNonProtectedCooldowns}
     * without altering protected cooldowns or creating extra state on {@link RoundsFighterState}.
     */
    private static boolean isNonProtectedCooldown(RoundsFighterState state, RoundsCard card) {
        Map<RoundsCard, Long> snapshot = new HashMap<>(state.perkIcdUntil);
        long before = snapshot.getOrDefault(card, 0L);
        if (before <= 1L) return false;
        state.reduceNonProtectedCooldowns(1L);
        long after = state.perkIcdUntil.getOrDefault(card, 0L);
        state.perkIcdUntil.putAll(snapshot);
        return after < before;
    }

    private static void addNonProtectedCooldowns(RoundsFighterState state, long nowMs, long addMs) {
        if (state.perkIcdUntil.isEmpty() || addMs <= 0L) return;
        Map<RoundsCard, Long> snapshot = new HashMap<>(state.perkIcdUntil);
        state.reduceNonProtectedCooldowns(1L);
        for (var entry : snapshot.entrySet()) {
            RoundsCard card = entry.getKey();
            long before = entry.getValue();
            long after = state.perkIcdUntil.getOrDefault(card, 0L);
            if (before > nowMs && after < before) {
                state.perkIcdUntil.put(card, before + addMs);
            } else {
                state.perkIcdUntil.put(card, before);
            }
        }
    }

    private static double maxHealth(Player player) {
        AttributeInstance attr = player.getAttribute(Attribute.MAX_HEALTH);
        return attr != null ? attr.getValue() : RoundsBalance.BASE_MAX_HP;
    }
}
