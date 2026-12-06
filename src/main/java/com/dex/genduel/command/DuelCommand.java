package com.dex.genduel.command;

import com.dex.genduel.GenDuelPlugin;
import com.dex.genduel.duel.DuelService;
import com.dex.genduel.duel.Match;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /duel invite|accept|deny|cancel|spec|leave|toggle, /duel <player> = invite. */
public final class DuelCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBS = List.of("invite", "accept", "deny", "cancel", "spec", "leave", "surrender", "toggle", "help");

    private final GenDuelPlugin plugin;

    public DuelCommand(GenDuelPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (!(s instanceof Player p)) {
            plugin.messages().send(s, "player-only");
            return true;
        }
        DuelService d = plugin.duels();
        if (a.length == 0) {
            help(p);
            return true;
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        String arg = a.length > 1 ? a[1] : null;
        switch (sub) {
            case "help" -> help(p);
            case "leave", "quit" -> d.leaveSpec(p, true);
            case "toggle" -> d.toggle(p);
            case "surrender", "dauhang", "ff", "giveup" -> d.surrender(p);
            case "accept", "deny" -> {
                if (arg == null) {
                    // one invite: no name needed
                    List<String> from = d.inviterNames(p);
                    if (from.size() != 1) {
                        plugin.messages().send(p, "help");
                        return true;
                    }
                    arg = from.get(0);
                }
                if (sub.equals("accept")) d.accept(p, arg);
                else d.deny(p, arg);
            }
            case "invite", "cancel", "spec", "spectate" -> {
                if (arg == null) {
                    plugin.messages().send(p, "help");
                    return true;
                }
                Player t = Bukkit.getPlayerExact(arg);
                if (t == null) {
                    plugin.messages().send(p, "player-not-found", "player", arg);
                    return true;
                }
                switch (sub) {
                    case "invite" -> d.invite(p, t);
                    case "cancel" -> d.cancel(p, t);
                    default -> d.spec(p, t);
                }
            }
            default -> {
                Player t = Bukkit.getPlayerExact(a[0]);
                if (t == null) plugin.messages().send(p, "player-not-found", "player", a[0]);
                else d.invite(p, t);
            }
        }
        return true;
    }

    private void help(Player p) {
        if (plugin.duels().spectateOn()) plugin.messages().send(p, "help");
        else plugin.messages().sendWithout(p, "help", List.of("/duel spec", "/duel leave"));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            boolean spec = plugin.duels().spectateOn();
            for (String x : SUBS) if ((spec || !(x.equals("spec") || x.equals("leave"))) && x.startsWith(a[0].toLowerCase(Locale.ROOT))) out.add(x);
            return out;
        }
        if (a.length == 2 && s instanceof Player p) {
            String sub = a[0].toLowerCase(Locale.ROOT);
            String pre = a[1].toLowerCase(Locale.ROOT);
            List<String> names = new ArrayList<>();
            switch (sub) {
                case "accept", "deny" -> names.addAll(plugin.duels().inviterNames(p));
                case "spec", "spectate" -> {
                    for (Match m : plugin.duels().matches()) {
                        if (m.state() != Match.State.FIGHT) continue;
                        names.add(m.nameA());
                        names.add(m.nameB());
                    }
                }
                case "invite", "cancel" -> {
                    for (Player o : Bukkit.getOnlinePlayers()) if (!o.equals(p) && p.canSee(o)) names.add(o.getName());
                }
                default -> {
                }
            }
            for (String n : names) if (n.toLowerCase(Locale.ROOT).startsWith(pre)) out.add(n);
        }
        return out;
    }
}
