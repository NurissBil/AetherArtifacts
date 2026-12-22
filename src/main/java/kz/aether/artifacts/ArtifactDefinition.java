package kz.aether.artifacts;

import org.bukkit.Material;

import java.util.List;

/**
 * Статическое описание одного артефакта мира: как он называется,
 * из чего сделан предмет, что написано в лоре и какая у него способность.
 */
public final class ArtifactDefinition {

    private final String id;
    private final String displayName;
    private final Material material;
    private final List<String> lore;
    private final AbilityType ability;
    private final int cooldownSeconds;
    private final boolean soulbound;

    public ArtifactDefinition(String id, String displayName, Material material,
                               List<String> lore, AbilityType ability,
                               int cooldownSeconds, boolean soulbound) {
        this.id = id;
        this.displayName = displayName;
        this.material = material;
        this.lore = lore;
        this.ability = ability;
        this.cooldownSeconds = cooldownSeconds;
        this.soulbound = soulbound;
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Material getMaterial() {
        return material;
    }

    public List<String> getLore() {
        return lore;
    }

    public AbilityType getAbility() {
        return ability;
    }

    public int getCooldownSeconds() {
        return cooldownSeconds;
    }

    public boolean isSoulbound() {
        return soulbound;
    }
}
