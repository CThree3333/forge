package forge.adventure.util;

import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.testng.AssertJUnit.assertEquals;
import static org.testng.AssertJUnit.assertTrue;

/**
 * 端到端数据路径验证：把真实提交的 zh-CN.properties 以游戏运行时相同的方式
 * （UTF-8 -> AdventureI18N.loadFrom -> tr/trText）读入，断言 Shandalar 切片译文
 * 正确解析、未译条目回退英文。不依赖 libGDX 运行时，因此可在 CI/单测中跑。
 */
public class AdventureI18NIntegrationTest {

    private AdventureI18N i18n;

    @BeforeClass
    public void load() throws Exception {
        // surefire 的工作目录是模块目录 forge-gui-mobile；译文位于同级 forge-gui 下。
        Path file = null;
        for (String candidate : new String[]{
                "../forge-gui/res/adventure/common/localization/zh-CN.properties",
                "forge-gui/res/adventure/common/localization/zh-CN.properties"}) {
            Path p = Paths.get(candidate);
            if (Files.exists(p)) { file = p; break; }
        }
        assertTrue("找不到 zh-CN.properties（cwd=" + Paths.get("").toAbsolutePath() + "）", file != null);
        i18n = new AdventureI18N();
        try (Reader r = new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8)) {
            i18n.loadFrom(r);
        }
    }

    @Test
    public void itemSliceResolvesToChinese() {
        assertEquals("挑战金币", i18n.tr("item", "ChallengeCoin", "Challenge Coin"));
        assertEquals("一枚沉甸甸的金币", i18n.tr("item_desc", "ChallengeCoin", "A heavy coin made of gold"));
        assertEquals("多诺万爵士的护符", i18n.tr("item", "SirDonovansAmulet", "Sir Donovan's Amulet"));
    }

    @Test
    public void enemySliceResolvesToChinese() {
        // key 由英文名 slug 化而来，与 EnemyData.getDisplayName() 运行时一致
        assertEquals("深渊男爵", i18n.tr("enemy", AdventureI18N.slug("Abyssal Baron"), "Abyssal Baron"));
        assertEquals("巨龙", i18n.tr("enemy", AdventureI18N.slug("Dragon"), "Dragon"));
    }

    @Test
    public void poiSliceResolvesToChinese() {
        assertEquals("鹰巢", i18n.tr("poi", AdventureI18N.slug("Aerie"), "Aerie"));
    }

    @Test
    public void dialogContentKeyPathResolvesToChinese() {
        // trText 在 loctext 为空时走内容键；"Travel" 的内容键即 Adventure/dialog/6_xxxx
        assertEquals("旅行", i18n.trText("", "Travel"));
        assertEquals("离开", i18n.trText("", "Leave"));
    }

    @Test
    public void untranslatedEntriesFallBackToEnglish() {
        // 切片之外的敌人未翻译 -> 回退英文，绝不空白
        String s = i18n.tr("enemy", AdventureI18N.slug("Goblin Balloon Brigade"), "Goblin Balloon Brigade");
        assertTrue("未译条目应回退英文而非空", s != null && !s.isEmpty());
        // 完全不存在的 key -> 回退传入英文
        assertEquals("Totally Unknown", i18n.tr("enemy", "DefinitelyNotAKey", "Totally Unknown"));
    }
}
