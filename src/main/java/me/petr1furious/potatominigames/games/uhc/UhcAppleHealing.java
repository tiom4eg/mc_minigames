package me.petr1furious.potatominigames.games.uhc;

import io.papermc.paper.datacomponent.DataComponentTypes;

import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

/** The fast saturation healing from an apple, without enabling passive healing from other food. */
final class UhcAppleHealing {
    private static final int FULL_HUNGER = 20;
    private static final int PULSE_TICKS = 10;
    private static final float SATURATION_PER_HEALTH = 1.5f;

    private final Plugin plugin;
    private final Predicate<Player> playing;
    private final Map<Player, Recovery> active = new HashMap<>();

    UhcAppleHealing(Plugin plugin, Predicate<Player> playing) {
        this.plugin = plugin;
        this.playing = playing;
    }

    void onFoodLevelChange(Player player, FoodLevelChangeEvent event) {
        var apple = event.getItem();
        if (apple == null || apple.getType() != Material.GOLDEN_APPLE) return;
        var food = apple.getData(DataComponentTypes.FOOD);
        if (food == null || food.saturation() <= 0) return;
        // Native eating applies nutrition and saturation after this event.
        plugin.getServer()
                .getScheduler()
                .runTask(
                        plugin,
                        () -> {
                            if (event.isCancelled() || !canHeal(player)) return;
                            float available = player.getSaturation();
                            Recovery current = active.get(player);
                            if (current != null) {
                                current.remaining =
                                        Math.min(available, current.remaining + food.saturation());
                            } else {
                                Recovery recovery =
                                        new Recovery(
                                                player, Math.min(available, food.saturation()));
                                active.put(player, recovery);
                                recovery.runTaskTimer(plugin, PULSE_TICKS - 1L, PULSE_TICKS);
                            }
                        });
    }

    void stop(Player player) {
        Recovery recovery = active.remove(player);
        if (recovery != null) recovery.cancel();
    }

    void close() {
        active.values().forEach(Recovery::cancel);
        active.clear();
    }

    private boolean canHeal(Player player) {
        return player.isOnline()
                && !player.isDead()
                && playing.test(player)
                && player.getFoodLevel() == FULL_HUNGER
                && player.getSaturation() > 0;
    }

    private final class Recovery extends BukkitRunnable {
        private final Player player;
        private float remaining;

        Recovery(Player player, float remaining) {
            this.player = player;
            this.remaining = remaining;
        }

        @Override
        public void run() {
            if (!canHeal(player)) {
                stop(player);
                return;
            }
            double health = player.getHealth();
            double missing = player.getAttribute(Attribute.MAX_HEALTH).getValue() - health;
            float spend =
                    (float)
                            Math.min(
                                    Math.min(remaining, player.getSaturation()),
                                    Math.min(
                                            SATURATION_PER_HEALTH,
                                            missing * SATURATION_PER_HEALTH));
            if (spend <= 0) {
                stop(player);
                return;
            }
            player.heal(spend / SATURATION_PER_HEALTH, RegainReason.EATING);
            if (player.getHealth() <= health) {
                stop(player);
                return;
            }
            player.setSaturation(Math.max(0, player.getSaturation() - spend));
            remaining -= spend;
            if (remaining <= 0) stop(player);
        }
    }
}
