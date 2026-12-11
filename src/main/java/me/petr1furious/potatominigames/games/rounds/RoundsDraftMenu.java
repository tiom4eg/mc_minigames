package me.petr1furious.potatominigames.games.rounds;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Per-viewer 45-slot draft chest menu for ROUNDS weapon and perk card selection. */
final class RoundsDraftMenu {
    private static final int INVENTORY_SIZE = 45;
    private static final int REROLL_SLOT = 38;
    private static final int PROGRESS_SLOT = 40;
    private static final int BUILD_SLOT = 42;
    private static final int MAX_BUILD_LINES = 12;

    enum Action {
        NONE,
        PICK,
        REROLL
    }

    record ClickResult(Action action, int choiceIndex) {
        static final ClickResult NONE = new ClickResult(Action.NONE, -1);
    }

    private static final class Holder implements InventoryHolder {
        final RoundsDraftMenu owner;
        final UUID player;
        final Map<Integer, Integer> choiceSlots = new HashMap<>();
        final boolean canReroll;
        Inventory inventory;

        Holder(RoundsDraftMenu owner, UUID player, boolean canReroll) {
            this.owner = owner;
            this.player = player;
            this.canReroll = canReroll;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    boolean owns(Inventory inv) {
        return inv != null && inv.getHolder() instanceof Holder holder && holder.owner == this;
    }

    ClickResult inspectClick(Inventory inv, Player player, int slot) {
        if (inv == null
                || player == null
                || !(inv.getHolder() instanceof Holder holder)
                || holder.owner != this
                || !holder.player.equals(player.getUniqueId())) {
            return ClickResult.NONE;
        }
        Integer index = holder.choiceSlots.get(slot);
        if (index != null) {
            return new ClickResult(Action.PICK, index);
        }
        if (slot == REROLL_SLOT && holder.canReroll) {
            return new ClickResult(Action.REROLL, -1);
        }
        return ClickResult.NONE;
    }

    void open(
            Player player,
            List<RoundsCard> offer,
            int pickNumber,
            int totalPicks,
            int rerolls,
            boolean underdog,
            Map<RoundsCard, Integer> ownedStacks,
            List<RoundsCard> ownedWeapons,
            boolean weaponOnly) {
        Holder holder = new Holder(this, player.getUniqueId(), rerolls > 0);
        Component title =
                I18n.tr(
                        weaponOnly ? "rounds.draft.title_weapon" : "rounds.draft.title",
                        pickNumber,
                        totalPicks);
        holder.inventory =
                Bukkit.createInventory(holder, INVENTORY_SIZE, I18n.render(title, player));

        int[] slots = choiceSlotsFor(offer.size());
        int count = Math.min(offer.size(), slots.length);
        for (int i = 0; i < count; i++) {
            RoundsCard card = offer.get(i);
            int slot = slots[i];
            int current = ownedStacks != null ? ownedStacks.getOrDefault(card, 0) : 0;
            holder.choiceSlots.put(slot, i);
            holder.inventory.setItem(slot, I18n.item(buildCardItem(card, current), player));
        }

        holder.inventory.setItem(REROLL_SLOT, I18n.item(buildRerollItem(rerolls), player));
        holder.inventory.setItem(
                PROGRESS_SLOT,
                I18n.item(buildProgressItem(pickNumber, totalPicks, underdog), player));
        holder.inventory.setItem(
                BUILD_SLOT, I18n.item(buildSummaryBook(ownedStacks, ownedWeapons), player));

        player.openInventory(holder.inventory);
    }

    ItemStack openerItem(Player viewer) {
        ItemStack item = new ItemStack(Material.NETHER_STAR);
        item.editMeta(
                meta -> {
                    meta.displayName(
                            I18n.tr("rounds.draft.opener_name").color(NamedTextColor.GOLD));
                    meta.lore(
                            List.of(
                                    I18n.tr("rounds.draft.opener_lore")
                                            .color(NamedTextColor.GRAY)));
                });
        return I18n.item(item, viewer);
    }

    void close(Player player) {
        if (player != null && owns(player.getOpenInventory().getTopInventory())) {
            player.closeInventory();
        }
    }

    private static int[] choiceSlotsFor(int offerSize) {
        return switch (offerSize) {
            case 0 -> new int[0];
            case 1 -> new int[] {13};
            case 2 -> new int[] {12, 14};
            case 3 -> new int[] {11, 13, 15};
            default -> new int[] {10, 12, 14, 16};
        };
    }

    private static ItemStack buildCardItem(RoundsCard card, int currentStacks) {
        ItemStack icon = new ItemStack(card.icon);
        boolean glint =
                card.rarity == CardRarity.EPIC
                        || card.rarity == CardRarity.LEGENDARY
                        || card.rarity == CardRarity.CURSED;
        icon.editMeta(
                meta -> {
                    meta.displayName(card.title());
                    Component header = card.rarity.label();
                    if (currentStacks > 0) {
                        header =
                                header.append(Component.text(" • ", NamedTextColor.DARK_GRAY))
                                        .append(
                                                I18n.tr(
                                                                "rounds.draft.stack",
                                                                currentStacks,
                                                                card.maxStacks)
                                                        .color(NamedTextColor.YELLOW));
                    }
                    meta.lore(
                            List.of(
                                    header,
                                    card.description().color(NamedTextColor.GRAY),
                                    I18n.tr("rounds.draft.click").color(NamedTextColor.GREEN)));
                    meta.setEnchantmentGlintOverride(glint);
                });
        return icon;
    }

    private static ItemStack buildRerollItem(int rerolls) {
        boolean available = rerolls > 0;
        ItemStack item = new ItemStack(available ? Material.GOLD_INGOT : Material.GRAY_DYE);
        item.editMeta(
                meta -> {
                    meta.displayName(
                            I18n.tr("rounds.draft.reroll")
                                    .color(
                                            available
                                                    ? NamedTextColor.GOLD
                                                    : NamedTextColor.DARK_GRAY));
                    meta.lore(
                            List.of(
                                    I18n.tr("rounds.draft.reroll_lore", rerolls)
                                            .color(
                                                    available
                                                            ? NamedTextColor.YELLOW
                                                            : NamedTextColor.GRAY)));
                    meta.setEnchantmentGlintOverride(available);
                });
        return item;
    }

    private static ItemStack buildProgressItem(int pickNumber, int totalPicks, boolean underdog) {
        ItemStack item = new ItemStack(Material.CLOCK);
        item.editMeta(
                meta -> {
                    meta.displayName(
                            I18n.tr("rounds.draft.progress", pickNumber, totalPicks)
                                    .color(NamedTextColor.AQUA));
                    if (underdog) {
                        meta.lore(
                                List.of(
                                        I18n.tr("rounds.draft.underdog")
                                                .color(NamedTextColor.GOLD)));
                    }
                });
        return item;
    }

    private static ItemStack buildSummaryBook(
            Map<RoundsCard, Integer> ownedStacks, List<RoundsCard> ownedWeapons) {
        ItemStack book = new ItemStack(Material.BOOK);
        List<Component> lines = new ArrayList<>();

        Set<RoundsCard> weapons = new LinkedHashSet<>();
        if (ownedWeapons != null) {
            weapons.addAll(ownedWeapons);
        }
        List<Map.Entry<RoundsCard, Integer>> perks = new ArrayList<>();
        if (ownedStacks != null) {
            for (var entry : ownedStacks.entrySet()) {
                RoundsCard card = entry.getKey();
                int stacks = entry.getValue() == null ? 0 : entry.getValue();
                if (stacks <= 0) continue;
                if (card.isWeapon()) {
                    weapons.add(card);
                } else {
                    perks.add(entry);
                }
            }
        }

        List<Component> allCardLines = new ArrayList<>();
        for (RoundsCard weapon : weapons) {
            allCardLines.add(weapon.title());
        }
        for (var entry : perks) {
            RoundsCard perk = entry.getKey();
            int stacks = entry.getValue();
            Component line = perk.title();
            if (stacks > 1) {
                line = line.append(Component.text(" x" + stacks, NamedTextColor.GRAY));
            }
            allCardLines.add(line);
        }

        if (allCardLines.isEmpty()) {
            lines.add(I18n.tr("rounds.draft.build_empty").color(NamedTextColor.GRAY));
        } else {
            int shown = Math.min(MAX_BUILD_LINES, allCardLines.size());
            for (int i = 0; i < shown; i++) {
                lines.add(allCardLines.get(i));
            }
            if (allCardLines.size() > MAX_BUILD_LINES) {
                lines.add(
                        I18n.tr("rounds.draft.build_more", allCardLines.size() - MAX_BUILD_LINES)
                                .color(NamedTextColor.DARK_GRAY));
            }
            lines.add(
                    I18n.tr("rounds.draft.build_summary", weapons.size(), perks.size())
                            .color(NamedTextColor.YELLOW));
        }

        book.editMeta(
                meta -> {
                    meta.displayName(
                            I18n.tr("rounds.draft.build_title").color(NamedTextColor.AQUA));
                    meta.lore(lines);
                });
        return book;
    }
}
