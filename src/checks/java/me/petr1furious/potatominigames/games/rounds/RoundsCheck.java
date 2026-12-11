package me.petr1furious.potatominigames.games.rounds;

import org.bukkit.Location;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Pure JVM checks for ROUNDS card catalog integrity, combat balance guardrails, draft engine rules,
 * standings/bounty anti-snowball logic, and per-round fighter state tracking.
 */
public final class RoundsCheck {
    private static final double EPS = 1e-9;

    public static void main(String[] args) {
        catalog();
        balanceGuardrails();
        draftEngine();
        standingsAndAntiSnowball();
        fighterState();
        System.out.println(
                "Rounds: 96-card catalog, balance guardrails, draft engine, standings and"
                        + " fighter state passed");
    }

    private static void catalog() {
        RoundsCard[] cards = RoundsCard.values();
        check(cards.length == 96, "Catalog must contain exactly 96 cards");

        int weapons = 0;
        int perks = 0;
        Set<String> ids = new HashSet<>();
        for (RoundsCard card : cards) {
            if (card.isWeapon()) weapons++;
            else perks++;
            check(ids.add(card.id()), "Duplicate card id: " + card.id());
            check(RoundsCard.byId(card.id()) == card, "byId roundtrip failed for " + card.id());
            check(
                    RoundsCard.byId(card.id().toUpperCase()) == card,
                    "byId must be case-insensitive for " + card.id());
            check(!card.tags.isEmpty(), "Card must have non-empty tags: " + card.id());
            check(card.maxStacks >= 1, "Card maxStacks must be >= 1: " + card.id());
            check(card.icon != null, "Card icon must be non-null: " + card.id());
            check(card.rarity != null, "Card rarity must be non-null: " + card.id());
            check(card.category != null, "Card category must be non-null: " + card.id());
        }
        check(RoundsCard.byId(null) == null, "byId(null) must return null");
        check(weapons == 18 && perks == 78, "Expected 18 weapons and 78 non-weapon perks");

        check(
                RoundsCard.META_GAMBLER_LUCK.rarity == CardRarity.RARE
                        && RoundsCard.META_GAMBLER_LUCK.maxStacks == 1,
                "META_GAMBLER_LUCK must be RARE with maxStacks 1");
        check(
                RoundsCard.META_OVERCLOCK.rarity == CardRarity.RARE
                        && RoundsCard.META_OVERCLOCK.maxStacks == 1,
                "META_OVERCLOCK must be RARE with maxStacks 1");
        check(
                RoundsCard.AIR_RECOIL_FLIGHT.rarity == CardRarity.RARE
                        && RoundsCard.AIR_RECOIL_FLIGHT.requiresProjectile,
                "AIR_RECOIL_FLIGHT must be RARE and require projectile weapon");
        check(!RoundsCard.META_PLAGIARISM.starterAllowed, "META_PLAGIARISM disallowed in starter");

        for (RoundsCard nonDuel :
                List.of(
                        RoundsCard.POS_FLANK_SPEED,
                        RoundsCard.EL_PLAGUE_SPREAD,
                        RoundsCard.META_VULTURE,
                        RoundsCard.BLD_MARTYR_BOMB,
                        RoundsCard.POS_TUNNEL_VISION)) {
            check(!nonDuel.duelAllowed, nonDuel.id() + " must not be allowed in Duel mode");
        }

        check(RoundsMutator.values().length == 7, "Expected 7 mutators");
        check(RoundsMode.values().length == 4, "Expected 4 modes");
    }

