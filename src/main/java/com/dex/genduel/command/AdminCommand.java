package com.dex.genduel.command;

import com.dex.genduel.GenDuelPlugin;
import com.dex.genduel.arena.Arena;
import com.dex.genduel.arena.Arenas;
import com.dex.genduel.duel.Match;
import com.dex.genduel.util.Text;
import com.dex.genduel.util.Times;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /genduel: arenas, running matches, stop, reload. Staff texts live here (not in messages.yml). */
public final class AdminCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBS = List.of("help", "reload", "matches", "stop", "arena");
    private static final List<String> ARENA_SUBS = List.of("list", "info", "tp", "create", "delete", "pos1", "pos2",
            "spawn1", "spawn2", "spec", "enable", "disable", "name");

    private final GenDuelPlugin plugin;

    public AdminCommand(GenDuelPlugin plugin) {
        this.plugin = plugin;
    }

    private void say(CommandSender s, String m) {
        s.sendMessage(Text.color(plugin.messages().prefix() + m));
    }

    private void help(CommandSender s) {
        for (String l : List.of(
                "&#FFD166GenDuel admin",
                "&f/genduel matches &7- các trận đang diễn ra",
                "&f/genduel stop <khu|người chơi> &7- dừng trận (không tính kết quả)",
                "&f/genduel reload &7- tải lại config, messages, arenas",
                "&f/genduel arena list &7- danh sách khu",
                "&f/genduel arena info|tp <khu>",
                "&f/genduel arena create <khu> &7- tạo khu mới (world đang đứng)",
                "&f/genduel arena pos1|pos2 <khu> &7- góc vùng = block đang đứng",
                "&f/genduel arena spawn1|spawn2|spec <khu> &7- điểm = chỗ đứng + hướng nhìn",
                "&f/genduel arena enable|disable <khu>",
                "&f/genduel arena name <khu> <tên hiển thị>",
                "&f/genduel arena delete <khu>")) {
            s.sendMessage(Text.color(l));
        }
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (a.length == 0) {
            help(s);
            return true;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> {
                plugin.reloadAll();
                say(s, "&#7CFC9A✔ Đã tải lại config.yml, messages.yml, arenas.yml");
            }
            case "matches" -> {
                int n = 0;
                for (Match m : plugin.duels().matches()) {
                    n++;
                    s.sendMessage(Text.color("&7- &f" + m.arena().name() + "&7: &f" + m.nameA() + " &7vs &f" + m.nameB()
                            + " &8(" + m.state().name().toLowerCase(Locale.ROOT) + (m.state() == Match.State.FIGHT
                            ? ", còn " + Times.clock(m.secondsLeft()) : "") + ")"));
                }
                if (n == 0) say(s, "&7Không có trận nào");
            }
            case "stop" -> {
                if (a.length < 2) {
                    say(s, "&#FF6B6B✘ /genduel stop <khu|người chơi>");
                    return true;
                }
                Match found = null;
                for (Match m : plugin.duels().matches()) {
                    if (m.arena().id().equalsIgnoreCase(a[1]) || m.nameA().equalsIgnoreCase(a[1])
                            || m.nameB().equalsIgnoreCase(a[1])) found = m;
                }
                if (found == null) {
                    say(s, "&#FF6B6B✘ Không có trận nào ở khu / của người chơi đó");
                    return true;
                }
                plugin.duels().stop(found);
                say(s, "&#7CFC9A✔ Đã dừng trận tại " + found.arena().name());
            }
            case "arena" -> arena(s, a);
            default -> help(s);
        }
        return true;
    }

    private void arena(CommandSender s, String[] a) {
        Arenas arenas = plugin.arenas();
        String sub = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "list";
        if (sub.equals("list")) {
            for (Arena ar : arenas.all()) {
                String st = !ar.enabled() ? "&8tắt" : !ar.ready() ? "&#FF6B6Bthiếu: " + ar.missing()
                        : plugin.duels().arenaBusy(ar) ? "&#FFD166đang có trận" : "&#7CFC9Atrống";
                s.sendMessage(Text.color("&7- &f" + ar.id() + " &7(" + ar.name() + "&7) " + st));
            }
            if (arenas.all().isEmpty()) say(s, "&7Chưa có khu nào");
            return;
        }
        if (a.length < 3) {
            say(s, "&#FF6B6B✘ /genduel arena " + sub + " <khu>");
            return;
        }
        String id = a[2];
        if (sub.equals("create")) {
            if (!(s instanceof Player p)) {
                say(s, "&#FF6B6B✘ Chỉ dùng trong game");
                return;
            }
            if (arenas.get(id) != null) {
                say(s, "&#FF6B6B✘ Khu " + id + " đã có");
                return;
            }
            arenas.create(id, p.getWorld().getName());
            say(s, "&#7CFC9A✔ Đã tạo khu " + id + "&#7CFC9A. Tiếp: pos1, pos2, spawn1, spawn2, spec");
            return;
        }
        Arena ar = arenas.get(id);
        if (ar == null) {
            say(s, "&#FF6B6B✘ Không có khu " + id);
            return;
        }
        boolean busy = plugin.duels().arenaBusy(ar);
        switch (sub) {
            case "info" -> {
                s.sendMessage(Text.color("&#FFD166" + ar.id() + " &7(" + ar.name() + "&7) world &f" + ar.worldName()
                        + "&7, " + (ar.enabled() ? "bật" : "tắt") + ", " + (ar.ready() ? "sẵn sàng" : "thiếu: " + ar.missing())
                        + (busy ? ", đang có trận" : "")));
            }
            case "tp" -> {
                Location l = ar.spec();
                if (!(s instanceof Player p) || l == null) {
                    say(s, "&#FF6B6B✘ Khu chưa có spec hoặc không ở trong game");
                    return;
                }
                p.teleport(l);
            }
            case "delete" -> {
                if (busy) {
                    say(s, "&#FF6B6B✘ Khu đang có trận, dừng trận trước");
                    return;
                }
                arenas.delete(ar);
                say(s, "&#7CFC9A✔ Đã xoá khu " + ar.id());
            }
            case "enable", "disable" -> {
                arenas.setEnabled(ar, sub.equals("enable"));
                say(s, "&#7CFC9A✔ Khu " + ar.id() + (sub.equals("enable") ? " đã bật" : " đã tắt (trận đang đánh vẫn tiếp tục)"));
            }
            case "name" -> {
                if (a.length < 4) {
                    say(s, "&#FF6B6B✘ /genduel arena name <khu> <tên hiển thị>");
                    return;
                }
                arenas.rename(ar, String.join(" ", java.util.Arrays.copyOfRange(a, 3, a.length)));
                say(s, "&#7CFC9A✔ Đã đổi tên khu " + ar.id());
            }
            case "pos1", "pos2", "spawn1", "spawn2", "spec" -> {
                if (!(s instanceof Player p)) {
                    say(s, "&#FF6B6B✘ Chỉ dùng trong game");
                    return;
                }
                if (busy) {
                    say(s, "&#FF6B6B✘ Khu đang có trận, dừng trận trước");
                    return;
                }
                if (sub.startsWith("pos")) arenas.setCorner(ar, sub.equals("pos1"), p.getLocation());
                else arenas.setPoint(ar, sub, p.getLocation());
                say(s, "&#7CFC9A✔ Đã đặt " + sub + " cho khu " + ar.id()
                        + (ar.ready() ? "" : " &7(còn thiếu: " + ar.missing() + ")"));
            }
            default -> help(s);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> opts = new ArrayList<>();
        if (a.length == 1) opts.addAll(SUBS);
        else if (a.length == 2 && a[0].equalsIgnoreCase("arena")) opts.addAll(ARENA_SUBS);
        else if (a.length == 2 && a[0].equalsIgnoreCase("stop")) {
            for (Match m : plugin.duels().matches()) {
                opts.add(m.arena().id());
                opts.add(m.nameA());
                opts.add(m.nameB());
            }
        } else if (a.length == 3 && a[0].equalsIgnoreCase("arena") && !a[1].equalsIgnoreCase("create")) {
            for (Arena ar : plugin.arenas().all()) opts.add(ar.id());
        }
        String pre = a[a.length - 1].toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String o : opts) if (o.toLowerCase(Locale.ROOT).startsWith(pre)) out.add(o);
        return out;
    }
}
