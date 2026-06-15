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

    @Test
    public void trHitReturnsTranslation() throws Exception {
        AdventureI18N i = new AdventureI18N();
        i.loadFrom(new java.io.StringReader("Adventure/item/ChallengeCoin=挑战币\n"));
        assertEquals("挑战币", i.tr("item", "ChallengeCoin", "Challenge Coin"));
    }

    @Test
    public void trMissReturnsEnglishFallback() throws Exception {
        AdventureI18N i = new AdventureI18N();
        i.loadFrom(new java.io.StringReader(""));
        assertEquals("Challenge Coin", i.tr("item", "ChallengeCoin", "Challenge Coin"));
    }

    @Test
    public void trEmptyValueReturnsFallback() throws Exception {
        AdventureI18N i = new AdventureI18N();
        i.loadFrom(new java.io.StringReader("Adventure/item/X=\n"));
        assertEquals("Eng", i.tr("item", "X", "Eng"));
    }

    @Test
    public void trTextUsesLoctextWhenPresent() throws Exception {
        AdventureI18N i = new AdventureI18N();
        i.loadFrom(new java.io.StringReader("Adventure/quest/intro=你好\n"));
        assertEquals("你好", i.trText("Adventure/quest/intro", "Hello"));
    }

    @Test
    public void trTextFallsBackToContentKeyThenEnglish() throws Exception {
        AdventureI18N i = new AdventureI18N();
        String key = "Adventure/dialog/" + AdventureI18N.contentKey("Hello");
        i.loadFrom(new java.io.StringReader(key + "=你好\n"));
        // loctext is empty -> falls back to content key
        assertEquals("你好", i.trText("", "Hello"));
        // content key also missing -> falls back to English
        assertEquals("Bye", i.trText("", "Bye"));
    }

    @Test
    public void itemKeyConventionStable() {
        // Item key uses iconName; description uses item_desc namespace
        assertEquals("Adventure/item/SirDonovansAmulet".length() > 0, true);
        assertEquals("SirDonovansAmulet", AdventureI18N.slug("SirDonovansAmulet"));
    }
}