    private static void balanceGuardrails() {
        checkApprox(
                RoundsBalance.computeHitDamage(10.0, 5.0, 20.0),
                26.5,
                "Hit damage must clamp mult to 2.0 and flat bonus to 6.5");
        checkApprox(
                RoundsBalance.computeHitDamage(10.0, 0.1, 0.0),
                4.0,
                "Hit damage must clamp min multiplier to 0.4");
        checkApprox(
                RoundsBalance.computeHitDamage(10.0, 1.0, -25.0),
                0.0,
                "Hit damage must never go negative");

        Deque<RoundsBalance.TimedAmount> burst = new ArrayDeque<>();
        checkApprox(RoundsBalance.applyBurstBudget(burst, 1_000L, 8.0), 8.0, "First burst hit");
        checkApprox(
                RoundsBalance.applyBurstBudget(burst, 1_200L, 8.0),
                6.0,
                "Second burst hit capped at remaining 6.0");
        checkApprox(
                RoundsBalance.applyBurstBudget(burst, 1_499L, 5.0),
                0.0,
                "Burst budget exhausted within 500ms window");
        checkApprox(
                RoundsBalance.applyBurstBudget(burst, 1_500L, 5.0),
                0.0,
                "Exact 500ms boundary still within window");
        checkApprox(
                RoundsBalance.applyBurstBudget(burst, 1_701L, 14.0),
                14.0,
                "Burst budget resets cleanly after 501ms");

        Deque<RoundsBalance.TimedAmount> sustain = new ArrayDeque<>();
        checkApprox(
                RoundsBalance.applySustainBudget(sustain, 10_000L, 4.0),
                4.0,
                "First sustain heal granted");
        checkApprox(
                RoundsBalance.applySustainBudget(sustain, 12_000L, 4.0),
                2.0,
                "Second sustain heal capped at 6.0 total");
        checkApprox(
                RoundsBalance.applySustainBudget(sustain, 15_000L, 2.0),
                0.0,
                "Sustain cap holds at exact 5000ms boundary");
        checkApprox(
                RoundsBalance.applySustainBudget(sustain, 17_001L, 6.0),
                6.0,
                "Sustain budget resets cleanly after 5001ms");

        checkApprox(
                RoundsBalance.computeEffectiveMaxHp(20.0, true),
                12.0,
                "Glass Cannon hard-caps max HP at 12.0 even with +20 bonus HP");
        checkApprox(
                RoundsBalance.computeEffectiveMaxHp(-15.0, true),
                10.0,
                "Glass Cannon respects minimum max HP floor of 10.0");
        checkApprox(
                RoundsBalance.computeEffectiveMaxHp(-20.0, false),
                10.0,
                "Non-Glass Cannon clamps low max HP to 10.0");
        checkApprox(
                RoundsBalance.computeEffectiveMaxHp(0.0, false), 20.0, "Default max HP is 20.0");
        checkApprox(
                RoundsBalance.computeEffectiveMaxHp(25.0, false),
                34.0,
                "Non-Glass Cannon clamps high max HP to 34.0");

        checkApprox(RoundsBalance.clampScale(0.3), 0.75, "Scale min clamp");
        checkApprox(RoundsBalance.clampScale(1.1), 1.1, "Scale mid passthrough");
        checkApprox(RoundsBalance.clampScale(2.2), 1.40, "Scale max clamp");

        checkApprox(RoundsBalance.clampPassiveDr(-0.1), 0.0, "Passive DR min clamp");
        checkApprox(RoundsBalance.clampPassiveDr(0.25), 0.25, "Passive DR mid passthrough");
        checkApprox(RoundsBalance.clampPassiveDr(0.75), 0.35, "Passive DR max clamp");

        checkApprox(RoundsBalance.clampKnockback(0.05), 0.25, "Knockback min clamp");
        checkApprox(RoundsBalance.clampKnockback(1.25), 1.25, "Knockback mid passthrough");
        checkApprox(RoundsBalance.clampKnockback(3.0), 1.80, "Knockback max clamp");

        check(RoundsBalance.applyCooldown(10_000L, 0.80, false) == 6_500L, "CDR must cap at 35%");
        check(
                RoundsBalance.applyCooldown(10_000L, 0.20, false) == 8_000L,
                "20% CDR reduces 10s cooldown to 8s");
        check(
                RoundsBalance.applyCooldown(10_000L, 0.80, true) == 10_000L,
                "Protected cooldowns must ignore CDR completely");

        checkApprox(RoundsBalance.maceSmashBonus(1.49), 0.0, "Mace smash < 1.5 blocks is 0");
        checkApprox(RoundsBalance.maceSmashBonus(2.0), 1.5, "Mace smash at 2 blocks is 1.5");
        checkApprox(RoundsBalance.maceSmashBonus(10.0), 6.0, "Mace smash caps at 6.0");

        checkApprox(RoundsBalance.meteorDamage(3.49), 0.0, "Meteor slam < 3.5 blocks is 0");
        checkApprox(RoundsBalance.meteorDamage(3.5), 3.0, "Meteor slam at 3.5 blocks is 3.0");
        checkApprox(RoundsBalance.meteorDamage(15.0), 6.0, "Meteor slam caps at 6.0");
    }

