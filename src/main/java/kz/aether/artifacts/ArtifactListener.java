package kz.aether.artifacts;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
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
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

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
        manager.refreshItemLore(item);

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
        int level = manager.getLevel("rift_blade");
        Vector direction = player.getLocation().getDirection().normalize();
        Vector boost = direction.multiply(manager.getBladeDashSpeed()).setY(0.45 + (level - 1) * 0.025);
        player.setVelocity(boost);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.4f);
        player.getWorld().spawnParticle(Particle.REVERSE_PORTAL, player.getLocation().add(0, 1, 0), 40, 0.4, 0.6, 0.4, 0.02);
        player.sendActionBar(ChatColor.LIGHT_PURPLE + "Рывок клинка · качество " + level + "/10");
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            double damage = manager.getBladeDashDamage();
            double radius = manager.getBladeHitRadius();
            for (org.bukkit.entity.Entity entity : player.getNearbyEntities(radius, 1.8, radius)) {
                if (entity instanceof LivingEntity target && target != player) {
                    target.damage(damage, player);
                    player.getWorld().spawnParticle(Particle.CRIT, target.getLocation().add(0, 1, 0), 12, 0.3, 0.4, 0.3, 0.1);
                }
            }
        }, 4L);
    }

    private void activateTreasureSense(Player player, ArtifactDefinition def) {
        int level = manager.getLevel("wanderers_compass");
        int radius = 24 + (level - 1) * 2;
        int verticalRange = 8 + (level - 1);
        int targetCount = Math.min(5, 1 + (level - 1) / 2);
        List<Block> targets = findNearbyValuables(player, radius, verticalRange, targetCount);
        if (targets.isEmpty()) {
            player.sendActionBar(ChatColor.AQUA + "Поблизости ничего не чувствуется...");
            return;
        }
        int closestDistance = Integer.MAX_VALUE;
        for (Block target : targets) {
            Location loc = target.getLocation().add(0.5, 0.5, 0.5);
            player.getWorld().spawnParticle(Particle.END_ROD, loc, 25, 0.2, 0.2, 0.2, 0.01);
            closestDistance = Math.min(closestDistance, (int) Math.round(player.getLocation().distance(loc)));
        }
        player.sendActionBar(ChatColor.AQUA + "Целей: " + targets.size() + " · ближайшая примерно в " + closestDistance + " блоках · качество " + level + "/10");
        player.getWorld().playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 1.2f);
    }

    private List<Block> findNearbyValuables(Player player, int radius, int verticalRange, int limit) {
        Location base = player.getLocation();
        List<Block> closest = new ArrayList<>();
        List<Double> distances = new ArrayList<>();
        int baseX = base.getBlockX();
        int baseY = base.getBlockY();
        int baseZ = base.getBlockZ();
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                if (x * x + z * z > radius * radius) continue;
                int blockX = baseX + x;
                int blockZ = baseZ + z;
                if (!player.getWorld().isChunkLoaded(blockX >> 4, blockZ >> 4)) continue;
                for (int y = -verticalRange; y <= verticalRange; y++) {
                    Block block = player.getWorld().getBlockAt(blockX, baseY + y, blockZ);
                    if (isValuable(block)) {
                        if (block.getType() == Material.CHEST || block.getType() == Material.TRAPPED_CHEST) {
                            manager.registerChestDiscovery(block.getWorld().getUID(), blockX, baseY + y, blockZ);
                        }
                        double distance = block.getLocation().add(0.5, 0.5, 0.5).distanceSquared(base);
                        int insert = 0;
                        while (insert < distances.size() && distances.get(insert) <= distance) insert++;
                        if (insert < limit) {
                            closest.add(insert, block);
                            distances.add(insert, distance);
                            if (closest.size() > limit) {
                                closest.remove(limit);
                                distances.remove(limit);
                            }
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

    @EventHandler(ignoreCancelled = true)
    public void onChestBreak(BlockBreakEvent event) {
        Material type = event.getBlock().getType();
        if (type == Material.CHEST || type == Material.TRAPPED_CHEST) {
            Block block = event.getBlock();
            manager.chestBroken(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }
    }

    private void activatePhoenixHeart(Player player) {
        int level = manager.getLevel("phoenix_heart");
        int duration = 100 + (level - 1) * 40;
        player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, duration, 1 + (level - 1) / 4));
        player.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 200 + (level - 1) * 40, 0));
        if (level >= 3) player.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 200 + level * 20, (level - 3) / 4));
        if (level >= 5) player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 100 + (level - 5) * 20, 0));
        if (level >= 8) player.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 160, 0));
        player.getWorld().playSound(player.getLocation(), Sound.ITEM_TOTEM_USE, 1.0f, 1.0f);
        player.getWorld().spawnParticle(Particle.FLAME, player.getLocation().add(0, 1, 0), 30, 0.4, 0.6, 0.4, 0.02);
        player.sendActionBar(ChatColor.GOLD + "Сердце Феникса · качество " + level + "/10");
    }

    // --- Перезарядка ---

    private boolean isOnCooldown(Player player, ArtifactDefinition def) {
        if (player.hasPermission("aether.artifact.admin")) return false;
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
        if (player.hasPermission("aether.artifact.admin")) return;
        cooldowns.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>())
                .put(def.getId(), System.currentTimeMillis() + manager.getCooldownSeconds(def.getId()) * 1000L);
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
        if (manager.isRaidReady(artifactId)) {
            event.setCancelled(true);
            itemEntity.remove();
            player.sendMessage(ChatColor.GOLD + "Этот артефакт зарезервирован для рейда.");
            return;
        }
        Long deadline = manager.getLostUntil(artifactId);
        if (deadline != null && deadline <= System.currentTimeMillis()) {
            if (manager.expireLoss(artifactId)) {
                event.setCancelled(true);
                itemEntity.remove();
                announceRaidAvailable(artifactId);
                return;
            }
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
        if (manager.beginLoss(artifactId)) {
            String warning = "Пошёл отсчёт 5 минут. Если артефакт никто не подберёт, он станет наградой рейда.";
            if (def != null && def.isSoulbound()) {
                event.getPlayer().sendMessage(ChatColor.RED + "Ты выбросил Сердце Феникса: оно больше не вернётся при смерти!");
            }
            event.getPlayer().sendMessage(ChatColor.YELLOW + warning);
            scheduleLossExpiry(artifactId);
        }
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
                if (manager.beginLoss(artifactId)) scheduleLossExpiry(artifactId);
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

    @EventHandler(ignoreCancelled = true)
    public void onBladeDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player) || !(event.getEntity() instanceof Player)) return;
        String artifactId = manager.getArtifactId(player.getInventory().getItemInMainHand());
        if (!"rift_blade".equals(artifactId) || !player.getUniqueId().equals(manager.getOwner(artifactId))) return;
        int level = manager.getLevel(artifactId);
        event.setDamage(event.getDamage() + manager.getBladeMeleeBonus());
        manager.addDamageDealt(artifactId, event.getDamage());
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerTakeDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        String artifactId = "phoenix_heart";
        if (player.getUniqueId().equals(manager.getOwner(artifactId)) && hasArtifact(player, artifactId)) {
            manager.addDamageTaken(artifactId, event.getFinalDamage());
        }
    }

    @EventHandler
    public void onEntityDeath(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (event.getEntity() instanceof Player && killer != null && "rift_blade".equals(manager.getArtifactId(killer.getInventory().getItemInMainHand()))
                && killer.getUniqueId().equals(manager.getOwner("rift_blade"))) {
            manager.addKill("rift_blade");
            manager.refreshItemLore(killer.getInventory().getItemInMainHand());
        }

        if (killer != null && (event.getEntityType() == org.bukkit.entity.EntityType.WARDEN
                || event.getEntityType() == org.bukkit.entity.EntityType.WITHER)
                && !manager.hasOwner("phoenix_heart") && !manager.hasPendingLoss("phoenix_heart")
                && !manager.isRaidReady("phoenix_heart") && ThreadLocalRandom.current().nextDouble() < 0.005) {
            ItemStack heart = manager.createItem(manager.getDefinition("phoenix_heart"));
            Map<Integer, ItemStack> leftover = killer.getInventory().addItem(heart);
            leftover.values().forEach(item -> killer.getWorld().dropItemNaturally(killer.getLocation(), item));
            manager.setOwner("phoenix_heart", killer.getUniqueId());
            if (!leftover.isEmpty()) {
                manager.beginLoss("phoenix_heart");
                scheduleLossExpiry("phoenix_heart");
            }
            killer.sendMessage(ChatColor.GOLD + "Невероятная удача! Сердце Феникса выпало с босса (шанс 0,5%).");
        }
    }

    private boolean hasArtifact(Player player, String artifactId) {
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            if (artifactId.equals(manager.getArtifactId(player.getInventory().getItem(slot)))) return true;
        }
        return false;
    }

    public void restoreLossTimers() {
        for (ArtifactDefinition definition : manager.getDefinitions().values()) {
            Long deadline = manager.getLostUntil(definition.getId());
            if (deadline == null) continue;
            if (deadline <= System.currentTimeMillis()) {
                if (manager.expireLoss(definition.getId())) {
                    removeDroppedCopies(definition.getId());
                    announceRaidAvailable(definition.getId());
                }
            } else {
                scheduleLossExpiry(definition.getId());
            }
        }
    }

    private void scheduleLossExpiry(String artifactId) {
        Long deadline = manager.getLostUntil(artifactId);
        if (deadline == null) return;
        long delay = Math.max(1L, (deadline - System.currentTimeMillis() + 49) / 50);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!manager.expireLoss(artifactId)) return;
            removeDroppedCopies(artifactId);
            announceRaidAvailable(artifactId);
        }, delay);
    }

    private void removeDroppedCopies(String artifactId) {
        for (org.bukkit.World world : plugin.getServer().getWorlds()) {
            for (Item item : world.getEntitiesByClass(Item.class)) {
                if (artifactId.equals(manager.getArtifactId(item.getItemStack()))) item.remove();
            }
        }
    }

    private void announceRaidAvailable(String artifactId) {
        String message = ChatColor.GOLD + "Артефакт " + artifactId + " никто не подобрал за 5 минут. Он доступен для рейда; после ивента: /artifact raid " + artifactId + " give <игрок>";
        plugin.getServer().getOnlinePlayers().stream()
                .filter(player -> player.hasPermission("aether.artifact.admin"))
                .forEach(player -> player.sendMessage(message));
        plugin.getLogger().info("Артефакт " + artifactId + " доступен для рейда.");
    }
}
