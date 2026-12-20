package me.petr1furious.potatominigames.games.party;

import me.petr1furious.potatominigames.i18n.I18n;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;

import org.bukkit.entity.Player;

/** Fit Arcade prompts to their display area after translation. */
final class PartyText {
    private PartyText() {}

    // Default font advances in GUI pixels. Reserve extra room for wide and unknown glyphs.
    static int width(String text) {
        return text.codePoints().map(PartyText::advance).sum();
    }

    private static int advance(int c) {
        if ("i!.,:;|'".indexOf(c) >= 0) return 2;
        if (" l[](){}It".indexOf(c) >= 0) return 4;
        if ("@~ЖжШшЩщЮюФфЫыМД".indexOf(c) >= 0) return 9;
        if (c < 128) return 6;
        return Character.UnicodeScript.of(c) == Character.UnicodeScript.CYRILLIC ? 7 : 10;
    }

    // Only for player-written prompts whose complete text is already in chat.
    static String preview(String text, int budget) {
        if (width(text) <= budget) return text;
        int left = budget - advance('…');
        int end = 0;
        while (end < text.length()) {
            int codePoint = text.codePointAt(end);
            left -= advance(codePoint);
            if (left < 0) break;
            end += Character.charCount(codePoint);
        }
        int space = text.lastIndexOf(' ', end);
        if (space > end * 2 / 3) end = space;
        return text.substring(0, end).stripTrailing() + "…";
    }

    private static int width(Component rendered) {
        return width(PlainTextComponentSerializer.plainText().serialize(rendered));
    }

    // Minecraft draws titles at 4x and subtitles at 2x. Keep instructions intact at 320 GUI pixels.
    static void showTitle(Player player, Title title) {
        Component main = I18n.render(title.title(), player);
        Component detail = I18n.render(title.subtitle(), player);
        if (width(main) > 72) {
            if (width(main) > 144) player.sendMessage(main);
            else {
                if (width(detail) > 0) showDetail(player, detail);
                detail = main;
            }
            main = Component.empty();
        }
        if (width(detail) > 144) {
            showDetail(player, detail);
            detail = Component.empty();
        }
        player.showTitle(Title.title(main, detail, title.times()));
    }

    private static void showDetail(Player player, Component detail) {
        if (width(detail) <= 288) player.sendActionBar(detail);
        else player.sendMessage(detail);
    }
}