    private static void draftEngine() {
        verifyModeProgression(RoundsMode.GROUP, 4, 2, 10);
        verifyModeProgression(RoundsMode.ENDURANCE, 3, 4, 11);
        verifyModeProgression(RoundsMode.CHAOS, 3, 4, 15);

        // Underdog vs leader choices and extra reroll
        UUID leader = UUID.randomUUID();
        UUID underdog = UUID.randomUUID();
        List<UUID> duelPair = List.of(leader, underdog);
        RoundsStandings standings = new RoundsStandings(duelPair, RoundsMode.GROUP);
        standings.startRound(duelPair);
        standings.recordElimination(underdog);
        standings.finishRound(List.of(leader));

        RoundsDraftEngine betweenEngine = new RoundsDraftEngine(RoundsMode.GROUP, new Random(101L));
        betweenEngine.beginBetweenDraft(duelPair, standings);
        RoundsDraftEngine.DraftState underdogState = betweenEngine.state(underdog);
        RoundsDraftEngine.DraftState leaderState = betweenEngine.state(leader);
        check(underdogState.currentOffer.size() == 4, "Underdog must receive 4 choices");
        check(underdogState.rerollsRemaining == 2, "Underdog must receive extra reroll");
        check(leaderState.currentOffer.size() == 3, "Leader must receive 3 choices");
        check(leaderState.rerollsRemaining == 1, "Leader gets base 1 reroll");

        // Reroll decrements rerollsRemaining and deals fresh offer, returns false at 0
        UUID p = UUID.randomUUID();
        RoundsDraftEngine rerollEngine = new RoundsDraftEngine(RoundsMode.GROUP, new Random(202L));
        rerollEngine.beginStarterDraft(List.of(p));
        RoundsDraftEngine.DraftState rerollState = rerollEngine.state(p);
        List<RoundsCard> initialOffer = rerollState.currentOffer;
        check(rerollState.rerollsRemaining == 1, "Starter draft begins with 1 reroll");
        check(rerollEngine.reroll(p, false, false), "First reroll must succeed");
        check(rerollState.rerollsRemaining == 0, "Reroll must decrement rerollsRemaining");
        check(
                rerollState.currentOffer.size() == 3
                        && !rerollState.currentOffer.equals(initialOffer),
                "Reroll must deal a fresh offer");
        List<RoundsCard> afterReroll = rerollState.currentOffer;
        check(!rerollEngine.reroll(p, false, false), "Reroll at 0 must return false");
        check(rerollState.rerollsRemaining == 0, "Rerolls must stay at 0");
        check(rerollState.currentOffer.equals(afterReroll), "Failed reroll must not change offer");

        // Max 3 weapons and no weapons offered in perk slots once holding 3 weapons
        RoundsDraftEngine.PlayerDeck cappedWeaponsDeck = new RoundsDraftEngine.PlayerDeck();
        cappedWeaponsDeck.addCard(RoundsCard.W_KATANA);
        cappedWeaponsDeck.addCard(RoundsCard.W_FLAME_BOW);
        cappedWeaponsDeck.addCard(RoundsCard.W_AEGIS_SHIELD);
        cappedWeaponsDeck.addCard(RoundsCard.W_MACE_WIND);
        check(cappedWeaponsDeck.weaponCount() == 3, "PlayerDeck must enforce max 3 weapons");
        RoundsDraftEngine weaponCapEngine =
                new RoundsDraftEngine(RoundsMode.GROUP, new Random(303L));
        for (int i = 0; i < 100; i++) {
            List<RoundsCard> offer =
                    weaponCapEngine.rollOffer(
                            cappedWeaponsDeck, false, false, false, false, 3, Set.of());
            for (RoundsCard card : offer) {
                check(!card.isWeapon(), "No weapons may be offered once player holds 3 weapons");
            }
        }

        // requiresProjectile gate
        RoundsDraftEngine.PlayerDeck meleeOnlyDeck = new RoundsDraftEngine.PlayerDeck();
        meleeOnlyDeck.addCard(RoundsCard.W_KATANA);
        RoundsDraftEngine projEngine = new RoundsDraftEngine(RoundsMode.GROUP, new Random(404L));
        for (int i = 0; i < 200; i++) {
            List<RoundsCard> offer =
                    projEngine.rollOffer(meleeOnlyDeck, false, false, false, false, 4, Set.of());
            for (RoundsCard card : offer) {
                check(
                        !card.requiresProjectile,
                        "requiresProjectile cards must never appear without a projectile weapon");
            }
        }
        RoundsDraftEngine.PlayerDeck bowDeck = new RoundsDraftEngine.PlayerDeck();
        bowDeck.addCard(RoundsCard.W_FLAME_BOW);
        boolean sawProjectileCard = false;
        for (int i = 0; i < 500 && !sawProjectileCard; i++) {
            List<RoundsCard> offer =
                    projEngine.rollOffer(bowDeck, false, false, false, false, 4, Set.of());
            for (RoundsCard card : offer) {
                if (card.requiresProjectile) {
                    sawProjectileCard = true;
                    break;
                }
            }
        }
        check(
                sawProjectileCard,
                "requiresProjectile cards can be offered once player drafts W_FLAME_BOW");

        // Duel mode exclusion and starter exclusion for META_PLAGIARISM
        RoundsDraftEngine duelEngine = new RoundsDraftEngine(RoundsMode.DUEL, new Random(505L));
        RoundsDraftEngine.PlayerDeck emptyDeck = new RoundsDraftEngine.PlayerDeck();
        for (int i = 0; i < 200; i++) {
            for (RoundsCard card :
                    duelEngine.rollOffer(emptyDeck, false, i % 2 == 0, false, false, 4, Set.of())) {
                check(card.duelAllowed, "DUEL mode must never offer !duelAllowed cards");
            }
        }
        RoundsDraftEngine starterEngine = new RoundsDraftEngine(RoundsMode.GROUP, new Random(606L));
        for (int i = 0; i < 200; i++) {
            for (RoundsCard card :
                    starterEngine.rollOffer(emptyDeck, false, true, false, false, 4, Set.of())) {
                check(
                        card != RoundsCard.META_PLAGIARISM && card.starterAllowed,
                        "Starter draft must never offer META_PLAGIARISM");
            }
        }

        // Timeout autoFinishAll never picks CURSED when any non-cursed option exists (50 seeds)
        for (long seed = 0; seed < 50; seed++) {
            UUID tPlayer = UUID.randomUUID();
            RoundsDraftEngine timeoutEngine =
                    new RoundsDraftEngine(RoundsMode.GROUP, new Random(seed));
            timeoutEngine.beginStarterDraft(List.of(tPlayer));
            RoundsDraftEngine.DraftState state = timeoutEngine.state(tPlayer);
            state.picksRemaining = 1;
            state.weaponOnlyCurrentPick = false;
            state.currentOffer =
                    List.of(
                            RoundsCard.AIR_FLOOR_IS_LAVA,
                            RoundsCard.BLD_BLOOD_PACT,
                            RoundsCard.AIR_DOUBLE_JUMP);
            Map<UUID, List<RoundsCard>> picked = timeoutEngine.autoFinishAll(null);
            List<RoundsCard> playerPicked = picked.get(tPlayer);
            check(
                    playerPicked != null
                            && playerPicked.size() == 1
                            && playerPicked.getFirst() == RoundsCard.AIR_DOUBLE_JUMP,
                    "autoFinishAll must avoid CURSED cards whenever a non-cursed option exists");
        }
    }

