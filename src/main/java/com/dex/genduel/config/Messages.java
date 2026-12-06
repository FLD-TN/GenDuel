package com.dex.genduel.config;

import com.dex.genduel.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.title.Title;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.List;

/** messages.yml: {@code %key%} placeholders; an empty message is not sent; one line = with prefix. */
public final class Messages {

    private final Yaml yml;

    public Messages(Yaml yml) {
        this.yml = yml;
    }

    public String raw(String key, Object... kv) {
        return Text.fill(yml.str(key, ""), kv);
    }

    public String prefix() {
        return yml.str("prefix", "");
    }

    public void send(CommandSender to, String key, Object... kv) {
        List<String> l = yml.list(key);
        String prefix = l.size() == 1 ? prefix() : "";
        for (String line : l) {
            if (line.isEmpty()) continue;
            to.sendMessage(Text.color(prefix + Text.fill(line, kv)));
        }
    }

    /** A multi-line text without the lines holding {@code skip} (help without the spectate lines). */
    public void sendWithout(CommandSender to, String key, List<String> skip) {
        for (String line : yml.list(key)) {
            if (line.isEmpty() || skip.stream().anyMatch(line::contains)) continue;
            to.sendMessage(Text.color(line));
        }
    }

    /** One line with prefix, as a component (for buttons appended after it). */
    public Component line(String key, Object... kv) {
        String s = raw(key, kv);
        return s.isEmpty() ? Component.empty() : Text.component(prefix() + s);
    }

    /** A clickable button running {@code command}. */
    public Component button(String key, String hoverKey, String command, Object... kv) {
        String s = raw(key, kv);
        if (s.isEmpty()) return Component.empty();
        Component c = Text.component(s).clickEvent(ClickEvent.runCommand(command));
        String hover = raw(hoverKey, kv);
        if (!hover.isEmpty()) c = c.hoverEvent(HoverEvent.showText(Text.component(hover)));
        return c;
    }

    public void title(Player p, String key, Object... kv) {
        String t = raw(key + ".title", kv);
        String s = raw(key + ".subtitle", kv);
        if (t.isEmpty() && s.isEmpty()) return;
        p.showTitle(Title.title(Text.component(t), Text.component(s),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(1500), Duration.ofMillis(300))));
    }
}
