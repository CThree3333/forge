package forge.adventure.editor.i18n;

import org.testng.annotations.Test;
import java.util.LinkedHashMap;
import static org.testng.AssertJUnit.assertEquals;

public class AdventureI18NExtractorTest {
    @Test
    public void extractsItemNameAndDescKeys() {
        String json = "[{\"name\":\"Challenge Coin\",\"description\":\"A heavy coin\",\"iconName\":\"ChallengeCoin\"}]";
        LinkedHashMap<String,String> out = new LinkedHashMap<>();
        AdventureI18NExtractor.extractItems(json, out);
        assertEquals("Challenge Coin", out.get("Adventure/item/ChallengeCoin"));
        assertEquals("A heavy coin", out.get("Adventure/item_desc/ChallengeCoin"));
    }

    @Test
    public void extractEnemyNameKey() {
        String json = "[{\"name\":\"Abyssal Baron\"}]";
        LinkedHashMap<String,String> out = new LinkedHashMap<>();
        AdventureI18NExtractor.extractEnemies(json, out);
        assertEquals("Abyssal Baron", out.get("Adventure/enemy/Abyssal_Baron"));
    }

    @Test
    public void idempotentMerge_keepsExistingTranslation() {
        LinkedHashMap<String,String> existing = new LinkedHashMap<>();
        existing.put("Adventure/item/ChallengeCoin", "挑战币"); // 已译
        LinkedHashMap<String,String> fresh = new LinkedHashMap<>();
        fresh.put("Adventure/item/ChallengeCoin", "Challenge Coin");
        fresh.put("Adventure/item/New", "New Item");
        LinkedHashMap<String,String> merged = AdventureI18NExtractor.merge(existing, fresh);
        assertEquals("挑战币", merged.get("Adventure/item/ChallengeCoin")); // 保留译文
        assertEquals("New Item", merged.get("Adventure/item/New"));                     // 新增英文 stub
    }
}
