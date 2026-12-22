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
            default -> sendUsage(sender);
        }
        return true;
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage(ChatColor.GOLD + "=== Артефакты Мира ===");
        sender.sendMessage(ChatColor.YELLOW + "/artifact list" + ChatColor.GRAY + " — список всех артефактов и их владельцев");
        sender.sendMessage(ChatColor.YELLOW + "/artifact give <id> [игрок] [force]" + ChatColor.GRAY + " — выдать артефакт");
        sender.sendMessage(ChatColor.YELLOW + "/artifact info <id>" + ChatColor.GRAY + " — подробности об артефакте");
        sender.sendMessage(ChatColor.YELLOW + "/artifact free <id>" + ChatColor.GRAY + " — снять текущего владельца");
    }

    private void handleGive(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(ChatColor.RED + "Использование: /artifact give <id> [игрок] [force]");
            return;
        }
        String id = args[1];
        ArtifactDefinition def = manager.getDefinition(id);
        if (def == null) {
            sender.sendMessage(ChatColor.RED + "Неизвестный артефакт: " + id + ". Смотри /artifact list");
            return;
        }

        boolean force = false;
        Player target = null;
        for (int i = 2; i < args.length; i++) {
            if (args[i].equalsIgnoreCase("force")) {
                force = true;
            } else {
                target = Bukkit.getPlayerExact(args[i]);
            }
        }
        if (target == null) {
            if (sender instanceof Player p) {
                target = p;
            } else {
                sender.sendMessage(ChatColor.RED + "Укажи игрока: /artifact give " + id + " <игрок>");
                return;
            }
        }

        if (manager.hasOwner(id) && !force) {
            sender.sendMessage(ChatColor.RED + "Этот артефакт уже у кого-то есть. Добавь 'force', чтобы выдать второй экземпляр, или сначала /artifact free " + id);
            return;
        }

        ItemStack item = manager.createItem(def);
        target.getInventory().addItem(item);
        manager.setOwner(id, target.getUniqueId());

        sender.sendMessage(ChatColor.GREEN + "Выдано: " + def.getDisplayName() + ChatColor.GREEN + " игроку " + target.getName());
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

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.addAll(List.of("give", "list", "info", "free"));
        } else if (args.length == 2 && List.of("give", "info", "free").contains(args[0].toLowerCase())) {
            options.addAll(manager.getDefinitions().keySet());
        } else if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            options.addAll(Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList()));
        }
        String current = args.length == 0 ? "" : args[args.length - 1].toLowerCase();
        return options.stream().filter(o -> o.toLowerCase().startsWith(current)).collect(Collectors.toList());
    }
}
