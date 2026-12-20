package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.PartyScoringCheck.check;

import me.petr1furious.potatominigames.core.game.*;

import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.Event;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.world.LootGenerateEvent;

import java.lang.reflect.*;
import java.util.*;

public final class PartyRoutingCheck {
    public static void main(String[] args) {
        Route route = new Route();
        List<Event> calls = new ArrayList<>();
        Player p =
                (Player)
                        Proxy.newProxyInstance(
                                Player.class.getClassLoader(),
                                new Class[] {Player.class},
                                (o, m, a) ->
                                        switch (m.getName()) {
                                            case "getUniqueId" -> new UUID(0, 1);
                                            case "getName" -> "Test";
                                            default -> throw new AssertionError(m.getName());
                                        });
        route.active = session(calls);
        var move =
                new PlayerMoveEvent(p, new Location(null, 0, 81, 0), new Location(null, 1, 81, 0));
        var drops = new BlockDropItemEvent(null, null, p, List.of());
        var loot = new LootGenerateEvent(null, p, null, null, null, List.of(), false);
        route.onPlayerMove(move);
        route.onBlockDrops(drops);
        route.onLootGenerate(loot);
        check(
                calls.equals(List.of(move, drops, loot))
                        && !drops.isCancelled()
                        && !loot.isCancelled(),
                "Routes block drops and loot generation to the active round");
        route.active = null;
        var between =
                new PlayerMoveEvent(p, new Location(null, 0, 81, 0), new Location(null, 1, 81, 0));
        route.onPlayerMove(between);
        route.onBlockDrops(drops);
        route.onLootGenerate(loot);
        check(
                between.isCancelled()
                        && drops.isCancelled()
                        && loot.isCancelled()
                        && calls.size() == 3,
                "Protects intermission without invoking old round");
        List<Event> nextCalls = new ArrayList<>();
        route.active = session(nextCalls);
        route.onPlayerMove(
                new PlayerMoveEvent(p, new Location(null, 0, 81, 0), new Location(null, 1, 81, 0)));
        check(nextCalls.size() == 1 && calls.size() == 3, "New round receives events");
        // Every GameSession event callback must have an explicit forwarding boundary.
        for (Method method : GameSession.class.getDeclaredMethods())
            if (method.getParameterCount() == 1
                    && method.getParameterTypes()[0].getSimpleName().endsWith("Event")) {
                try {
                    PartyRoundForwarder.class.getDeclaredMethod(
                            method.getName(), method.getParameterTypes());
                } catch (NoSuchMethodException e) {
                    throw new AssertionError("Unrouted event: " + method.getName());
                }
            }
        System.out.println("Party event routing passed");
    }

    static GameSession session(List<Event> calls) {
        return new GameSession() {
            public void onStart() {}

            public void onPlayerMove(PlayerMoveEvent e) {
                calls.add(e);
            }

            public void onBlockDrops(BlockDropItemEvent e) {
                calls.add(e);
            }

            public void onLootGenerate(LootGenerateEvent e) {
                calls.add(e);
            }
        };
    }

    static final class Route extends PartyRoundForwarder {
        GameSession active;

        protected GameSession delegate() {
            return active;
        }

        public void onStart() {}
    }
}
