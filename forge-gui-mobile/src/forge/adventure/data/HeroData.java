package forge.adventure.data;

/**
 * Data class that will be used to read Json configuration files
 * BiomeData
 * contains the information possible hero sprite
 */
public class HeroData {
    public String name;
    public String female;
    public String male;
    public String femaleAvatar;
    public String maleAvatar;

    /** UI display name (Chinese if available); name field stays as the English logic ID. */
    public String getDisplayName() {
        return forge.adventure.util.AdventureI18N.instance().tr("hero", forge.adventure.util.AdventureI18N.slug(name), name);
    }
}
