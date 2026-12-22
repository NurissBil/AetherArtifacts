package kz.aether.artifacts;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Слушает события на сервере и запускает способности артефактов,
 * а также следит за тем, у кого сейчас какой артефакт находится.
 */
public final class ArtifactListener implements Listener {

    private final AetherArtifactsPlugin plugin;
    private final ArtifactManager manager;

    // игрок -> (id артефакта -> время окончания перезарядки, мс)
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();

    // игрок -> список предметов, которые нужно вернуть после возрождения
    // (артефакты с soulbound, которые не должны падать при смерти)
    private final Map<UUID, List<ItemStack>> pendingReturn = new HashMap<>();

    public ArtifactListener(AetherArtifactsPlugin plugin, ArtifactManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    // PlayerInteractEvent is often pre-cancelled for RIGHT_CLICK_AIR because
    // vanilla predicts that no block interaction will happen. We still need
    // to process that event so artifact abilities work while looking at air.
    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        String artifactId = manager.getArtifactId(item);
        if (artifactId == null) {
            return;
        }
        ArtifactDefinition def = manager.getDefinition(artifactId);
        if (def == null) {
            return;
        }

        if (isOnCooldown(player, def)) {
            long remaining = remainingCooldown(player, def);
            player.sendActionBar(ChatColor.RED + "Перезарядка: " + remaining + " сек.");
            return;
        }

        activate(player, def);
        setCooldown(player, def);
    }