    private static void verifyModeProgression(
            RoundsMode mode,
            int expectedStarterPicks,
            int betweenRoundsCount,
            int expectedTotalCards) {
        UUID player = UUID.randomUUID();
        List<UUID> roster = List.of(player);
        RoundsDraftEngine engine = new RoundsDraftEngine(mode, new Random(mode.ordinal() + 17L));

        engine.beginStarterDraft(roster);
        RoundsDraftEngine.DraftState state = engine.state(player);
        check(
                state.totalPicks == expectedStarterPicks
                        && state.picksRemaining == expectedStarterPicks,
                mode.id + " starter picks mismatch");
        check(state.weaponOnlyCurrentPick, mode.id + " first starter pick must be weapon-only");
        for (RoundsCard card : state.currentOffer) {
            check(card.isWeapon(), mode.id + " starter pick 1 must offer strictly weapons");
        }

        for (int pickIdx = 0; pickIdx < expectedStarterPicks; pickIdx++) {
            if (pickIdx > 0) {
                check(!state.weaponOnlyCurrentPick, mode.id + " perk slot must not be weapon-only");
            }
            check(engine.pick(player, 0, false, false) != null, "Starter pick must succeed");
        }
        check(state.done(), "Starter draft must complete after all starter picks");
        check(
                engine.deck(player).totalCardCount() == expectedStarterPicks,
                mode.id + " deck size after starter draft");

        for (int round = 0; round < betweenRoundsCount; round++) {
            engine.beginBetweenDraft(roster, null);
            RoundsDraftEngine.DraftState between = engine.state(player);
            while (!between.done()) {
                check(engine.pick(player, 0, false, false) != null, "Between pick must succeed");
            }
        }
        check(
                engine.deck(player).totalCardCount() == expectedTotalCards,
                mode.id + " total cards mismatch: expected " + expectedTotalCards);
    }

