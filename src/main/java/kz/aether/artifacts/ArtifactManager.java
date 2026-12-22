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
        meta.setLore(def.getLore());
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
        if (owner == null) {
            owners.remove(artifactId);
        } else {
            owners.put(artifactId, owner);
        }
        saveData();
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
    }

    public void saveData() {
        if (dataConfig == null) {
            return;
        }
        List<String> ids = new ArrayList<>(definitions.keySet());
        for (String id : ids) {
            UUID owner = owners.get(id);
            dataConfig.set("owners." + id, owner == null ? null : owner.toString());
        }
        try {
            dataConfig.save(dataFile);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Не удалось сохранить data.yml", e);
        }
    }
}

