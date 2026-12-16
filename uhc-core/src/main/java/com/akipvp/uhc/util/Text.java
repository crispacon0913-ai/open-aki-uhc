package com.akipvp.uhc.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.ArrayList;
import java.util.List;

/** Colour helpers: text is written with &amp; codes and &amp;#RRGGBB hex colours. */
public final class Text {

    private static final LegacyComponentSerializer AMP = LegacyComponentSerializer.builder()
            .character('&').hexColors().build();

    private Text() {}

    /** Coloured component without italics (good for chat, item names and lore). */
    public static Component of(String s) {
        return AMP.deserialize(s == null ? "" : s.replace('§', '&')).decoration(TextDecoration.ITALIC, false);
    }

    public static List<Component> lore(List<String> lines) {
        List<Component> out = new ArrayList<>(lines.size());
        for (String l : lines) out.add(of(l));
        return out;
    }

    /** m:ss from ticks. */
    public static String clockTicks(long ticks) {
        long s = Math.max(0, ticks / 20);
        return String.format("%d:%02d", s / 60, s % 60);
    }
}
