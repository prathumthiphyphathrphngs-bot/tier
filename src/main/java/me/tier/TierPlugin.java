package me.tier;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class TierPlugin extends JavaPlugin implements Listener {
    // เรียงจากสูงสุดไปต่ำสุด
    private static final List<String> TIERS = List.of(
            "HT1", "LT1", "HT2", "LT2", "HT3", "LT3", "HT4", "LT4", "HT5", "LT5");
    // แชตทำงานคนละเธรด จึงเก็บเทียสูงสุดไว้ใน map ที่ปลอดภัย
    private final Map<UUID, String> best = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getOnlinePlayers().forEach(this::refresh);
    }

    private Component prefix(String tier) {
        NamedTextColor color = switch (tier.charAt(2)) {
            case '1' -> NamedTextColor.RED;
            case '2' -> NamedTextColor.GOLD;
            case '3' -> NamedTextColor.YELLOW;
            case '4' -> NamedTextColor.GREEN;
            default -> NamedTextColor.GRAY;
        };
        return Component.text("[" + tier + "] ", color);
    }

    private void refresh(Player p) {
        String path = "players." + p.getUniqueId() + ".";
        String top = null;
        for (String mode : getConfig().getStringList("modes")) {
            String t = getConfig().getString(path + mode);
            if (t != null && TIERS.contains(t) && (top == null || TIERS.indexOf(t) < TIERS.indexOf(top))) top = t;
        }
        // ผู้เล่นปิดการแสดงเทียของตัวเองไว้
        if (getConfig().getBoolean("hidden." + p.getUniqueId())) top = null;
        updateNameTag(p, top);
        if (top == null) {
            best.remove(p.getUniqueId());
            p.playerListName(null);
        } else {
            best.put(p.getUniqueId(), top);
            p.playerListName(prefix(top).append(Component.text(p.getName(), NamedTextColor.WHITE)));
        }
    }

    // ป้ายชื่อเหนือหัวใช้ prefix ของ Team ใน scoreboard หลัก
    private void updateNameTag(Player p, String tier) {
        Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        Team old = board.getEntryTeam(p.getName());
        if (old != null && old.getName().startsWith("tier_")) old.removeEntry(p.getName());
        if (tier == null) return;
        String id = "tier_" + TIERS.indexOf(tier);
        Team team = board.getTeam(id);
        if (team == null) team = board.registerNewTeam(id);
        team.prefix(prefix(tier));
        team.addEntry(p.getName());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        refresh(e.getPlayer());
    }

    @EventHandler
    public void onChat(AsyncChatEvent e) {
        String tier = best.get(e.getPlayer().getUniqueId());
        if (tier == null) return;
        e.renderer((source, name, message, viewer) -> prefix(tier)
                .append(name.colorIfAbsent(NamedTextColor.WHITE))
                .append(Component.text(": ", NamedTextColor.GRAY))
                .append(message));
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        // toggle ใช้ได้ทุกคน คำสั่งอื่นเฉพาะ OP
        boolean toggle = a.length == 1 && a[0].equalsIgnoreCase("toggle");
        if (!toggle && !s.hasPermission("tier.admin")) {
            s.sendMessage("§cคุณไม่มีสิทธิ์ใช้คำสั่งนี้");
            return true;
        }
        if (toggle) {
            if (!(s instanceof Player player)) {
                s.sendMessage("§cใช้ได้เฉพาะผู้เล่นในเกม");
                return true;
            }
            String key = "hidden." + player.getUniqueId();
            boolean hide = !getConfig().getBoolean(key);
            getConfig().set(key, hide ? true : null);
            saveConfig();
            refresh(player);
            s.sendMessage(hide ? "§eปิดการแสดงเทียแล้ว" : "§aเปิดการแสดงเทียแล้ว");
            return true;
        }
        if (a.length == 1) {
            OfflinePlayer p = find(s, a[0]);
            if (p == null) return true;
            s.sendMessage("§eเทียของ " + p.getName());
            for (String mode : getConfig().getStringList("modes")) {
                s.sendMessage(" " + mode + ": " + getConfig().getString("players." + p.getUniqueId() + "." + mode, "-"));
            }
            return true;
        }
        boolean set = a.length == 4 && a[0].equalsIgnoreCase("set");
        boolean remove = a.length == 3 && a[0].equalsIgnoreCase("remove");
        if (!set && !remove) return false;
        OfflinePlayer p = find(s, a[1]);
        if (p == null) return true;
        String mode = a[2].toLowerCase(Locale.ROOT);
        if (!getConfig().getStringList("modes").contains(mode)) {
            s.sendMessage("§cโหมดที่มี: " + String.join(", ", getConfig().getStringList("modes")));
            return true;
        }
        String tier = set ? a[3].toUpperCase(Locale.ROOT) : null;
        if (set && !TIERS.contains(tier)) {
            s.sendMessage("§cเทียที่มี: " + String.join(", ", TIERS));
            return true;
        }
        getConfig().set("players." + p.getUniqueId() + "." + mode, tier);
        saveConfig();
        if (p.getPlayer() != null) refresh(p.getPlayer());
        s.sendMessage("§aบันทึกแล้ว");
        return true;
    }

    private OfflinePlayer find(CommandSender s, String name) {
        OfflinePlayer p = Bukkit.getPlayerExact(name);
        if (p == null) p = Bukkit.getOfflinePlayerIfCached(name);
        if (p == null) s.sendMessage("§cไม่พบผู้เล่น (ต้องเคยเข้าเซิร์ฟเวอร์มาก่อน)");
        return p;
    }
}
