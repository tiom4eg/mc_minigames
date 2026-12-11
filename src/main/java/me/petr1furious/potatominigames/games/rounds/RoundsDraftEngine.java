package me.petr1furious.potatominigames.games.rounds;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Pure Java card draft engine managing decks, weighted offers, rerolls, and auto-picks. */
final class RoundsDraftEngine {

    /** Player's drafted weapons (capped at {@link RoundsBalance#MAX_WEAPONS}) and stacked perks. */
    static final class PlayerDeck {
        final List<RoundsCard> weapons = new ArrayList<>();
        final Map<RoundsCard, Integer> perks = new LinkedHashMap<>();

        int stacks(RoundsCard card) {
            if (card == null) return 0;
            if (card.isWeapon()) return weapons.contains(card) ? 1 : 0;
            return perks.getOrDefault(card, 0);
        }

        boolean has(RoundsCard card) {
            return stacks(card) > 0;
        }

        List<RoundsCard> weapons() {
            return List.copyOf(weapons);
        }

        Map<RoundsCard, Integer> perks() {
            return Collections.unmodifiableMap(new LinkedHashMap<>(perks));
        }

        List<RoundsCard> allCards() {
            List<RoundsCard> all = new ArrayList<>(weapons.size() + perks.size());
            all.addAll(weapons);
            all.addAll(perks.keySet());
            return List.copyOf(all);
        }

        int cursedCount() {
            int count = 0;
            for (RoundsCard w : weapons) {
                if (w.isCursed()) count++;
            }
            for (Map.Entry<RoundsCard, Integer> entry : perks.entrySet()) {
                if (entry.getKey().isCursed()) count += entry.getValue();
            }
            return count;
        }

        int weaponCount() {
            return weapons.size();
        }

        int totalCardCount() {
            int total = weapons.size();
            for (int count : perks.values()) {
                total += count;
            }
            return total;
        }

        boolean hasMeleeWeapon() {
            for (RoundsCard w : weapons) {
                if (w.isMeleeWeapon()) return true;
            }
            return false;
        }

        boolean hasProjectileWeapon() {
            for (RoundsCard w : weapons) {
                if (w.isProjectileWeapon()) return true;
            }
            return false;
        }

        Set<CardTag> ownedTags() {
            EnumSet<CardTag> tags = EnumSet.noneOf(CardTag.class);
            for (RoundsCard w : weapons) {
                tags.addAll(w.tags);
            }
            for (RoundsCard p : perks.keySet()) {
                tags.addAll(p.tags);
            }
            return Set.copyOf(tags);
        }

        void addCard(RoundsCard card) {
            if (card == null) return;
            if (card.isWeapon()) {
                if (weapons.contains(card)) return;
                if (weapons.size() >= RoundsBalance.MAX_WEAPONS) {
                    weapons.removeFirst();
                }
                weapons.add(card);
            } else {
                int current = perks.getOrDefault(card, 0);
                if (current < card.maxStacks) {
                    perks.put(card, current + 1);
                }
            }
        }
    }

    /** Per-player active draft session state. */
    static final class DraftState {
        final UUID playerId;
        int picksRemaining;
        int totalPicks;
        int rerollsRemaining;
        boolean weaponOnlyCurrentPick;
        List<RoundsCard> currentOffer = List.of();

        DraftState(UUID playerId) {
            this.playerId = Objects.requireNonNull(playerId, "playerId");
        }

        boolean done() {
            return picksRemaining <= 0;
        }

        int currentPickNumber() {
            return totalPicks - picksRemaining + 1;
        }
    }

    private record WeightedCard(RoundsCard card, double weight) {}

    private final RoundsMode mode;
    private final Random random;
    private final Map<UUID, PlayerDeck> decks = new LinkedHashMap<>();
    private final Map<UUID, DraftState> states = new LinkedHashMap<>();
    private boolean starterPhase;

    RoundsDraftEngine(RoundsMode mode, Random random) {
        this.mode = Objects.requireNonNull(mode, "mode");
        this.random = random != null ? random : new Random();
    }

