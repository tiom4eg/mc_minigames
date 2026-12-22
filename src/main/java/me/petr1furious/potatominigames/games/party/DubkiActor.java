package me.petr1furious.potatominigames.games.party;

import static me.petr1furious.potatominigames.games.party.DubkiNetwork.*;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;

/** One moving prop at a time. The client interpolates all of its pieces together. */
final class DubkiActor {
    private final Plugin plugin;
    private final List<Entity> pieces = new ArrayList<>();
    private Interaction button;
    private final Map<String, TextDisplay> plaques = new HashMap<>();
    private final Map<UUID, String> shown = new HashMap<>();
    private Location last;
    private Event kind;
    private int variant;

    DubkiActor(Plugin plugin) {
        this.plugin = plugin;
    }

    void show(Event event, Location pos, Point facing, int variant, Collection<Player> viewers) {
        pos.setYaw((float) Math.toDegrees(Math.atan2(-facing.x(), facing.z())));
        if (kind != event) clear();
        if (kind == null || this.variant != variant) {
            // Keep the same clickable entity when a button changes colour mid-click.
            if (kind != null) {
                pieces.forEach(Entity::remove);
                pieces.clear();
            }
            kind = event;
            this.variant = variant;
            var model =
                    switch (event) {
                        case RKN -> DubkiModel.van();
                        case DEAN -> DubkiModel.dean();
                        case AD -> DubkiModel.ad(variant != 0);
                        case GOOSE -> DubkiModel.goose();
                        case BIN -> DubkiModel.bin();
                        case COOKIE -> DubkiModel.cookie();
                        case PARCEL -> DubkiModel.parcel();
                        case DERBY -> DubkiModel.roach(variant == 0);
                        case CAMERA -> DubkiModel.camera();
                        case LETTER -> DubkiModel.letter();
                        case PRESS -> DubkiModel.roller();
                        case NOODLES -> DubkiModel.noodles();
                        case BUTTON -> DubkiModel.button(variant);
                        default -> throw new IllegalArgumentException();
                    };
            boolean billboard =
                    kind == Event.AD
                            || kind == Event.COOKIE
                            || kind == Event.CAMERA
                            || kind == Event.LETTER;
            for (var part : model) pieces.add(block(pos, part, billboard));
            if (button == null
                    && (kind == Event.AD
                            || kind == Event.COOKIE
                            || kind == Event.LETTER
                            || kind == Event.BUTTON)) {
                button =
                        pos.getWorld()
                                .spawn(
                                        pos,
                                        Interaction.class,
                                        hit -> {
                                            hit.setInteractionWidth(
                                                    kind == Event.BUTTON ? 2.8f : 2.2f);
                                            hit.setInteractionHeight(
                                                    switch (kind) {
                                                        case BUTTON -> 1.6f;
                                                        case LETTER -> 1.85f;
                                                        case COOKIE -> 2.2f;
                                                        default -> 2.85f;
                                                    });
                                            hit.setResponsive(false);
                                            hit.setPersistent(false);
                                        });
            }
            if (kind == Event.RKN) {
                for (var locale : DubkiEffects.LOCALES) plate(pos, locale);
            }
        } else if (!pos.equals(last)) for (var d : pieces) d.teleport(pos);
        if (button != null && last != null && !pos.equals(last)) button.teleport(pos);
        last = pos;
        if (!plaques.isEmpty())
            for (var viewer : viewers) {
                if (!pos.getWorld().equals(viewer.getWorld())) continue;
                String lang = I18n.language(viewer.locale());
                String prev = shown.put(viewer.getUniqueId(), lang);
                if (lang.equals(prev)) continue;
                if (prev != null) viewer.hideEntity(plugin, plaques.get(prev));
                viewer.showEntity(plugin, plaques.get(lang));
            }
    }

    private void plate(Location pos, Locale locale) {
        var plate =
                pos.getWorld()
                        .spawn(
                                pos,
                                TextDisplay.class,
                                d -> {
                                    setup(d);
                                    d.setVisibleByDefault(false);
                                    d.setBackgroundColor(Color.fromARGB(255, 245, 245, 245));
                                    d.setBillboard(Display.Billboard.VERTICAL);
                                    d.text(
                                            I18n.render(
                                                    DubkiHud.tr("van")
                                                            .color(NamedTextColor.BLACK)
                                                            .decorate(TextDecoration.BOLD),
                                                    locale));
                                    d.setTransformation(
                                            new Transformation(
                                                    new Vector3f(0, 3.55f, 0),
                                                    new Quaternionf(),
                                                    new Vector3f(2.35f),
                                                    new Quaternionf()));
                                });
        plaques.put(locale.getLanguage(), plate);
        pieces.add(plate);
    }

    static BlockDisplay block(Location pos, DubkiModel.Part part, boolean faceViewer) {
        var scale = new Vector3f((float) part.width(), (float) part.height(), (float) part.depth());
        var rotation = new Quaternionf().rotateZ((float) part.roll());
        var offset =
                new Vector3f(scale)
                        .mul(-.5f)
                        .rotate(rotation)
                        .add((float) part.x(), (float) part.y(), (float) part.z());
        return pos.getWorld()
                .spawn(
                        pos,
                        BlockDisplay.class,
                        d -> {
                            setup(d);
                            if (faceViewer) d.setBillboard(Display.Billboard.VERTICAL);
                            d.setBlock(part.tile().createBlockData());
                            d.setTransformation(
                                    new Transformation(offset, rotation, scale, new Quaternionf()));
                        });
    }

    private static void setup(Display d) {
        d.setTeleportDuration(STEP);
        d.setPersistent(false);
        d.setBrightness(new Display.Brightness(15, 15));
    }

    boolean isButton(Entity entity) {
        return button != null && button.equals(entity);
    }

    void clear() {
        if (button != null) button.remove();
        button = null;
        kind = null;
        last = null;
        pieces.forEach(Entity::remove);
        pieces.clear();
        plaques.clear();
        shown.clear();
    }
}
