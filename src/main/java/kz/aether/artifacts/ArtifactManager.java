package kz.aether.artifacts;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Хранит описание всех артефактов мира, умеет собирать для них предметы
 * и следит за тем, у кого сейчас какой артефакт (чтобы существовала
 * только одна копия каждого).
 */
public final class ArtifactManager {

    private final AetherArtifactsPlugin plugin;
    private final NamespacedKey artifactKey;
    private final Map<String, ArtifactDefinition> definitions = new LinkedHashMap<>();
    private final Map<String, UUID> owners = new LinkedHashMap<>();
    private final Map<String, Progress> progress = new HashMap<>();
    private final Map<String, Long> lostUntil = new HashMap<>();
    private final Map<String, Long> chestAvailableAt = new HashMap<>();
    private final Set<String> raidReady = new HashSet<>();
    private File dataFile;
    private YamlConfiguration dataConfig;

    public ArtifactManager(AetherArtifactsPlugin plugin) {
        this.plugin = plugin;
        this.artifactKey = new NamespacedKey(plugin, "aether_artifact_id");
        registerDefaultArtifacts();
    }

    private void registerDefaultArtifacts() {
        define(new ArtifactDefinition(
                "rift_blade",
                ChatColor.LIGHT_PURPLE + "" + ChatColor.BOLD + "Клинок Разлома",
                Material.NETHERITE_SWORD,
                List.of(
                        ChatColor.GRAY + "Выкован в трещине между мирами.",
                        ChatColor.GRAY + "ПКМ — рывок в сторону взгляда.",
                        ChatColor.DARK_PURPLE + "Артефакт Мира"
                ),
                AbilityType.RIFT_DASH,
                8,
                false
        ));

        define(new ArtifactDefinition(
                "wanderers_compass",
                ChatColor.AQUA + "" + ChatColor.BOLD + "Компас Странника",
                Material.COMPASS,
                List.of(
                        ChatColor.GRAY + "Чувствует близкие сокровища.",
                        ChatColor.GRAY + "ПКМ — указывает путь к ближайшему",
                        ChatColor.GRAY + "сундуку или редкой руде.",
                        ChatColor.DARK_AQUA + "Артефакт Мира"
                ),
                AbilityType.TREASURE_SENSE,
                20,
                false
        ));

        define(new ArtifactDefinition(
                "phoenix_heart",
                ChatColor.GOLD + "" + ChatColor.BOLD + "Сердце Феникса",
                // A vanilla totem automatically resurrects its holder and is
                // consumed before PlayerDeathEvent can preserve this artifact.
                Material.HEART_OF_THE_SEA,
                List.of(
                        ChatColor.GRAY + "Бьётся даже тогда, когда огонь",
                        ChatColor.GRAY + "должен был его погасить.",
                        ChatColor.GRAY + "ПКМ — исцеление и огнестойкость.",
                        ChatColor.RED + "Привязан к владельцу",
                        ChatColor.RED + "Выбросишь — начнётся отсчёт 5 минут до рейда.",
                        ChatColor.GOLD + "Артефакт Мира"
                ),
                AbilityType.PHOENIX_HEART,
                90,
                true
        ));
    }

    private void define(ArtifactDefinition definition) {
        definitions.put(definition.getId(), definition);
    }

    public Map<String, ArtifactDefinition> getDefinitions() {
        return definitions;
    }

    public ArtifactDefinition getDefinition(String id) {
        return definitions.get(id);
    }

    public NamespacedKey getArtifactKey() {
        return artifactKey;
    }

    /** Собирает готовый предмет артефакта с тегом и лором. */
    public ItemStack createItem(ArtifactDefinition def) {
        ItemStack item = new ItemStack(def.getMaterial());
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(def.getDisplayName());
        meta.setLore(getItemLore(def));
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(artifactKey, PersistentDataType.STRING, def.getId());
        item.setItemMeta(meta);
        return item;
    }

