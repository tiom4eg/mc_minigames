package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** A solid-looking, passable beat, visible even with particles disabled. */
final class DubkiBass {
    private static final int SEGMENTS = 32;
    private static final int KEYFRAME = 4;
    private final Location center;
    private final List<BlockDisplay> band = new ArrayList<>(SEGMENTS);

    DubkiBass(Location center) {
        this.center = center;
    }

    void update(DubkiNetwork net, Collection<Player> audience) {
        if (net.event() != Event.BASS || net.done()) {
            clear();
            return;
        }
        int age = net.volleyAge();
        boolean first = net.wave() == 0;
        if (age == 0) {
            clear();
            for (int i = 0; i < SEGMENTS; i++) {
                int index = i;
                band.add(
                        center.getWorld()
                                .spawn(
                                        center,
                                        BlockDisplay.class,
                                        d -> {
                                            d.setPersistent(false);
                                            d.setBrightness(new Display.Brightness(15, 15));
                                            boolean accent = index % 4 == 0;
                                            var color =
                                                    first
                                                            ? Material.MAGENTA_CONCRETE
                                                            : Material.LIGHT_BLUE_CONCRETE;
                                            d.setBlock(
                                                    (accent ? Material.SEA_LANTERN : color)
                                                            .createBlockData());
                                            d.setGlowing(true);
                                            d.setGlowColorOverride(
                                                    first ? Color.FUCHSIA : Color.AQUA);
                                            d.setTransformation(segment(index, 2.25, .75f));
                                        }));
            }
        } else if (age == 1) {
            move(.4, .28f, STEP);
        } else if ((age - BASS_CHARGE) % KEYFRAME == 0) {
            // Interpolate ahead, so the visible front arrives on the damage sample.
            int next = Math.min(VOLLEY - 1, age + KEYFRAME);
            move(waveRadius(next), age % 8 == BASS_CHARGE ? .48f : .36f, (next - age) * STEP);
        }

        if (age <= BASS_CHARGE) {
            PartySounds.play(audience, Sound.BLOCK_NOTE_BLOCK_HAT, .88f, .8f + age * .45f);
            center.getWorld()
                    .spawnParticle(
                            Particle.NOTE, center.clone().add(0, 1.3, 0), 9, .85, .35, .85, 0);
        } else {
            if (age == BASS_CHARGE + 1) {
                center.getWorld()
                        .spawnParticle(Particle.SONIC_BOOM, center.clone().add(0, 1, 0), 1);
                center.getWorld()
                        .spawnParticle(Particle.ELECTRIC_SPARK, center, 48, .6, .2, .6, .24);
                PartySounds.play(audience, Sound.ENTITY_GENERIC_EXPLODE, .46f, .64f);
                PartySounds.play(
                        audience, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, 1f, first ? .67f : .5f);
            }
            if (age == BASS_CHARGE + 1 || age == 8 || age == 11 || age == 16) {
                PartySounds.play(audience, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1f, .66f);
                PartySounds.play(
                        audience,
                        Sound.BLOCK_NOTE_BLOCK_BASS,
                        1f,
                        age == 11 ? 1.12f : first ? .75f : .56f);
            }
            DubkiEffects.ring(
                    center.clone().add(0, .58, 0),
                    waveRadius(age),
                    SEGMENTS,
                    first ? Color.FUCHSIA : Color.AQUA);
        }
    }

    private void move(double radius, float height, int ticks) {
        for (int i = 0; i < band.size(); i++) {
            var display = band.get(i);
            display.setInterpolationDuration(ticks);
            display.setTransformation(segment(i, radius, height));
            display.setInterpolationDelay(0);
        }
    }

    private static Transformation segment(int index, double radius, float height) {
        // Each box runs tangent to the wave. Its outside corners meet the next two boxes.
        var rotation = new Quaternionf().rotateY((float) (index * 2 * Math.PI / SEGMENTS));
        float depth = 1.5f;
        float width = (float) (2 * (radius + depth / 2) * Math.tan(Math.PI / SEGMENTS));
        var offset = new Vector3f(-width / 2, .07f, (float) radius - depth / 2).rotate(rotation);
        float top = height + (index % 4 == 0 ? .12f : index % 2 * .035f);
        return new Transformation(
                offset, rotation, new Vector3f(width, top, depth), new Quaternionf());
    }

    static void jump(Player player) {
        PartyText.showTitle(
                player,
                Title.title(
                        Component.empty(),
                        DubkiHud.tr("bass.jump")
                                .color(NamedTextColor.YELLOW)
                                .decorate(TextDecoration.BOLD),
                        Title.Times.times(
                                Duration.ZERO, Duration.ofMillis(400), Duration.ofMillis(100))));
        player.playSound(player, Sound.BLOCK_NOTE_BLOCK_PLING, .93f, 1.74f);
    }

    void clear() {
        band.forEach(Entity::remove);
        band.clear();
    }
}
