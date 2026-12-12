package me.petr1furious.potatominigames.games.pubg;

import io.papermc.paper.entity.TeleportFlag;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A single flyover. Dismounting a seat is the vanilla sneak input, including on mobile. */
final class PubgPlane {
    private record Seat(Interaction mount, int index) {}

    private final Map<UUID, Seat> seats = new LinkedHashMap<>();
    private final List<BlockDisplay> hull = new ArrayList<>();
    private final Location start;
    private final double distance;

    PubgPlane(Location center, int radius, int altitude, boolean eastbound) {
        distance = (eastbound ? 1 : -1) * radius * 1.5;
        start = center.clone().add(-distance / 2, altitude, 0);
        part(Material.LIGHT_GRAY_CONCRETE, -5, -1.2f, -1.5f, 10, 1.2f, 3);
        part(Material.GRAY_CONCRETE, -1.5f, -1.45f, -7, 3, .45f, 14);
        part(Material.YELLOW_CONCRETE, eastbound ? -5 : 3.5f, -.8f, -3.2f, 1.5f, .5f, 6.4f);
        part(Material.YELLOW_CONCRETE, eastbound ? -5 : 4, -.4f, -.25f, 1, 1.4f, .5f);
        part(Material.CYAN_STAINED_GLASS, eastbound ? 4 : -5, -.2f, -1, 1, 1, 2);
    }

    private void part(Material material, float x, float y, float z, float w, float h, float d) {
        hull.add(
                start.getWorld()
                        .spawn(
                                start,
                                BlockDisplay.class,
                                display -> {
                                    display.setPersistent(false);
                                    display.setBlock(material.createBlockData());
                                    display.setTransformationMatrix(
                                            new Matrix4f().translate(x, y, z).scale(w, h, d));
                                    display.setTeleportDuration(2);
                                    display.setViewRange(2);
                                }));
    }

    void board(Player player, int index) {
        Location at = seatAt(start, index);
        at.setDirection(new Vector(Math.signum(distance), -.2, 0));
        if (!player.teleport(at)) throw new IllegalStateException("PUBG boarding teleport failed");
        Interaction mount =
                at.getWorld()
                        .spawn(
                                at,
                                Interaction.class,
                                entity -> {
                                    entity.setPersistent(false);
                                    entity.setGravity(false);
                                    entity.setInvulnerable(true);
                                    entity.setInteractionWidth(0);
                                    entity.setInteractionHeight(0);
                                });
        seats.put(player.getUniqueId(), new Seat(mount, index));
        if (!mount.addPassenger(player)) throw new IllegalStateException("PUBG boarding failed");
    }

    boolean aboard(Player player) {
        Seat seat = seats.get(player.getUniqueId());
        return seat != null && seat.mount().equals(player.getVehicle());
    }

    private Location seatAt(Location origin, int index) {
        return origin.clone().add((index % 8 - 3.5) * 1.05, .1, index < 8 ? -.7 : .7);
    }

    void move(double fraction) {
        Location origin = start.clone().add(distance * fraction, 0, 0);
        for (BlockDisplay part : hull) part.teleport(origin);
        for (Seat seat : seats.values()) {
            seat.mount()
                    .teleport(
                            seatAt(origin, seat.index()),
                            TeleportFlag.EntityState.RETAIN_PASSENGERS);
        }
    }

    boolean removeSeat(UUID id) {
        Seat seat = seats.remove(id);
        if (seat == null) return false;
        seat.mount().eject();
        seat.mount().remove();
        return true;
    }

    void close() {
        for (UUID id : List.copyOf(seats.keySet())) removeSeat(id);
        hull.forEach(BlockDisplay::remove);
        hull.clear();
    }
}