    /**
     * Updates existing artifacts with the glint and converts older Phoenix
     * Hearts that used the vanilla totem item into a non-consumable item.
     */
    public void migrateLegacyPhoenixArtifact(Player player) {
        ArtifactDefinition phoenixHeart = manager.getDefinition("phoenix_heart");
        if (phoenixHeart == null) {
            return;
        }

        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            String artifactId = manager.getArtifactId(item);
            if (artifactId == null || manager.getDefinition(artifactId) == null) {
                continue;
            }

            ItemStack updated = item.clone();
            if ("phoenix_heart".equals(artifactId) && updated.getType() == Material.TOTEM_OF_UNDYING) {
                updated.setType(phoenixHeart.getMaterial());
            }
            ItemMeta meta = updated.getItemMeta();
            if (meta != null) {
                meta.setEnchantmentGlintOverride(true);
                updated.setItemMeta(meta);
            }
            inventory.setItem(slot, updated);
        }
    }

    private void activate(Player player, ArtifactDefinition def) {
        switch (def.getAbility()) {
            case RIFT_DASH -> activateRiftDash(player);
            case TREASURE_SENSE -> activateTreasureSense(player, def);
            case PHOENIX_HEART -> activatePhoenixHeart(player);
        }
    }

    private void activateRiftDash(Player player) {
        Vector direction = player.getLocation().getDirection().normalize();
        Vector boost = direction.multiply(1.8).setY(0.4);
        player.setVelocity(boost);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.4f);
        player.getWorld().spawnParticle(Particle.REVERSE_PORTAL, player.getLocation().add(0, 1, 0), 40, 0.4, 0.6, 0.4, 0.02);
        player.sendActionBar(ChatColor.LIGHT_PURPLE + "Клинок Разлома разрывает пространство!");
    }

    private void activateTreasureSense(Player player, ArtifactDefinition def) {
        Block target = findNearbyValuable(player, 24);
        if (target == null) {
            player.sendActionBar(ChatColor.AQUA + "Поблизости ничего не чувствуется...");
            return;
        }
        Location loc = target.getLocation().add(0.5, 0.5, 0.5);
        player.getWorld().spawnParticle(Particle.END_ROD, loc, 25, 0.2, 0.2, 0.2, 0.01);
        int dist = (int) Math.round(player.getLocation().distance(loc));
        player.sendActionBar(ChatColor.AQUA + "Компас чувствует находку примерно в " + dist + " блоках.");
        player.getWorld().playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 1.2f);
    }

    private Block findNearbyValuable(Player player, int radius) {
        Location base = player.getLocation();
        Block closest = null;
        double closestDist = Double.MAX_VALUE;
        // Check every block: stepping by two skipped half of the possible
        // chest and ore coordinates, including chests directly below players.
        for (int x = -radius; x <= radius; x++) {
            for (int y = -8; y <= 8; y++) {
                for (int z = -radius; z <= radius; z++) {
                    Block block = base.clone().add(x, y, z).getBlock();
                    if (isValuable(block)) {
                        double d = block.getLocation().distanceSquared(base);
                        if (d < closestDist) {
                            closestDist = d;
                            closest = block;
                        }
                    }
                }
            }
        }
        return closest;
    }

    private boolean isValuable(Block block) {
        return switch (block.getType()) {
            case CHEST, TRAPPED_CHEST, ANCIENT_DEBRIS,
                 DIAMOND_ORE, DEEPSLATE_DIAMOND_ORE,
                 EMERALD_ORE, DEEPSLATE_EMERALD_ORE,
                 GOLD_ORE, DEEPSLATE_GOLD_ORE -> true;
            default -> false;
        };
    }

    private void activatePhoenixHeart(Player player) {
        player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 1));
        player.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 200, 0));
        player.getWorld().playSound(player.getLocation(), Sound.ITEM_TOTEM_USE, 1.0f, 1.0f);
        player.getWorld().spawnParticle(Particle.FLAME, player.getLocation().add(0, 1, 0), 30, 0.4, 0.6, 0.4, 0.02);
        player.sendActionBar(ChatColor.GOLD + "Сердце Феникса бьётся сильнее...");
    }

    // --- Перезарядка ---

    private boolean isOnCooldown(Player player, ArtifactDefinition def) {
        Map<String, Long> playerCooldowns = cooldowns.get(player.getUniqueId());
        if (playerCooldowns == null) {
            return false;
        }
        Long until = playerCooldowns.get(def.getId());
        return until != null && until > System.currentTimeMillis();
    }

    private long remainingCooldown(Player player, ArtifactDefinition def) {
        Map<String, Long> playerCooldowns = cooldowns.get(player.getUniqueId());
        if (playerCooldowns == null) {
            return 0;
        }
        Long until = playerCooldowns.get(def.getId());
        if (until == null) {
            return 0;
        }
        return Math.max(0, (until - System.currentTimeMillis()) / 1000 + 1);
    }

    private void setCooldown(Player player, ArtifactDefinition def) {
        cooldowns.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>())
                .put(def.getId(), System.currentTimeMillis() + def.getCooldownSeconds() * 1000L);
    }

    // --- Владение: подбор предмета с земли ---

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        Item itemEntity = event.getItem();
        String artifactId = manager.getArtifactId(itemEntity.getItemStack());
        if (artifactId == null) {
            return;
        }
        manager.setOwner(artifactId, player.getUniqueId());
    }

    // --- Запрет выбрасывания привязанных (soulbound) артефактов ---

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        String artifactId = manager.getArtifactId(event.getItemDrop().getItemStack());
        if (artifactId == null) {
            return;
        }
        ArtifactDefinition def = manager.getDefinition(artifactId);
        if (def != null && def.isSoulbound()) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(ChatColor.RED + def.getDisplayName() + ChatColor.GRAY + " привязан к тебе и не может быть выброшен.");
            return;
        }
        // обычный артефакт лёг на землю — пока ничей, подберёт первый встречный
        manager.setOwner(artifactId, null);
    }

    // --- Смерть: привязанные артефакты не выпадают, обычные освобождаются ---

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        List<ItemStack> drops = event.getDrops();
        List<ItemStack> toReturn = new ArrayList<>();
        List<ItemStack> iterationCopy = new ArrayList<>(drops);

        for (ItemStack drop : iterationCopy) {
            String artifactId = manager.getArtifactId(drop);
            if (artifactId == null) {
                continue;
            }
            ArtifactDefinition def = manager.getDefinition(artifactId);
            if (def != null && def.isSoulbound()) {
                drops.remove(drop);
                toReturn.add(drop);
                // владелец не меняется, предмет просто вернётся при возрождении
            } else {
                // обычный артефакт выпадает на землю и становится ничьим
                manager.setOwner(artifactId, null);
            }
        }

        if (!toReturn.isEmpty()) {
            pendingReturn.put(player.getUniqueId(), toReturn);
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        List<ItemStack> toReturn = pendingReturn.remove(player.getUniqueId());
        if (toReturn == null) {
            return;
        }
        for (ItemStack item : toReturn) {
            player.getInventory().addItem(item).values().forEach(leftover ->
                    player.getWorld().dropItemNaturally(player.getLocation(), leftover));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        migrateLegacyPhoenixArtifact(event.getPlayer());
    }
}