    private static void standingsAndAntiSnowball() {
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        UUID p3 = UUID.randomUUID();
        UUID p4 = UUID.randomUUID();
        List<UUID> players = List.of(p1, p2, p3, p4);

        RoundsStandings ffa = new RoundsStandings(players, RoundsMode.GROUP);
        ffa.startRound(players);
        check(ffa.bountyLeader() == null, "Bounty leader must be null in Round 1");

        check(!ffa.recordKill(p1, p3), "No bounty in Round 1");
        ffa.recordElimination(p3);
        check(!ffa.recordKill(p1, p4), "No bounty in Round 1");
        ffa.recordElimination(p4);
        check(ffa.points(p1) == 1, "2 kills in a round must award +1 kill point");
        ffa.recordElimination(p2);

        Map<UUID, Integer> awarded = ffa.finishRound(List.of(p1));
        check(awarded.get(p1) == 3, "1st place must award +3");
        check(awarded.get(p2) == 2, "2nd place must award +2");
        check(awarded.get(p4) == 1, "3rd place must award +1");
        check(awarded.get(p3) == 0, "4th place must award 0");
        check(
                ffa.points(p1) == 4
                        && ffa.points(p2) == 2
                        && ffa.points(p4) == 1
                        && ffa.points(p3) == 0,
                "FFA Round 1 cumulative points mismatch");

        // Underdog detection: bottom half returns true, top returns false
        check(ffa.isUnderdog(p3) && ffa.isUnderdog(p4), "Bottom half must be underdogs");
        check(!ffa.isUnderdog(p1) && !ffa.isUnderdog(p2), "Top half must not be underdogs");

        // Round 2 bounty leader and claim
        ffa.startRound(players);
        check(p1.equals(ffa.bountyLeader()), "p1 must become bounty leader in Round 2");
        int p3BeforeBounty = ffa.points(p3);
        check(ffa.recordKill(p3, p1), "Killing bounty leader must return true");
        check(ffa.points(p3) == p3BeforeBounty + 1, "Killing bounty leader grants +1 bounty point");

        // Verify per-round kill point cap (+1 at 2 kills, +2 at 4 kills, capped at +2 at 6 kills)
        UUID k = UUID.randomUUID();
        UUID v = UUID.randomUUID();
        RoundsStandings killCap = new RoundsStandings(List.of(k, v), RoundsMode.GROUP);
        killCap.startRound(List.of(k, v));
        killCap.recordKill(k, v);
        killCap.recordKill(k, v);
        check(killCap.points(k) == 1, "2 kills award +1 kill point");
        killCap.recordKill(k, v);
        killCap.recordKill(k, v);
        check(killCap.points(k) == 2, "4 kills award +2 kill points");
        killCap.recordKill(k, v);
        killCap.recordKill(k, v);
        check(killCap.points(k) == 2, "6 kills remain capped at +2 kill points per round");

        // Duel mode: bounty always null, kill points disabled, hasDuelWinner at 2 wins
        UUID d1 = UUID.randomUUID();
        UUID d2 = UUID.randomUUID();
        List<UUID> duelPlayers = List.of(d1, d2);
        RoundsStandings duel = new RoundsStandings(duelPlayers, RoundsMode.DUEL);
        duel.startRound(duelPlayers);
        check(duel.bountyLeader() == null, "Duel bounty leader must be null in Round 1");
        check(!duel.recordKill(d1, d2), "Duel kill returns false for bounty");
        check(!duel.recordKill(d1, d2), "Duel kill returns false for bounty");
        check(duel.points(d1) == 0, "Kill points must be disabled in Duel mode");
        duel.recordElimination(d2);
        duel.finishRound(List.of(d1));
        check(!duel.hasDuelWinner(1), "1 win must not end Duel");

        duel.startRound(duelPlayers);
        check(duel.bountyLeader() == null, "Duel bounty leader must remain null in Round 2+");
        duel.recordElimination(d2);
        duel.finishRound(List.of(d1));
        check(duel.wins(d1) == 2 && duel.hasDuelWinner(2), "2 round wins triggers hasDuelWinner");
    }

