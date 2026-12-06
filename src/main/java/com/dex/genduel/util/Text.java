package com.dex.genduel.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Colours {@code &} codes and {@code &#RRGGBB}, fills {@code %key%} placeholders. */
public final class Text {

    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final LegacyComponentSerializer SECTION = LegacyComponentSerializer.builder()
            .character('§').hexColors().useUnusualXRepeatedCharacterHexFormat().build();

    private Text() {
    }

    public static String color(String s) {
        if (s == null || s.isEmpty()) return "";
        Matcher m = HEX.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            StringBuilder rep = new StringBuilder("§x");
            for (char c : m.group(1).toLowerCase(java.util.Locale.ROOT).toCharArray()) rep.append('§').append(c);
            m.appendReplacement(out, Matcher.quoteReplacement(rep.toString()));
        }
        m.appendTail(out);
        char[] b = out.toString().toCharArray();
        for (int i = 0; i < b.length - 1; i++) {
            if (b[i] == '&' && "0123456789AaBbCcDdEeFfKkLlMmNnOoRrXx".indexOf(b[i + 1]) > -1) {
                b[i] = '§';
                b[i + 1] = Character.toLowerCase(b[i + 1]);
            }
        }
        return new String(b);
    }

    public static List<String> color(List<String> lines) {
        List<String> out = new ArrayList<>(lines.size());
        for (String l : lines) out.add(color(l));
        return out;
    }

    /** A coloured line as a component (for click events). */
    public static Component component(String s) {
        return SECTION.deserialize(color(s));
    }

    /** Removes colour codes ({@code &} and {@code §}). */
    public static String strip(String s) {
        if (s == null) return "";
        return s.replaceAll("(?i)[&§]#[0-9a-f]{6}", "").replaceAll("(?i)[&§][0-9a-fk-orx]", "");
    }

    /** Replaces {@code %key%} with values: {@code fill(s, "player", name, "count", 3)}. */
    public static String fill(String s, Object... kv) {
        if (s == null) return "";
        String out = s;
        for (int i = 0; i + 1 < kv.length; i += 2) {
            out = out.replace("%" + kv[i] + "%", String.valueOf(kv[i + 1]));
        }
        return out;
    }

    public static List<String> fill(List<String> lines, Object... kv) {
        List<String> out = new ArrayList<>(lines.size());
        for (String l : lines) out.add(fill(l, kv));
        return out;
    }

    /**
     * Lines with a {@code %list%}-style placeholder expanded: a line that is exactly {@code token} is replaced by
     * {@code values} (nothing when empty).
     */
    public static List<String> expand(List<String> lines, String token, List<String> values) {
        List<String> out = new ArrayList<>();
        for (String l : lines) {
            if (l.trim().equals(token)) out.addAll(values);
            else out.add(l);
        }
        return out;
    }
}