    PlayerDeck deck(UUID id) {
        return decks.computeIfAbsent(id, ignored -> new PlayerDeck());
    }

    DraftState state(UUID id) {
        return states.get(id);
    }

    void beginStarterDraft(Collection<UUID> players) {
        starterPhase = true;
        for (UUID id : players) {
            if (id == null) continue;
            PlayerDeck deck = deck(id);
            DraftState state = new DraftState(id);
            state.totalPicks = mode.starterTotalPicks();
            state.picksRemaining = state.totalPicks;
            state.rerollsRemaining = 1;
            state.weaponOnlyCurrentPick = mode.starterWeaponPicks > 0;
            state.currentOffer =
                    rollOffer(deck, state.weaponOnlyCurrentPick, true, false, false, 3, Set.of());
            states.put(id, state);
        }
    }

    void beginBetweenDraft(Collection<UUID> players, RoundsStandings standings) {
        starterPhase = false;
        for (UUID id : players) {
            if (id == null) continue;
            PlayerDeck deck = deck(id);
            boolean underdog = standings != null && standings.isUnderdog(id);
            boolean topHalf = standings != null && standings.isTopHalf(id);
            DraftState state = new DraftState(id);
            state.totalPicks = mode.betweenRoundPicks;
            state.picksRemaining = state.totalPicks;
            int rerolls =
                    1
                            + (underdog ? 1 : 0)
                            + deck.stacks(RoundsCard.META_GAMBLER_LUCK)
                            + deck.stacks(RoundsCard.META_CURSE_COLLECTOR);
            state.rerollsRemaining = Math.min(4, rerolls);
            state.weaponOnlyCurrentPick = false;
            int choiceCount = underdog ? 4 : 3;
            state.currentOffer =
                    rollOffer(deck, false, false, underdog, topHalf, choiceCount, Set.of());
            states.put(id, state);
        }
    }

    RoundsCard pick(UUID id, int choiceIndex, boolean underdog, boolean topHalf) {
        DraftState state = states.get(id);
        if (state == null || state.done()) return null;
        if (choiceIndex < 0 || choiceIndex >= state.currentOffer.size()) return null;

        RoundsCard chosen = state.currentOffer.get(choiceIndex);
        PlayerDeck deck = deck(id);
        deck.addCard(chosen);
        state.picksRemaining--;

        if (state.done()) {
            state.weaponOnlyCurrentPick = false;
            state.currentOffer = List.of();
            return chosen;
        }

        state.weaponOnlyCurrentPick =
                starterPhase && state.currentPickNumber() <= mode.starterWeaponPicks;
        int choiceCount = underdog ? 4 : 3;
        state.currentOffer =
                rollOffer(
                        deck,
                        state.weaponOnlyCurrentPick,
                        starterPhase,
                        underdog,
                        topHalf,
                        choiceCount,
                        Set.of());
        return chosen;
    }

    boolean reroll(UUID id, boolean underdog, boolean topHalf) {
        DraftState state = states.get(id);
        if (state == null || state.done() || state.rerollsRemaining <= 0) return false;
        state.rerollsRemaining--;
        Set<RoundsCard> avoid = Set.copyOf(state.currentOffer);
        int choiceCount = underdog ? 4 : 3;
        state.currentOffer =
                rollOffer(
                        deck(id),
                        state.weaponOnlyCurrentPick,
                        starterPhase,
                        underdog,
                        topHalf,
                        choiceCount,
                        avoid);
        return true;
    }

    Map<UUID, List<RoundsCard>> autoFinishAll(RoundsStandings standings) {
        Map<UUID, List<RoundsCard>> autoPicked = new LinkedHashMap<>();
        for (DraftState state : states.values()) {
            if (state.done()) continue;
            UUID id = state.playerId;
            boolean underdog = standings != null && standings.isUnderdog(id);
            boolean topHalf = standings != null && standings.isTopHalf(id);
            List<RoundsCard> pickedForPlayer = new ArrayList<>();
            while (!state.done() && !state.currentOffer.isEmpty()) {
                int index = pickSafeOfferIndex(state.currentOffer);
                RoundsCard chosen = pick(id, index, underdog, topHalf);
                if (chosen == null) break;
                pickedForPlayer.add(chosen);
            }
            if (!pickedForPlayer.isEmpty()) {
                autoPicked.put(id, List.copyOf(pickedForPlayer));
            }
        }
        return autoPicked;
    }