    private static void fighterState() {
        RoundsFighterState state = new RoundsFighterState(UUID.randomUUID());
        state.setCooldown(RoundsCard.AIR_METEOR, 1_000L, 10_000L, 0.0, false);
        state.setCooldown(RoundsCard.POS_SHIFT_PARRY, 1_000L, 8_500L, 0.0, true);
        state.setCooldown(RoundsCard.META_TIME_ANCHOR, 1_000L, 18_000L, 0.0, true);
        state.setCooldown(RoundsCard.PHY_QUANTUM_SWAP, 1_000L, 12_000L, 0.0, true);

        state.reduceNonProtectedCooldowns(3_000L);
        check(
                state.remainingMs(RoundsCard.AIR_METEOR, 1_000L) == 7_000L,
                "Normal cooldown must be reduced by 3000ms");
        check(
                state.remainingMs(RoundsCard.POS_SHIFT_PARRY, 1_000L) == 8_500L,
                "POS_SHIFT_PARRY protected cooldown must not be reduced");
        check(
                state.remainingMs(RoundsCard.META_TIME_ANCHOR, 1_000L) == 18_000L,
                "META_TIME_ANCHOR protected cooldown must not be reduced");
        check(
                state.remainingMs(RoundsCard.PHY_QUANTUM_SWAP, 1_000L) == 12_000L,
                "PHY_QUANTUM_SWAP protected cooldown must not be reduced");

        // Control (4s) and Darkness (6s) immunity windows
        check(state.canControl(1_000L), "Control initially available");
        state.markControlled(1_000L);
        check(!state.canControl(4_999L), "Control immunity must hold for 4000ms");
        check(state.canControl(5_000L), "Control immunity expires at 4000ms");

        check(state.canDarken(1_000L), "Darkness initially available");
        state.markDarkened(1_000L);
        check(!state.canDarken(6_999L), "Darkness immunity must hold for 6000ms");
        check(state.canDarken(7_000L), "Darkness immunity expires at 6000ms");

        // healthLostInLast over 3.5s window
        Location pos = new Location(null, 0.5, 80.0, 0.5);
        state.recordHistory(1_000L, pos, 20.0);
        state.recordHistory(2_000L, pos, 18.0);
        state.recordHistory(3_500L, pos, 14.5);
        checkApprox(
                state.healthLostInLast(5_000L, 3_500L, 12.5),
                5.5,
                "healthLostInLast must ignore points outside 3.5s window and return 18.0 - 12.5");
        checkApprox(
                state.healthLostInLast(5_000L, 3_500L, 20.0),
                0.0,
                "healthLostInLast must clamp to 0.0 when current HP exceeds window peak");

        // invulnerableNoAttack 800ms window
        state.invulnNoAttackUntilMs = 10_800L;
        check(state.invulnerableNoAttack(10_000L), "Invulnerable at start of 800ms window");
        check(state.invulnerableNoAttack(10_799L), "Invulnerable just before 800ms ends");
        check(!state.invulnerableNoAttack(10_800L), "Invulnerability expires at 800ms");
    }

    private static void checkApprox(double actual, double expected, String message) {
        if (Math.abs(actual - expected) > EPS) {
            throw new AssertionError(message + " (expected " + expected + ", got " + actual + ")");
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
