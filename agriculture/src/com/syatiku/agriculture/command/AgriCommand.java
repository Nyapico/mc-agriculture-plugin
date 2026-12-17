package com.syatiku.agriculture.command;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import com.syatiku.agriculture.AgriculturePlugin;
import com.syatiku.agriculture.crop.CropDefinition;
import com.syatiku.agriculture.level.LevelCurve;
import com.syatiku.agriculture.level.LevelManager;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * {@code /agri} コマンド。give / list / reload / level をサポートする。
 */
public final class AgriCommand implements CommandExecutor, TabCompleter {

    private static final String PERM_GIVE = "agriculture.give";
    private static final String PERM_RELOAD = "agriculture.reload";
    private static final String PERM_LEVEL_ADMIN = "agriculture.level.admin";

    private final AgriculturePlugin plugin;

    /**
     * @param plugin Agriculture プラグイン本体
     */
    public AgriCommand(AgriculturePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sendUsage(sender, label);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "give" -> handleGive(sender, label, args);
            case "list" -> handleList(sender);
            case "reload" -> handleReload(sender);
            case "level" -> handleLevel(sender, label, args);
            default -> sendUsage(sender, label);
        }
        return true;
    }

    private void sendUsage(CommandSender sender, String label) {
        sender.sendMessage(Component.text("使い方:", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("  /" + label + " give <itemId> [player] [amount]", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("  /" + label + " list", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("  /" + label + " reload", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("  /" + label + " level [player]", NamedTextColor.GRAY));
        if (sender.hasPermission(PERM_LEVEL_ADMIN)) {
            sender.sendMessage(Component.text("  /" + label + " level set|add <player> <exp>", NamedTextColor.GRAY));
        }
    }

    private void handleGive(CommandSender sender, String label, String[] args) {
        if (!sender.hasPermission(PERM_GIVE)) {
            sender.sendMessage(Component.text("権限がありません。", NamedTextColor.RED));
            return;
        }
        if (args.length < 2) {
            sender.sendMessage(Component.text("使い方: /" + label + " give <itemId> [player] [amount]",
                    NamedTextColor.RED));
            return;
        }
        String itemId = args[1];

        Player target;
        if (args.length >= 3) {
            target = Bukkit.getPlayerExact(args[2]);
            if (target == null) {
                sender.sendMessage(Component.text("プレイヤー '" + args[2] + "' が見つかりません。", NamedTextColor.RED));
                return;
            }
        } else if (sender instanceof Player self) {
            target = self;
        } else {
            sender.sendMessage(Component.text("コンソールからは対象プレイヤーを指定してください。", NamedTextColor.RED));
            return;
        }

        int amount = 1;
        if (args.length >= 4) {
            try {
                amount = Integer.parseInt(args[3]);
            } catch (NumberFormatException e) {
                sender.sendMessage(Component.text("個数 '" + args[3] + "' は数値ではありません。", NamedTextColor.RED));
                return;
            }
            if (amount < 1 || amount > 64 * 36) {
                sender.sendMessage(Component.text("個数は 1〜2304 の範囲で指定してください。", NamedTextColor.RED));
                return;
            }
        }

        ItemStack stack = plugin.itemRegistry().createItem(itemId, amount);
        if (stack == null) {
            sender.sendMessage(Component.text("アイテム '" + itemId + "' は存在しません。/" + label
                    + " list で確認してください。", NamedTextColor.RED));
            return;
        }

        for (ItemStack leftover : target.getInventory().addItem(stack).values()) {
            // addItem の残りは最大スタック数を超えた単一 ItemStack になりうるため分割する
            int remaining = leftover.getAmount();
            int maxStack = Math.max(1, leftover.getMaxStackSize());
            while (remaining > 0) {
                int size = Math.min(remaining, maxStack);
                ItemStack piece = leftover.clone();
                piece.setAmount(size);
                target.getWorld().dropItemNaturally(target.getLocation(), piece);
                remaining -= size;
            }
        }
        sender.sendMessage(Component.text(target.getName() + " に " + itemId + " ×" + amount + " を渡しました。",
                NamedTextColor.GREEN));
    }

    private void handleList(CommandSender sender) {
        sender.sendMessage(Component.text("== アイテム ==", NamedTextColor.GOLD));
        sender.sendMessage(Component.text(String.join(", ", plugin.itemRegistry().itemIds()), NamedTextColor.GRAY));
        sender.sendMessage(Component.text("== 作物 ==", NamedTextColor.GOLD));
        List<String> cropLines = new ArrayList<>();
        for (CropDefinition def : plugin.cropRegistry().getCrops()) {
            cropLines.add(def.id() + "(" + def.displayName() + ", " + def.stageCount() + "段階)");
        }
        sender.sendMessage(Component.text(String.join(", ", cropLines), NamedTextColor.GRAY));
    }

    private void handleReload(CommandSender sender) {
        if (!sender.hasPermission(PERM_RELOAD)) {
            sender.sendMessage(Component.text("権限がありません。", NamedTextColor.RED));
            return;
        }
        try {
            plugin.reloadAll();
            sender.sendMessage(Component.text("Agriculture の設定を再読込しました。", NamedTextColor.GREEN));
        } catch (RuntimeException e) {
            sender.sendMessage(Component.text("再読込に失敗しました: " + e.getMessage(), NamedTextColor.RED));
            plugin.getLogger().severe("reload 失敗: " + e);
        }
    }

    private void handleLevel(CommandSender sender, String label, String[] args) {
        LevelManager levels = plugin.levels();
        if (levels == null || !levels.isEnabled()) {
            sender.sendMessage(Component.text("農業レベルは無効です。", NamedTextColor.RED));
            return;
        }
        // /agri level set|add <player> <exp>
        if (args.length >= 2 && (args[1].equalsIgnoreCase("set") || args[1].equalsIgnoreCase("add"))) {
            if (!sender.hasPermission(PERM_LEVEL_ADMIN)) {
                sender.sendMessage(Component.text("権限がありません。", NamedTextColor.RED));
                return;
            }
            if (args.length < 4) {
                sender.sendMessage(Component.text("使い方: /" + label + " level set|add <player> <exp>", NamedTextColor.RED));
                return;
            }
            Player target = Bukkit.getPlayerExact(args[2]);
            if (target == null) {
                // オフラインの人は累計がメモリに無いので set しか受けない
                sender.sendMessage(Component.text("プレイヤー '" + args[2] + "' はオンラインではありません。", NamedTextColor.RED));
                return;
            }
            long value;
            try {
                value = Long.parseLong(args[3]);
            } catch (NumberFormatException e) {
                sender.sendMessage(Component.text("経験値 '" + args[3] + "' は数値ではありません。", NamedTextColor.RED));
                return;
            }
            UUID uuid = target.getUniqueId();
            if (args[1].equalsIgnoreCase("add")) {
                levels.addExp(target, value);
            } else {
                levels.setTotalExp(uuid, target.getName(), value);
            }
            sender.sendMessage(Component.text(target.getName() + ": 累計 " + levels.totalExp(uuid)
                    + " exp / Lv" + levels.level(uuid), NamedTextColor.GREEN));
            return;
        }
        // /agri level [player]
        OfflinePlayer target;
        if (args.length >= 2) {
            target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(Component.text("プレイヤー '" + args[1] + "' はオンラインではありません。", NamedTextColor.RED));
                return;
            }
        } else if (sender instanceof Player self) {
            target = self;
        } else {
            sender.sendMessage(Component.text("コンソールからは対象プレイヤーを指定してください。", NamedTextColor.RED));
            return;
        }
        UUID uuid = target.getUniqueId();
        LevelCurve curve = levels.curve();
        long total = levels.totalExp(uuid);
        int level = curve.levelFor(total);
        long need = curve.requiredFor(level);
        String progress = need == 0 ? "MAX" : curve.progressWithin(total) + " / " + need;
        sender.sendMessage(Component.text("== 農業レベル: " + target.getName() + " ==", NamedTextColor.GOLD));
        sender.sendMessage(Component.text("  Lv" + level + " / " + curve.maxLevel()
                + "  （次まで " + progress + "、累計 " + total + "）", NamedTextColor.GRAY));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filter(List.of("give", "list", "reload", "level"), args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            return filter(new ArrayList<>(plugin.itemRegistry().itemIds()), args[1]);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            List<String> names = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                names.add(p.getName());
            }
            return filter(names, args[2]);
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("give")) {
            return filter(List.of("1", "8", "16", "32", "64"), args[3]);
        }
        if (args[0].equalsIgnoreCase("level")) {
            List<String> names = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                names.add(p.getName());
            }
            if (args.length == 2) {
                if (sender.hasPermission(PERM_LEVEL_ADMIN)) {
                    names.add("set");
                    names.add("add");
                }
                return filter(names, args[1]);
            }
            if (args.length == 3 && (args[1].equalsIgnoreCase("set") || args[1].equalsIgnoreCase("add"))) {
                return filter(names, args[2]);
            }
        }
        return Collections.emptyList();
    }

    private static List<String> filter(List<String> candidates, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String c : candidates) {
            if (c.toLowerCase(Locale.ROOT).startsWith(lower)) {
                out.add(c);
            }
        }
        return out;
    }
}