    boolean allDone(Collection<UUID> players) {
        for (UUID id : players) {
            DraftState state = states.get(id);
            if (state != null && !state.done()) {
                return false;
            }
        }
        return true;
    }

    List<RoundsCard> rollOffer(
            PlayerDeck deck,
            boolean weaponOnly,
            boolean starter,
            boolean underdog,
            boolean topHalf,
            int count,
            Set<RoundsCard> avoid) {
        if (count <= 0) return List.of();
        Set<RoundsCard> avoidSet = avoid == null ? Set.of() : avoid;
        Set<CardTag> ownedTags = deck.ownedTags();
        boolean hasProjectile = deck.hasProjectileWeapon();
        boolean luckBonus = deck.has(RoundsCard.META_GAMBLER_LUCK) && !topHalf;
        boolean allowWeapons = !weaponOnly && deck.weaponCount() < RoundsBalance.MAX_WEAPONS;

        List<WeightedCard> primary = new ArrayList<>();
        List<WeightedCard> fallback = new ArrayList<>();

        for (RoundsCard card : RoundsCard.values()) {
            if (mode.duel && !card.duelAllowed) continue;
            if (starter && !card.starterAllowed) continue;
            if (card.requiresProjectile && !hasProjectile) continue;
            if (deck.stacks(card) >= card.maxStacks) continue;

            if (weaponOnly) {
                if (!card.isWeapon()) continue;
            } else if (card.isWeapon() && !allowWeapons) {
                continue;
            }

            double weight = card.rarity.weight(underdog, mode.chaos, luckBonus);
            if (hasSharedTag(card.tags, ownedTags)) {
                weight *= RoundsBalance.AFFINITY_BIAS;
            }
            if (!starter && !weaponOnly && card.isWeapon() && deck.weaponCount() <= 1) {
                weight *= 1.4;
            }

            WeightedCard entry = new WeightedCard(card, weight);
            if (avoidSet.contains(card)) {
                fallback.add(entry);
            } else {
                primary.add(entry);
            }
        }

        List<RoundsCard> offer = new ArrayList<>(count);
        drawFromPool(primary, count, offer);
        drawFromPool(fallback, count, offer);
        return List.copyOf(offer);
    }

    private int pickSafeOfferIndex(List<RoundsCard> offer) {
        List<Integer> nonCursed = new ArrayList<>(offer.size());
        for (int i = 0; i < offer.size(); i++) {
            if (!offer.get(i).isCursed()) {
                nonCursed.add(i);
            }
        }
        if (!nonCursed.isEmpty()) {
            return nonCursed.get(random.nextInt(nonCursed.size()));
        }
        return random.nextInt(offer.size());
    }

    private void drawFromPool(List<WeightedCard> pool, int targetCount, List<RoundsCard> out) {
        while (out.size() < targetCount && !pool.isEmpty()) {
            double total = 0.0;
            for (WeightedCard wc : pool) {
                total += wc.weight();
            }
            int chosenIdx;
            if (total <= 0.0) {
                chosenIdx = random.nextInt(pool.size());
            } else {
                double roll = random.nextDouble() * total;
                double acc = 0.0;
                chosenIdx = pool.size() - 1;
                for (int i = 0; i < pool.size(); i++) {
                    acc += pool.get(i).weight();
                    if (roll < acc) {
                        chosenIdx = i;
                        break;
                    }
                }
            }
            out.add(pool.remove(chosenIdx).card());
        }
    }

    private static boolean hasSharedTag(Set<CardTag> cardTags, Set<CardTag> ownedTags) {
        if (ownedTags.isEmpty()) return false;
        for (CardTag tag : cardTags) {
            if (ownedTags.contains(tag)) return true;
        }
        return false;
    }
}
