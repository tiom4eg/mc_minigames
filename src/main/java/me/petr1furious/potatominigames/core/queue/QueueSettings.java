package me.petr1furious.potatominigames.core.queue;

import me.petr1furious.potatominigames.core.command.CommandFailure;

import net.kyori.adventure.text.Component;

import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;

/** Optional match settings owned by the first member of a queue, not saved server defaults. */
public interface QueueSettings {
    List<Component> settingsSummary(Map<String, String> options);

    void editSettings(Player player, Map<String, String> options, Save save, Runnable back);

    @FunctionalInterface
    interface Save {
        void accept(Map<String, String> options) throws CommandFailure;
    }
}
