package kz.aether.artifacts;

import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Главный класс плагина "Артефакты Мира" для AETHER SMP.
 *
 * Добавляет три уникальных, существующих в единственном экземпляре
 * предмета с собственными способностями:
 *   - Клинок Разлома (рывок)
 *   - Компас Странника (поиск сокровищ)
 *   - Сердце Феникса (исцеление, привязан к владельцу)
 */
public final class AetherArtifactsPlugin extends JavaPlugin {

    private ArtifactManager artifactManager;

    @Override
    public void onEnable() {
        this.artifactManager = new ArtifactManager(this);
        this.artifactManager.loadData();

        ArtifactListener listener = new ArtifactListener(this, artifactManager);
        getServer().getPluginManager().registerEvents(listener, this);
        listener.restoreLossTimers();
        getServer().getScheduler().runTaskTimer(this, artifactManager::saveData, 20L * 60, 20L * 60);
        for (Player player : getServer().getOnlinePlayers()) {
            listener.migrateLegacyPhoenixArtifact(player);
        }

        ArtifactCommand command = new ArtifactCommand(artifactManager);
        getCommand("artifact").setExecutor(command);
        getCommand("artifact").setTabCompleter(command);

        getLogger().info("AetherArtifacts включён. Загружено артефактов: " + artifactManager.getDefinitions().size());
    }

    @Override
    public void onDisable() {
        if (artifactManager != null) {
            artifactManager.saveData();
        }
        getLogger().info("AetherArtifacts выключен, данные сохранены.");
    }

    public ArtifactManager getArtifactManager() {
        return artifactManager;
    }
}

