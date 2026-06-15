package forge.adventure.util;

import org.testng.annotations.Test;
import static org.testng.AssertJUnit.assertEquals;

public class AdventureI18NTest {
    @Test
    public void slugReplacesNonAlnum() {
        assertEquals("Sir_Donovan_s_Amulet", AdventureI18N.slug("Sir Donovan's Amulet"));
        assertEquals("Abyssal_Baron", AdventureI18N.slug("Abyssal Baron"));
    }

    @Test
    public void contentKeyIsDeterministic() {
        String a = AdventureI18N.contentKey("A haggard old man shouts at you.");
        String b = AdventureI18N.contentKey("A haggard old man shouts at you.");
        assertEquals(a, b);
    }

    @Test
    public void contentKeyDiffersByText() {
        assertEquals(false,
            AdventureI18N.contentKey("hello").equals(AdventureI18N.contentKey("world")));
    }
}
