package kz.aether.artifacts;

import org.bukkit.ChatColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Команда /artifact: выдать, посмотреть список, узнать владельца,
 * освободить артефакт.
 */
public final class ArtifactCommand implements CommandExecutor, TabCompleter {

    private final ArtifactManager manager;

    public ArtifactCommand(ArtifactManager manager) {
        this.manager = manager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sendUsage(sender);
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "give" -> handleGive(sender, args);
            case "list" -> handleList(sender);
            case "info" -> handleInfo(sender, args);
            case "free" -> handleFree(sender, args);
            case "raid" -> handleRaid(sender, args);
            default -> sendUsage(sender);
        }
        return true;
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage(ChatColor.GOLD + "=== Артефакты Мира ===");
        sender.sendMessage(ChatColor.YELLOW + "/artifact list" + ChatColor.GRAY + " — список всех артефактов и их владельцев");
        sender.sendMessage(ChatColor.YELLOW + "/artifact give <id> <уровень> <игрок> [force]" + ChatColor.GRAY + " — выдать артефакт заданного уровня");
        sender.sendMessage(ChatColor.YELLOW + "/artifact info <id>" + ChatColor.GRAY + " — подробности об артефакте");
        sender.sendMessage(ChatColor.YELLOW + "/artifact free <id>" + ChatColor.GRAY + " — снять текущего владельца");
        sender.sendMessage(ChatColor.YELLOW + "/artifact raid <id> give <игрок>" + ChatColor.GRAY + " — вручить артефакт победителю рейда");
    }

    private void handleGive(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(ChatColor.RED + "Использование: /artifact give <id> <уровень 1-10> <игрок> [force]");
            return;
        }
        String id = args[1];
        ArtifactDefinition def = manager.getDefinition(id);
        if (def == null) {
            sender.sendMessage(ChatColor.RED + "Неизвестный артефакт: " + id + ". Смотри /artifact list");
            return;
        }

        boolean force = false;
        int level = 1;
        Player target = null;
        int targetArg = 2;
        if (args.length >= 4) {
            try { level = Integer.parseInt(args[2]); targetArg = 3; }
            catch (NumberFormatException ignored) { }
        }
        if (level < 1 || level > 10) {
            sender.sendMessage(ChatColor.RED + "Уровень должен быть от 1 до 10.");
            return;
        }
        for (int i = targetArg; i < args.length; i++) {
            if (args[i].equalsIgnoreCase("force")) force = true;
            else target = Bukkit.getPlayerExact(args[i]);
        }
        if (target == null) {
            if (sender instanceof Player p) {
                target = p;
            } else {
                sender.sendMessage(ChatColor.RED + "Укажи игрока: /artifact give " + id + " " + level + " <игрок>");
                return;
            }
        }

        if (manager.hasOwner(id) && !force) {
            sender.sendMessage(ChatColor.RED + "Этот артефакт уже у кого-то есть. Добавь 'force', чтобы выдать второй экземпляр, или сначала /artifact free " + id);
            return;
        }

        manager.setOwner(id, target.getUniqueId());
        manager.setLevel(id, level);
        ItemStack item = manager.createItem(def);
        target.getInventory().addItem(item);

        sender.sendMessage(ChatColor.GREEN + "Выдано: " + def.getDisplayName() + ChatColor.GREEN + " · уровень " + level + " игроку " + target.getName());
        if (!sender.getName().equals(target.getName())) {
            target.sendMessage(ChatColor.GOLD + "Тебе вручили артефакт: " + def.getDisplayName());
        }
    }

    private void handleList(CommandSender sender) {
        sender.sendMessage(ChatColor.GOLD + "=== Артефакты Мира ===");
        for (ArtifactDefinition def : manager.getDefinitions().values()) {
            String ownerName = "свободен";
            if (manager.hasOwner(def.getId())) {
                Player owner = Bukkit.getPlayer(manager.getOwner(def.getId()));
                ownerName = owner != null ? owner.getName() : "оффлайн (" + manager.getOwner(def.getId()) + ")";
            }
            sender.sendMessage(ChatColor.YELLOW + def.getId() + ChatColor.GRAY + " — " + def.getDisplayName()
                    + ChatColor.GRAY + " | владелец: " + ChatColor.WHITE + ownerName);
        }
    }

    private void handleInfo(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(ChatColor.RED + "Использование: /artifact info <id>");
            return;
        }
        ArtifactDefinition def = manager.getDefinition(args[1]);
        if (def == null) {
            sender.sendMessage(ChatColor.RED + "Неизвестный артефакт: " + args[1]);
            return;
        }
        sender.sendMessage(ChatColor.GOLD + "=== " + def.getDisplayName() + ChatColor.GOLD + " ===");
        for (String line : def.getLore()) {
            sender.sendMessage(line);
        }
        sender.sendMessage(ChatColor.GRAY + "Способность: " + ChatColor.WHITE + def.getAbility());
        sender.sendMessage(ChatColor.GRAY + "Перезарядка: " + ChatColor.WHITE + def.getCooldownSeconds() + " сек.");
        sender.sendMessage(ChatColor.GRAY + "Привязан к владельцу: " + ChatColor.WHITE + (def.isSoulbound() ? "да" : "нет"));
        sender.sendMessage(ChatColor.GRAY + "Качество: " + ChatColor.WHITE + "уровень " + manager.getLevel(def.getId()) + "/10");
        switch (def.getId()) {
            case "rift_blade" -> {
                sender.sendMessage(ChatColor.GRAY + "Убийств клинком: " + ChatColor.WHITE + manager.getKills(def.getId()));
                sender.sendMessage(ChatColor.GRAY + "Урон клинком: " + ChatColor.WHITE + String.format("%.1f", manager.getDamageDealt(def.getId())));
                sender.sendMessage(ChatColor.DARK_GRAY + "Уровень растёт только за каждые 5 убийств игроков.");
            }
            case "wanderers_compass" -> {
                sender.sendMessage(ChatColor.GRAY + "Найдено сокровищ: " + ChatColor.WHITE + manager.getDiscoveries(def.getId()));
                sender.sendMessage(ChatColor.DARK_GRAY + "Уровень растёт за каждые 5 разных сундуков.");
            }
            case "phoenix_heart" -> {
                sender.sendMessage(ChatColor.GRAY + "Пережито урона: " + ChatColor.WHITE + String.format("%.1f", manager.getDamageTaken(def.getId())));
                sender.sendMessage(ChatColor.DARK_GRAY + "Уровень растёт за каждые 100 полученного урона.");
                sender.sendMessage(ChatColor.DARK_GRAY + "С 0.5% шансом выпадает за убийство Вардена или Визера, если свободно.");
            }
        }
    }

    private void handleFree(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(ChatColor.RED + "Использование: /artifact free <id>");
            return;
        }
        String id = args[1];
        if (manager.getDefinition(id) == null) {
            sender.sendMessage(ChatColor.RED + "Неизвестный артефакт: " + id);
            return;
        }
        manager.setOwner(id, null);
        sender.sendMessage(ChatColor.GREEN + "Артефакт " + id + " теперь свободен.");
    }

    private void handleRaid(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage(ChatColor.RED + "Использование: /artifact raid <id> give <игрок>");
            return;
        }
        String id = args[1];
        if (manager.getDefinition(id) == null) {
            sender.sendMessage(ChatColor.RED + "Неизвестный артефакт: " + id);
            return;
        }
        if (!args[2].equalsIgnoreCase("give") || args.length < 4) {
            sender.sendMessage(ChatColor.RED + "Использование: /artifact raid <id> give <игрок>");
            return;
        }
        if (!manager.isRaidReady(id)) {
            sender.sendMessage(ChatColor.RED + "Рейд за этот артефакт ещё не открыт.");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[3]);
        if (target == null) {
            sender.sendMessage(ChatColor.RED + "Игрок должен быть в сети.");
            return;
        }
        if (target.getInventory().firstEmpty() < 0) {
            sender.sendMessage(ChatColor.RED + "Инвентарь победителя заполнен.");
            return;
        }
        target.getInventory().addItem(manager.createItem(manager.getDefinition(id)));
        manager.awardRaid(id, target.getUniqueId());
        sender.sendMessage(ChatColor.GREEN + "Артефакт " + id + " вручён игроку " + target.getName() + ".");
        target.sendMessage(ChatColor.GOLD + "Ты получил артефакт за победу в рейде!");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.addAll(List.of("give", "list", "info", "free", "raid"));
        } else if (args.length == 2 && List.of("give", "info", "free").contains(args[0].toLowerCase())) {
            options.addAll(manager.getDefinitions().keySet());
        } else if (args.length == 2 && args[0].equalsIgnoreCase("raid")) {
            options.addAll(manager.getDefinitions().keySet());
        } else if (args.length == 3 && args[0].equalsIgnoreCase("raid")) {
            options.add("give");
        } else if (args.length == 4 && args[0].equalsIgnoreCase("raid")) {
            options.addAll(Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList()));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            options.addAll(Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList()));
        }
        String current = args.length == 0 ? "" : args[args.length - 1].toLowerCase();
        return options.stream().filter(o -> o.toLowerCase().startsWith(current)).collect(Collectors.toList());
    }
}