    /** Возвращает id артефакта, если предмет им является, иначе null. */
    public String getArtifactId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return null;
        }
        return meta.getPersistentDataContainer().get(artifactKey, PersistentDataType.STRING);
    }

    // --- Владение артефактами ---

    public UUID getOwner(String artifactId) {
        return owners.get(artifactId);
    }

    public boolean hasOwner(String artifactId) {
        return owners.get(artifactId) != null;
    }

    public void setOwner(String artifactId, UUID owner) {
        UUID previous = owners.get(artifactId);
        if (previous != null && !previous.equals(owner)) {
            resetProgress(artifactId);
        }
        if (owner == null) {
            owners.remove(artifactId);
        } else {
            owners.put(artifactId, owner);
        }
        lostUntil.remove(artifactId);
        raidReady.remove(artifactId);
        saveData();
    }

    public int getLevel(String artifactId) {
        Progress value = progress.computeIfAbsent(artifactId, ignored -> new Progress());
        int level = switch (artifactId) {
            case "rift_blade" -> 1 + value.kills / 5;
            case "wanderers_compass" -> 1 + value.discoveries / 5;
            case "phoenix_heart" -> 1 + (int) (value.damageTaken / 100.0);
            default -> 1;
        };
        return Math.min(10, level);
    }

    public void setLevel(String artifactId, int level) {
        int clamped = Math.max(1, Math.min(10, level));
        Progress value = progress.computeIfAbsent(artifactId, ignored -> new Progress());
        switch (artifactId) {
            case "rift_blade" -> value.kills = (clamped - 1) * 5;
            case "wanderers_compass" -> value.discoveries = (clamped - 1) * 5;
            case "phoenix_heart" -> value.damageTaken = (clamped - 1) * 100.0;
            default -> { }
        }
        saveData();
    }

    public double getBladeDashSpeed() {
        return 2.1 + (getLevel("rift_blade") - 1) * 0.12;
    }

    public double getBladeDashDamage() {
        return 5.0 + (getLevel("rift_blade") - 1) * 1.25;
    }

    public double getBladeMeleeBonus() {
        return (getLevel("rift_blade") - 1) * 0.5;
    }

    public double getBladeHitRadius() {
        return 2.3 + (getLevel("rift_blade") - 1) * 0.1;
    }

    public int getCooldownSeconds(String artifactId) {
        int level = getLevel(artifactId);
        return switch (artifactId) {
            case "rift_blade" -> Math.max(3, 8 - (level - 1) / 2);
            case "wanderers_compass" -> Math.max(8, 20 - level + 1);
            default -> getDefinition(artifactId) == null ? 0 : getDefinition(artifactId).getCooldownSeconds();
        };
    }

    public List<String> getItemLore(ArtifactDefinition definition) {
        int level = getLevel(definition.getId());
        List<String> lore = new ArrayList<>(definition.getLore());
        lore.add(ChatColor.DARK_GRAY + "──────────────");
        lore.add(ChatColor.GOLD + "Качество: " + ChatColor.YELLOW + level + "/10");
        switch (definition.getId()) {
            case "rift_blade" -> {
                lore.add(ChatColor.LIGHT_PURPLE + "Рывок: " + String.format("%.2f", getBladeDashSpeed()));
                lore.add(ChatColor.RED + "Урон рывка: " + String.format("%.1f", getBladeDashDamage()));
                lore.add(ChatColor.RED + "Бонус меча: +" + String.format("%.1f", getBladeMeleeBonus()));
                lore.add(ChatColor.GRAY + "Радиус удара: " + String.format("%.1f", getBladeHitRadius()));
                lore.add(ChatColor.GRAY + "Перезарядка: " + getCooldownSeconds(definition.getId()) + " сек.");
                lore.add(ChatColor.DARK_GRAY + "Уровень растёт только за убийства игроков.");
                lore.add(ChatColor.DARK_GRAY + "Убийств: " + getKills(definition.getId()) + (level < 10 ? " · до след. уровня: " + (5 - getKills(definition.getId()) % 5) : " · максимум"));
            }
            case "wanderers_compass" -> {
                lore.add(ChatColor.AQUA + "Радиус: " + (24 + (level - 1) * 2) + " блоков");
                lore.add(ChatColor.AQUA + "Высота: ±" + (8 + level - 1) + " блоков");
                lore.add(ChatColor.AQUA + "Целей за раз: " + Math.min(5, 1 + (level - 1) / 2));
                lore.add(ChatColor.GRAY + "Найдено разных сундуков: " + getDiscoveries(definition.getId()));
            }
            case "phoenix_heart" -> {
                lore.add(ChatColor.GOLD + "Лечение и длительность эффектов растут с уровнем.");
                lore.add(ChatColor.GRAY + "Получено урона: " + String.format("%.1f", getDamageTaken(definition.getId())));
            }
        }
        return lore;
    }

    public void refreshItemLore(ItemStack item) {
        String id = getArtifactId(item);
        ArtifactDefinition definition = getDefinition(id);
        if (definition == null || item == null) return;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        meta.setLore(getItemLore(definition));
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
    }

    public int getKills(String artifactId) {
        return progress.computeIfAbsent(artifactId, ignored -> new Progress()).kills;
    }

    public double getDamageDealt(String artifactId) {
        return progress.computeIfAbsent(artifactId, ignored -> new Progress()).damageDealt;
    }

    public double getDamageTaken(String artifactId) {
        return progress.computeIfAbsent(artifactId, ignored -> new Progress()).damageTaken;
    }

    public int getDiscoveries(String artifactId) {
        return progress.computeIfAbsent(artifactId, ignored -> new Progress()).discoveries;
    }

    public void addKill(String artifactId) {
        progress.computeIfAbsent(artifactId, ignored -> new Progress()).kills++;
    }

    public void addDamageDealt(String artifactId, double amount) {
        if (amount > 0) progress.computeIfAbsent(artifactId, ignored -> new Progress()).damageDealt += amount;
    }

    public void addDamageTaken(String artifactId, double amount) {
        if (amount > 0) progress.computeIfAbsent(artifactId, ignored -> new Progress()).damageTaken += amount;
    }

    public void addDiscovery(String artifactId) {
        progress.computeIfAbsent(artifactId, ignored -> new Progress()).discoveries++;
    }

    public boolean registerChestDiscovery(UUID worldId, int x, int y, int z) {
        String key = worldId + ":" + x + ":" + y + ":" + z;
        Long availableAt = chestAvailableAt.get(key);
        long now = System.currentTimeMillis();
        if (availableAt != null && (availableAt == Long.MAX_VALUE || availableAt > now)) return false;
        chestAvailableAt.put(key, Long.MAX_VALUE);
        addDiscovery("wanderers_compass");
        return true;
    }

    public void chestBroken(UUID worldId, int x, int y, int z) {
        String key = worldId + ":" + x + ":" + y + ":" + z;
        if (!chestAvailableAt.containsKey(key)) return;
        chestAvailableAt.put(key, System.currentTimeMillis() + 60 * 60 * 1000L);
    }

    public void resetProgress(String artifactId) {
        progress.put(artifactId, new Progress());
        saveData();
    }

    public boolean beginLoss(String artifactId) {
        ArtifactDefinition definition = getDefinition(artifactId);
        if (definition == null) return false;
        progress.put(artifactId, new Progress());
        lostUntil.put(artifactId, System.currentTimeMillis() + 5 * 60 * 1000L);
        raidReady.remove(artifactId);
        saveData();
        return true;
    }

    public Long getLostUntil(String artifactId) {
        return lostUntil.get(artifactId);
    }

    public boolean hasPendingLoss(String artifactId) {
        return lostUntil.containsKey(artifactId);
    }

    public boolean isRaidReady(String artifactId) {
        return raidReady.contains(artifactId);
    }

    public boolean expireLoss(String artifactId) {
        Long deadline = lostUntil.get(artifactId);
        if (deadline == null || deadline > System.currentTimeMillis()) return false;
        lostUntil.remove(artifactId);
        owners.remove(artifactId);
        raidReady.add(artifactId);
        saveData();
        return true;
    }

    public void startRaid(String artifactId) {
        lostUntil.remove(artifactId);
        owners.remove(artifactId);
        raidReady.add(artifactId);
        resetProgress(artifactId);
        saveData();
    }

    public boolean awardRaid(String artifactId, UUID owner) {
        if (!raidReady.contains(artifactId)) return false;
        setOwner(artifactId, owner);
        return true;
    }

    // --- Хранение в data.yml ---

    public void loadData() {
        dataFile = new File(plugin.getDataFolder(), "data.yml");
        if (!plugin.getDataFolder().exists()) {
            plugin.getDataFolder().mkdirs();
        }
        if (!dataFile.exists()) {
            try {
                dataFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().log(Level.SEVERE, "Не удалось создать data.yml", e);
            }
        }
        dataConfig = YamlConfiguration.loadConfiguration(dataFile);
        owners.clear();
        progress.clear();
        lostUntil.clear();
        chestAvailableAt.clear();
        raidReady.clear();
        if (dataConfig.isConfigurationSection("owners")) {
            for (String id : dataConfig.getConfigurationSection("owners").getKeys(false)) {
                String uuidStr = dataConfig.getString("owners." + id);
                if (uuidStr != null && !uuidStr.isEmpty()) {
                    try {
                        owners.put(id, UUID.fromString(uuidStr));
                    } catch (IllegalArgumentException ignored) {
                        // повреждённая запись — пропускаем
                    }
                }
            }
        }
        for (String id : definitions.keySet()) {
            Progress value = new Progress();
            value.kills = dataConfig.getInt("progress." + id + ".kills");
            value.damageDealt = dataConfig.getDouble("progress." + id + ".damage-dealt");
            value.damageTaken = dataConfig.getDouble("progress." + id + ".damage-taken");
            value.discoveries = dataConfig.getInt("progress." + id + ".discoveries");
            progress.put(id, value);

            long deadline = dataConfig.getLong("lost." + id + ".until");
            if (deadline > 0) lostUntil.put(id, deadline);
            if (dataConfig.getBoolean("raid." + id + ".ready")) raidReady.add(id);
        }
        if (dataConfig.isConfigurationSection("chest-cooldowns")) {
            for (String key : dataConfig.getConfigurationSection("chest-cooldowns").getKeys(false)) {
                chestAvailableAt.put(key, dataConfig.getLong("chest-cooldowns." + key));
            }
        }
    }

    public void saveData() {
        if (dataConfig == null) {
            return;
        }
        List<String> ids = new ArrayList<>(definitions.keySet());
        for (String id : ids) {
            UUID owner = owners.get(id);
            dataConfig.set("owners." + id, owner == null ? null : owner.toString());
            Progress value = progress.computeIfAbsent(id, ignored -> new Progress());
            dataConfig.set("progress." + id + ".kills", value.kills);
            dataConfig.set("progress." + id + ".damage-dealt", value.damageDealt);
            dataConfig.set("progress." + id + ".damage-taken", value.damageTaken);
            dataConfig.set("progress." + id + ".discoveries", value.discoveries);
            dataConfig.set("lost." + id + ".until", lostUntil.get(id));
            dataConfig.set("raid." + id + ".ready", raidReady.contains(id));
        }
        for (Map.Entry<String, Long> entry : chestAvailableAt.entrySet()) {
            dataConfig.set("chest-cooldowns." + entry.getKey(), entry.getValue());
        }
        try {
            dataConfig.save(dataFile);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Не удалось сохранить data.yml", e);
        }
    }

    private static final class Progress {
        private int kills;
        private double damageDealt;
        private double damageTaken;
        private int discoveries;
    }
}
