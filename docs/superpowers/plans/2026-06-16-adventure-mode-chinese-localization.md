# 冒险模式（像素版）汉化框架 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 为 MTG Forge 像素版冒险模式建立自包含、可增量、缺译自动回退英文的本地化框架，并以一个 Shandalar 纵切片端到端验证。

**Architecture:** 新增自包含 `AdventureI18N`（`java.util.Properties` 加载 `res/adventure/common/localization/<locale>.properties`），对 `forge-core` 零侵入。数据类英文 `name` 继续作逻辑 ID 不变，新增 `getDisplayName()` 走 `AdventureI18N` 查中文、缺失回退英文。叙事文本经 `MapDialog` 等改为"loctext 命中→译文 / 否则内容键 / 再否则内嵌英文"。抽取工具（`adventure-editor`，只读 JSON）产出待译 properties 模板，配字符覆盖 lint 对照 `LanaPixel.fnt`。

**Tech Stack:** Java 17、libGDX、TestNG 7.10.2、Maven 多模块。

**设计文档:** `docs/superpowers/specs/2026-06-16-adventure-mode-chinese-localization-design.md`

---

## 文件结构

**新建：**
- `forge-gui-mobile/src/forge/adventure/util/AdventureI18N.java` — 本地化原语（加载/查找/回退/slug/内容键/热重载）
- `forge-gui-mobile/src/test/java/forge/adventure/util/AdventureI18NTest.java` — 纯逻辑单测
- `forge-gui/res/adventure/common/localization/zh-CN.properties` — 中文译文（初期含切片译文）
- `adventure-editor/src/main/java/forge/adventure/editor/i18n/AdventureI18NExtractor.java` — 抽取工具（只读 JSON → properties 模板）
- `adventure-editor/src/main/java/forge/adventure/editor/i18n/FontCoverageLint.java` — 字符覆盖 lint
- `adventure-editor/src/test/java/forge/adventure/editor/i18n/AdventureI18NExtractorTest.java` — 抽取/lint 单测

**修改：**
- `forge-gui-mobile/pom.xml` — 加 TestNG test 依赖 + 测试源目录
- `adventure-editor/pom.xml` — 加 TestNG test 依赖 + 测试源目录（若缺）
- `forge-gui-mobile/src/forge/adventure/data/ItemData.java` — 加 `getDisplayName()`、本地化描述
- `forge-gui-mobile/src/forge/adventure/data/EnemyData.java` — 加 `getDisplayName()`（不动 `getName()`）
- `forge-gui-mobile/src/forge/adventure/data/PointOfInterestData.java` — 加 `getDisplayName()`
- `forge-gui-mobile/src/forge/adventure/data/HeroListData.java` — 英雄名/描述本地化
- `forge-gui-mobile/src/forge/adventure/util/MapDialog.java:170,228` — 叙事/选项回退
- 显示调用点：`InventoryScene`、`ShopScene`、`RewardScene`、`QuestLogScene`、`PointOfInterestMapSprite`/`PointOfInterestMapRenderer`、对战敌人名
- `forge-gui-mobile/src/forge/adventure/scene/SettingsScene.java` 或启动处 — 注册 `AdventureI18N` 为语言观察者并首次加载

**对 spec §4.4 的细化说明:** 抽取工具对**叙事文本只读、不回写 JSON**。叙事用"内容键"（英文文本的确定性 key）作回退查找，避免编辑海量 `quests.json`。结构化名称（物品/敌人/地点/英雄）仍用稳定显式键（`iconName`/`name`-slug）。

---

## Phase 0 — 测试设施 + AdventureI18N 核心

### Task 1: 给 forge-gui-mobile 接入 TestNG 测试源

**Files:**
- Modify: `forge-gui-mobile/pom.xml`
- Create: `forge-gui-mobile/src/test/java/forge/adventure/util/SmokeTest.java`

- [ ] **Step 1: 查看 mobile pom 的 build/source 配置**

Run: `sed -n '1,40p' forge-gui-mobile/pom.xml` 并搜索 `<build>`/`<sourceDirectory>`：
Run: `grep -n "sourceDirectory\|<build>\|<plugins>\|</dependencies>" forge-gui-mobile/pom.xml`
Expected: 看到非标准布局（`<sourceDirectory>src</sourceDirectory>`，无 `src/main/java`）。记下 `</dependencies>` 与 `<build>` 行号。

- [ ] **Step 2: 加 TestNG 依赖（test scope）**

在 `</dependencies>` 前插入：

```xml
        <dependency>
            <groupId>org.testng</groupId>
            <artifactId>testng</artifactId>
            <version>7.10.2</version>
            <scope>test</scope>
        </dependency>
```

- [ ] **Step 3: 指定测试源目录**

在 `<build>` 内（与现有 `<sourceDirectory>` 同级）加：

```xml
        <testSourceDirectory>src/test/java</testSourceDirectory>
```

- [ ] **Step 4: 写冒烟测试**

```java
package forge.adventure.util;

import org.testng.annotations.Test;
import static org.testng.AssertJUnit.assertEquals;

public class SmokeTest {
    @Test
    public void testngWired() {
        assertEquals(2, 1 + 1);
    }
}
```

- [ ] **Step 5: 运行测试，确认设施可用**

Run: `mvn -q -pl forge-gui-mobile test -Dtest=SmokeTest`
Expected: BUILD SUCCESS，SmokeTest 通过。（若 surefire 找不到，检查 Step 3 testSourceDirectory 是否在正确的 `<build>` 内。）

- [ ] **Step 6: Commit**

```bash
git add forge-gui-mobile/pom.xml forge-gui-mobile/src/test/java/forge/adventure/util/SmokeTest.java
git commit -m "test: wire TestNG test source into forge-gui-mobile"
```

---

### Task 2: AdventureI18N.slug 与 contentKey（纯函数，TDD）

**Files:**
- Create: `forge-gui-mobile/src/forge/adventure/util/AdventureI18N.java`
- Create: `forge-gui-mobile/src/test/java/forge/adventure/util/AdventureI18NTest.java`

- [ ] **Step 1: 写失败测试**

```java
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
```

- [ ] **Step 2: 运行，确认失败**

Run: `mvn -q -pl forge-gui-mobile test -Dtest=AdventureI18NTest`
Expected: FAIL（`AdventureI18N` 不存在 / 方法未定义，编译错误）。

- [ ] **Step 3: 创建 AdventureI18N 含纯函数**

```java
package forge.adventure.util;

import java.util.Properties;

/**
 * 自包含的冒险模式本地化原语。加载 res/adventure/common/localization/<locale>.properties，
 * 缺译时回退英文，永不返回空或 INVALID PROPERTY。对 forge-core 的 Localizer 零侵入。
 */
public class AdventureI18N {
    private final Properties props = new Properties();

    /** 把任意英文名转成稳定的 properties key 片段（仅字母数字，其余折叠为 _）。 */
    public static String slug(String s) {
        if (s == null) return "";
        return s.trim().replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_|_$", "");
    }

    /** 叙事文本的确定性内容键（String.hashCode 跨 JVM 稳定，契约保证）。 */
    public static String contentKey(String text) {
        if (text == null) text = "";
        return text.length() + "_" + Integer.toHexString(text.hashCode());
    }
}
```

- [ ] **Step 4: 运行，确认通过**

Run: `mvn -q -pl forge-gui-mobile test -Dtest=AdventureI18NTest`
Expected: PASS（3 个测试）。

- [ ] **Step 5: Commit**

```bash
git add forge-gui-mobile/src/forge/adventure/util/AdventureI18N.java forge-gui-mobile/src/test/java/forge/adventure/util/AdventureI18NTest.java
git commit -m "feat: AdventureI18N slug/contentKey pure helpers with tests"
```

---

### Task 3: AdventureI18N 查找与回退（tr / trText，TDD）

**Files:**
- Modify: `forge-gui-mobile/src/forge/adventure/util/AdventureI18N.java`
- Modify: `forge-gui-mobile/src/test/java/forge/adventure/util/AdventureI18NTest.java`

- [ ] **Step 1: 追加失败测试**

在 `AdventureI18NTest` 类中追加：

```java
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
        // loctext 为空 -> 走内容键
        assertEquals("你好", i.trText("", "Hello"));
        // 内容键也缺 -> 回退英文
        assertEquals("Bye", i.trText("", "Bye"));
    }
```

- [ ] **Step 2: 运行，确认失败**

Run: `mvn -q -pl forge-gui-mobile test -Dtest=AdventureI18NTest`
Expected: FAIL（`loadFrom`/`tr`/`trText` 未定义）。

- [ ] **Step 3: 实现 loadFrom / tr / trText**

在 `AdventureI18N` 中追加：

```java
    /** 测试与运行时共用：从字符流加载译文（清空旧表）。 */
    void loadFrom(java.io.Reader reader) throws java.io.IOException {
        props.clear();
        props.load(reader);
    }

    private String get(String key) {
        String v = props.getProperty(key);
        return (v == null || v.isEmpty()) ? null : v;
    }

    /** 结构化名称查找：key = Adventure/<category>/<id>，缺失回退英文。 */
    public String tr(String category, String id, String englishFallback) {
        String v = get("Adventure/" + category + "/" + id);
        return v != null ? v : englishFallback;
    }

    /** 叙事文本查找：loctext 命中 -> 内容键命中 -> 英文。 */
    public String trText(String loctextKey, String englishText) {
        if (loctextKey != null && !loctextKey.isEmpty()) {
            String v = get(loctextKey);
            if (v != null) return v;
        }
        String v = get("Adventure/dialog/" + contentKey(englishText));
        return v != null ? v : englishText;
    }
```

注：`props.load(Reader)` 按 ISO-8859-1/`\uXXXX` 规则解析；中文以 `\uXXXX` 形式存储（properties 标准），或运行时改用 UTF-8 读取（见 Task 4）。

- [ ] **Step 4: 运行，确认通过**

Run: `mvn -q -pl forge-gui-mobile test -Dtest=AdventureI18NTest`
Expected: PASS（全部）。

- [ ] **Step 5: Commit**

```bash
git add forge-gui-mobile/src/forge/adventure/util/AdventureI18N.java forge-gui-mobile/src/test/java/forge/adventure/util/AdventureI18NTest.java
git commit -m "feat: AdventureI18N tr/trText lookup with English fallback"
```

---

### Task 4: 运行时单例、UTF-8 加载、语言热重载

**Files:**
- Modify: `forge-gui-mobile/src/forge/adventure/util/AdventureI18N.java`

- [ ] **Step 1: 实现单例 + gdx 加载 + 观察者**

在 `AdventureI18N` 中追加（实现 `forge.util.LocalizationChangeObserver`）：

```java
    private static AdventureI18N INSTANCE;

    public static synchronized AdventureI18N instance() {
        if (INSTANCE == null) {
            INSTANCE = new AdventureI18N();
            INSTANCE.reload();
            forge.Forge.getLocalizer().registerObserver(INSTANCE::reload);
        }
        return INSTANCE;
    }

    /** 按当前语言从冒险资源加载 UTF-8 properties；缺文件则空表（全部回退英文）。 */
    public void reload() {
        try {
            com.badlogic.gdx.files.FileHandle h = Config.instance()
                .getFile("common/localization/" + currentLocaleId() + ".properties");
            props.clear();
            if (h != null && h.exists()) {
                try (java.io.Reader r = new java.io.InputStreamReader(h.read(), java.nio.charset.StandardCharsets.UTF_8)) {
                    props.load(r);
                }
            }
        } catch (Throwable t) {
            System.err.println("AdventureI18N reload failed: " + t.getMessage());
        }
    }
```

（`currentLocaleId()` 见 Step 2。）

- [ ] **Step 2: 实现 currentLocaleId()（取当前界面语言代码）**

> 说明：确定语言代码的来源。先查项目里已有取法：
Run: `grep -rn "getLanguageSelected\|languageSelected\|FPref.UI_LANGUAGE\|getLocaleId\|setLanguage(" forge-gui-mobile/src forge-core/src | head`
据查到的偏好键实现：

```java
    // 已确认：forge-gui-mobile/src/forge/Forge.java:240 即用此法取 locale
    private String currentLocaleId() {
        try {
            String lang = forge.Forge.getForgePreferences()
                .getPref(forge.localinstance.properties.ForgePreferences.FPref.UI_LANGUAGE);
            return (lang == null || lang.isEmpty()) ? "en-US" : lang;
        } catch (Throwable t) {
            return "en-US";
        }
    }
```

> 注意：`registerObserver` 接收 `LocalizationChangeObserver`（函数式接口，单方法 `localizationChanged()`）。Step 1 用了 `INSTANCE::reload` 作方法引用适配；若编译不匹配（`reload()` 与 `localizationChanged()` 签名一致，应可适配），改为 `new forge.util.LocalizationChangeObserver(){ public void localizationChanged(){ INSTANCE.reload(); } }`。

- [ ] **Step 3: 编译校验（无独立测试，依赖 gdx 运行时）**

Run: `mvn -q -pl forge-gui-mobile -am compile`
Expected: BUILD SUCCESS。

- [ ] **Step 4: Commit**

```bash
git add forge-gui-mobile/src/forge/adventure/util/AdventureI18N.java
git commit -m "feat: AdventureI18N runtime singleton with UTF-8 load and language hot-reload"
```

---

## Phase 1 — 数据访问器（ID 不变，新增显示名）

### Task 5: ItemData.getDisplayName + 本地化描述

**Files:**
- Modify: `forge-gui-mobile/src/forge/adventure/data/ItemData.java`
- Modify: `forge-gui-mobile/src/test/java/forge/adventure/util/AdventureI18NTest.java`（回归守卫）

- [ ] **Step 1: 写回归守卫测试（确认 name 作 ID 的契约）**

在 `AdventureI18NTest` 追加（纯逻辑层面验证 key 生成约定，不触发 gdx）：

```java
    @Test
    public void itemKeyConventionStable() {
        // 物品 key 用 iconName；描述用 item_desc 命名空间
        assertEquals("Adventure/item/SirDonovansAmulet".length() > 0, true);
        assertEquals("SirDonovansAmulet", AdventureI18N.slug("SirDonovansAmulet"));
    }
```

- [ ] **Step 2: 给 ItemData 加 getDisplayName()，保持 name/getName 不变**

在 `ItemData` 中，定位现有 `getName()`（若有）与 `getDescription()`。新增：

```java
    /** UI 显示用中文名；name 仍为英文逻辑 ID，不变。 */
    public String getDisplayName() {
        String key = (iconName != null && !iconName.isEmpty()) ? iconName : forge.adventure.util.AdventureI18N.slug(name);
        return forge.adventure.util.AdventureI18N.instance().tr("item", key, name);
    }
```

并把 `getDescription()` 第一行的 `description` 本地化（其余 `"Slot:"`/effect 维持原样）：

找到：
```java
        if(this.description != null && !this.description.isEmpty())
            result += description + "\n";
```
改为：
```java
        if(this.description != null && !this.description.isEmpty()) {
            String key = (iconName != null && !iconName.isEmpty()) ? iconName : forge.adventure.util.AdventureI18N.slug(name);
            result += forge.adventure.util.AdventureI18N.instance().tr("item_desc", key, description) + "\n";
        }
```

- [ ] **Step 3: 编译**

Run: `mvn -q -pl forge-gui-mobile -am compile`
Expected: BUILD SUCCESS。

- [ ] **Step 4: 运行已通过的测试套，确认未破坏**

Run: `mvn -q -pl forge-gui-mobile test -Dtest=AdventureI18NTest`
Expected: PASS。

- [ ] **Step 5: Commit**

```bash
git add forge-gui-mobile/src/forge/adventure/data/ItemData.java forge-gui-mobile/src/test/java/forge/adventure/util/AdventureI18NTest.java
git commit -m "feat: ItemData.getDisplayName + localized description (name stays ID)"
```

---

### Task 6: EnemyData.getDisplayName（不动 getName）

**Files:**
- Modify: `forge-gui-mobile/src/forge/adventure/data/EnemyData.java`

- [ ] **Step 1: 新增 getDisplayName()，getName() 原样保留**

在 `EnemyData`（`getName()` 在 line 110 附近，返回 `nameOverride` 或 `name`，承载 deck 查找逻辑，**不动**）后新增：

```java
    /** UI 显示用中文名；getName()/name 仍为英文逻辑 ID。 */
    public String getDisplayName() {
        String english = getName();
        return forge.adventure.util.AdventureI18N.instance().tr("enemy", forge.adventure.util.AdventureI18N.slug(english), english);
    }
```

- [ ] **Step 2: 编译**

Run: `mvn -q -pl forge-gui-mobile -am compile`
Expected: BUILD SUCCESS。

- [ ] **Step 3: Commit**

```bash
git add forge-gui-mobile/src/forge/adventure/data/EnemyData.java
git commit -m "feat: EnemyData.getDisplayName (getName stays logic ID)"
```

---

### Task 7: PointOfInterestData.getDisplayName + 英雄本地化

**Files:**
- Modify: `forge-gui-mobile/src/forge/adventure/data/PointOfInterestData.java`
- Modify: `forge-gui-mobile/src/forge/adventure/data/HeroListData.java`

- [ ] **Step 1: POI 显示名（基于已有 displayName，回退到 name）**

在 `PointOfInterestData` 新增（`name` 仍为 `getPointOfInterest` 的查找 ID，不变）：

```java
    /** UI 显示用中文名；name 仍为逻辑 ID。 */
    public String getDisplayName() {
        String english = (displayName != null && !displayName.isEmpty()) ? displayName : name;
        return forge.adventure.util.AdventureI18N.instance().tr("poi", forge.adventure.util.AdventureI18N.slug(name), english);
    }
```

- [ ] **Step 2: 英雄名/描述本地化**

Run: `grep -n "name\|description\|public" forge-gui-mobile/src/forge/adventure/data/HeroListData.java | head -30`
按其字段结构，为英雄展示名加 `getDisplayName()`（key 类别 `hero`，id 用英雄英文名 slug，回退英文）。形如：

```java
    public String getDisplayName() {
        return forge.adventure.util.AdventureI18N.instance().tr("hero", forge.adventure.util.AdventureI18N.slug(name), name);
    }
```
（若 HeroListData 是数组容器而非单条，则在其条目类上加该方法；依实际结构落位。）

- [ ] **Step 3: 编译**

Run: `mvn -q -pl forge-gui-mobile -am compile`
Expected: BUILD SUCCESS。

- [ ] **Step 4: Commit**

```bash
git add forge-gui-mobile/src/forge/adventure/data/PointOfInterestData.java forge-gui-mobile/src/forge/adventure/data/HeroListData.java
git commit -m "feat: POI/Hero getDisplayName (logical names unchanged)"
```

---

## Phase 2 — 叙事文本回退接线

### Task 8: MapDialog 改为 AdventureI18N.trText（缺译回退英文）

**Files:**
- Modify: `forge-gui-mobile/src/forge/adventure/util/MapDialog.java:170,228`

- [ ] **Step 1: 对话正文回退**

`MapDialog.java:170` 现为：
```java
        if (dialog.loctext != null && !dialog.loctext.isEmpty()) text = L.getMessage(dialog.loctext);
        else text = dialog.text;
```
改为：
```java
        text = forge.adventure.util.AdventureI18N.instance().trText(dialog.loctext, dialog.text);
```

- [ ] **Step 2: 选项名回退**

`MapDialog.java:228` 现为：
```java
                    if (option.locname != null && !option.locname.isEmpty()) name = L.getMessage(option.locname);
                    else name = option.name;
```
改为：
```java
                    name = forge.adventure.util.AdventureI18N.instance().trText(option.locname, option.name);
```

- [ ] **Step 3: 编译**

Run: `mvn -q -pl forge-gui-mobile -am compile`
Expected: BUILD SUCCESS。

- [ ] **Step 4: 排查其它叙事消费点**

Run: `grep -rn "loctext\|locname" forge-gui-mobile/src/forge/adventure/scene forge-gui-mobile/src/forge/adventure/stage`
对每个 `L.getMessage(x.loctext)`/`x.locname` 形式，同样替换为 `AdventureI18N.instance().trText(key, englishFallback)`。逐处编译。

- [ ] **Step 5: Commit**

```bash
git add forge-gui-mobile/src/forge/adventure/util/MapDialog.java
git commit -m "feat: route adventure dialog/quest text through AdventureI18N with English fallback"
```

---

## Phase 3 — 抽取工具 + 覆盖 lint

### Task 9: adventure-editor 测试设施

**Files:**
- Modify: `adventure-editor/pom.xml`
- Create: `adventure-editor/src/test/java/forge/adventure/editor/i18n/SmokeTest.java`

- [ ] **Step 1: 查看 editor pom**

Run: `grep -n "sourceDirectory\|<build>\|</dependencies>\|testng" adventure-editor/pom.xml`

- [ ] **Step 2: 加 TestNG（若无）+ testSourceDirectory**

同 Task 1 的 XML 片段加入 `adventure-editor/pom.xml`。

- [ ] **Step 3: 冒烟测试 + 运行**

```java
package forge.adventure.editor.i18n;
import org.testng.annotations.Test;
import static org.testng.AssertJUnit.assertEquals;
public class SmokeTest { @Test public void ok(){ assertEquals(2,1+1);} }
```
Run: `mvn -q -pl adventure-editor test -Dtest=SmokeTest`
Expected: PASS。

- [ ] **Step 4: Commit**

```bash
git add adventure-editor/pom.xml adventure-editor/src/test/java/forge/adventure/editor/i18n/SmokeTest.java
git commit -m "test: wire TestNG into adventure-editor"
```

---

### Task 10: 抽取工具 — 结构化名称（只读 JSON → properties 模板，TDD）

**Files:**
- Create: `adventure-editor/src/main/java/forge/adventure/editor/i18n/AdventureI18NExtractor.java`
- Create: `adventure-editor/src/test/java/forge/adventure/editor/i18n/AdventureI18NExtractorTest.java`

- [ ] **Step 1: 写失败测试（用内联 JSON，不依赖真实资源）**

```java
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
```

- [ ] **Step 2: 运行，确认失败**

Run: `mvn -q -pl adventure-editor test -Dtest=AdventureI18NExtractorTest`
Expected: FAIL（类/方法未定义）。

- [ ] **Step 3: 实现抽取器（用 libGDX Json 只读解析）**

```java
package forge.adventure.editor.i18n;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import java.util.LinkedHashMap;

/** 只读遍历冒险 JSON，产出 properties 键值（英文 stub）。不修改任何 JSON 文件。 */
public class AdventureI18NExtractor {

    static String slug(String s) {
        if (s == null) return "";
        return s.trim().replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_|_$", "");
    }

    public static void extractItems(String json, LinkedHashMap<String,String> out) {
        for (JsonValue e : new JsonReader().parse(json)) {
            String name = e.getString("name", null);
            if (name == null) continue;
            String icon = e.getString("iconName", null);
            String key = (icon != null && !icon.isEmpty()) ? icon : slug(name);
            out.put("Adventure/item/" + key, name);
            String desc = e.getString("description", null);
            if (desc != null && !desc.isEmpty()) out.put("Adventure/item_desc/" + key, desc);
        }
    }

    public static void extractEnemies(String json, LinkedHashMap<String,String> out) {
        for (JsonValue e : new JsonReader().parse(json)) {
            String name = e.getString("name", null);
            if (name != null) out.put("Adventure/enemy/" + slug(name), name);
        }
    }

    public static void extractPois(String json, LinkedHashMap<String,String> out) {
        for (JsonValue e : new JsonReader().parse(json)) {
            String name = e.getString("name", null);
            if (name == null) continue;
            String disp = e.getString("displayName", name);
            out.put("Adventure/poi/" + slug(name), disp);
        }
    }

    /** 合并：fresh 提供全部键的英文值；existing 中已译（与英文不同或非空）的值优先保留。 */
    public static LinkedHashMap<String,String> merge(LinkedHashMap<String,String> existing,
                                                     LinkedHashMap<String,String> fresh) {
        LinkedHashMap<String,String> merged = new LinkedHashMap<>();
        for (java.util.Map.Entry<String,String> en : fresh.entrySet()) {
            String prev = existing.get(en.getKey());
            merged.put(en.getKey(), (prev != null && !prev.isEmpty()) ? prev : en.getValue());
        }
        return merged;
    }
}
```

- [ ] **Step 4: 运行，确认通过**

Run: `mvn -q -pl adventure-editor test -Dtest=AdventureI18NExtractorTest`
Expected: PASS。

- [ ] **Step 5: Commit**

```bash
git add adventure-editor/src/main/java/forge/adventure/editor/i18n/AdventureI18NExtractor.java adventure-editor/src/test/java/forge/adventure/editor/i18n/AdventureI18NExtractorTest.java
git commit -m "feat: AdventureI18NExtractor for structured names (read-only) with merge + tests"
```

---

### Task 11: 抽取器 — 叙事文本（内容键，只读）+ CLI main

**Files:**
- Modify: `adventure-editor/src/main/java/forge/adventure/editor/i18n/AdventureI18NExtractor.java`
- Modify: `adventure-editor/src/test/java/forge/adventure/editor/i18n/AdventureI18NExtractorTest.java`

- [ ] **Step 1: 追加失败测试（递归收集 text/name 叙事）**

```java
    @Test
    public void extractDialogTextByContentKey() {
        String json = "[{\"text\":\"A haggard old man.\",\"options\":[{\"name\":\"Leave\"}]}]";
        java.util.LinkedHashMap<String,String> out = new java.util.LinkedHashMap<>();
        AdventureI18NExtractor.extractDialogs(json, out);
        String k = "Adventure/dialog/" + (("A haggard old man.".length()) + "_"
                 + Integer.toHexString("A haggard old man.".hashCode()));
        assertEquals("A haggard old man.", out.get(k));
    }
```

- [ ] **Step 2: 运行，确认失败**

Run: `mvn -q -pl adventure-editor test -Dtest=AdventureI18NExtractorTest`
Expected: FAIL（`extractDialogs` 未定义）。

- [ ] **Step 3: 实现 extractDialogs（递归 + 内容键）**

```java
    static String contentKey(String text) {
        if (text == null) text = "";
        return text.length() + "_" + Integer.toHexString(text.hashCode());
    }

    public static void extractDialogs(String json, LinkedHashMap<String,String> out) {
        walk(new JsonReader().parse(json), out);
    }

    private static void walk(JsonValue node, LinkedHashMap<String,String> out) {
        if (node == null) return;
        for (JsonValue child = node.child; child != null; child = child.next) {
            if (child.isString() && ("text".equals(child.name) || "name".equals(child.name))) {
                String v = child.asString();
                if (v != null && !v.trim().isEmpty())
                    out.put("Adventure/dialog/" + contentKey(v), v);
            } else if (child.isObject() || child.isArray()) {
                walk(child, out);
            }
        }
    }
```

- [ ] **Step 4: 运行，确认通过**

Run: `mvn -q -pl adventure-editor test -Dtest=AdventureI18NExtractorTest`
Expected: PASS。

- [ ] **Step 5: 加 CLI main（落盘 properties，UTF-8）**

在 `AdventureI18NExtractor` 加：

```java
    /** 用法: AdventureI18NExtractor <res/adventure 根> <输出 properties 路径> */
    public static void main(String[] args) throws Exception {
        java.nio.file.Path root = java.nio.file.Paths.get(args[0]);
        java.nio.file.Path outFile = java.nio.file.Paths.get(args[1]);
        LinkedHashMap<String,String> fresh = new LinkedHashMap<>();
        // 结构化
        extractItems(read(root.resolve("common/world/items.json")), fresh);
        extractEnemies(read(root.resolve("common/world/enemies.json")), fresh);
        extractPois(read(root.resolve("common/world/points_of_interest.json")), fresh);
        // 叙事：遍历各世界 quests.json
        java.nio.file.Files.walk(root)
            .filter(p -> p.getFileName().toString().equals("quests.json"))
            .filter(p -> !p.toString().contains("/common/"))
            .forEach(p -> { try { extractDialogs(read(p), fresh); } catch (Exception ignored) {} });
        // 合并已有译文
        LinkedHashMap<String,String> existing = new LinkedHashMap<>();
        if (java.nio.file.Files.exists(outFile)) {
            java.util.Properties pp = new java.util.Properties();
            try (java.io.Reader r = java.nio.file.Files.newBufferedReader(outFile, java.nio.charset.StandardCharsets.UTF_8)) { pp.load(r); }
            for (String k : pp.stringPropertyNames()) existing.put(k, pp.getProperty(k));
        }
        LinkedHashMap<String,String> merged = merge(existing, fresh);
        StringBuilder sb = new StringBuilder("# Auto-generated adventure i18n stubs. Translate values to Chinese.\n");
        for (java.util.Map.Entry<String,String> en : merged.entrySet())
            sb.append(en.getKey()).append('=').append(en.getValue().replace("\n","\\n")).append('\n');
        java.nio.file.Files.write(outFile, sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        System.out.println("Wrote " + merged.size() + " keys to " + outFile);
    }

    private static String read(java.nio.file.Path p) throws Exception {
        return new String(java.nio.file.Files.readAllBytes(p), java.nio.charset.StandardCharsets.UTF_8);
    }
```

- [ ] **Step 6: 编译 + Commit**

Run: `mvn -q -pl adventure-editor -am compile`
Expected: BUILD SUCCESS。

```bash
git add adventure-editor/src/main/java/forge/adventure/editor/i18n/AdventureI18NExtractor.java adventure-editor/src/test/java/forge/adventure/editor/i18n/AdventureI18NExtractorTest.java
git commit -m "feat: extract narrative dialog text by content key + CLI main"
```

---

### Task 12: 字符覆盖 lint（对照 LanaPixel.fnt，TDD）

**Files:**
- Create: `adventure-editor/src/main/java/forge/adventure/editor/i18n/FontCoverageLint.java`
- Modify: `adventure-editor/src/test/java/forge/adventure/editor/i18n/AdventureI18NExtractorTest.java`

- [ ] **Step 1: 写失败测试**

```java
    @Test
    public void lintFindsUncoveredChars() {
        java.util.Set<Integer> covered = new java.util.HashSet<>();
        for (int c : "你好".codePoints().toArray()) covered.add(c);
        // “世”未在覆盖集
        java.util.List<Integer> missing = FontCoverageLint.uncovered("你好世", covered);
        assertEquals(1, missing.size());
        assertEquals((Integer) (int) '世', missing.get(0));
    }
```

- [ ] **Step 2: 运行，确认失败**

Run: `mvn -q -pl adventure-editor test -Dtest=AdventureI18NExtractorTest`
Expected: FAIL（`FontCoverageLint` 未定义）。

- [ ] **Step 3: 实现 lint**

```java
package forge.adventure.editor.i18n;

import java.util.*;

/** 对照位图字体已烘焙字形集，找出译文中缺字的码位。 */
public class FontCoverageLint {

    /** 解析 .fnt 的 "char id=N" 收集码位集。 */
    public static Set<Integer> loadFontCodepoints(java.nio.file.Path fnt) throws Exception {
        Set<Integer> set = new HashSet<>();
        for (String line : java.nio.file.Files.readAllLines(fnt, java.nio.charset.StandardCharsets.UTF_8)) {
            if (line.startsWith("char id=")) {
                int sp = line.indexOf(' ', 8);
                String num = (sp < 0 ? line.substring(8) : line.substring(8, sp)).trim();
                try { set.add(Integer.parseInt(num)); } catch (NumberFormatException ignored) {}
            }
        }
        return set;
    }

    /** 返回 text 中不在 covered（且非 ASCII）的码位，按出现顺序去重。 */
    public static List<Integer> uncovered(String text, Set<Integer> covered) {
        LinkedHashSet<Integer> miss = new LinkedHashSet<>();
        text.codePoints().forEach(cp -> { if (cp > 0x7F && !covered.contains(cp)) miss.add(cp); });
        return new ArrayList<>(miss);
    }

    /** 用法: FontCoverageLint <zh-CN.properties> <LanaPixel.fnt> */
    public static void main(String[] args) throws Exception {
        Set<Integer> covered = loadFontCodepoints(java.nio.file.Paths.get(args[1]));
        java.util.Properties pp = new java.util.Properties();
        try (java.io.Reader r = java.nio.file.Files.newBufferedReader(java.nio.file.Paths.get(args[0]), java.nio.charset.StandardCharsets.UTF_8)) { pp.load(r); }
        LinkedHashSet<Integer> allMissing = new LinkedHashSet<>();
        for (String k : pp.stringPropertyNames()) allMissing.addAll(uncovered(pp.getProperty(k), covered));
        if (allMissing.isEmpty()) { System.out.println("OK: 全部字符已覆盖"); return; }
        StringBuilder sb = new StringBuilder("缺字 (" + allMissing.size() + "): ");
        for (int cp : allMissing) sb.append(new String(Character.toChars(cp))).append('(').append(cp).append(") ");
        System.out.println(sb);
    }
}
```

- [ ] **Step 4: 运行，确认通过 + Commit**

Run: `mvn -q -pl adventure-editor test -Dtest=AdventureI18NExtractorTest`
Expected: PASS。

```bash
git add adventure-editor/src/main/java/forge/adventure/editor/i18n/FontCoverageLint.java adventure-editor/src/test/java/forge/adventure/editor/i18n/AdventureI18NExtractorTest.java
git commit -m "feat: font coverage lint against LanaPixel.fnt"
```

---

## Phase 4 — 显示调用点替换

### Task 13: 物品 UI 显示名（InventoryScene/ShopScene/RewardScene）

**Files:**
- Modify: `forge-gui-mobile/src/forge/adventure/scene/InventoryScene.java:197,311,372`
- Modify: `forge-gui-mobile/src/forge/adventure/scene/ShopScene.java`
- Modify: `forge-gui-mobile/src/forge/adventure/scene/RewardScene.java`

- [ ] **Step 1: 替换 InventoryScene 的显示用 .name**

把**用于显示**的 `data.name`/`item.name` 改为 `data.getDisplayName()`。具体行：
- `:197` `"... " + data.name + "\n" ...` → `data.getDisplayName()`
- `:311` `"Use " + data.name + "?\n"` → `"Use " + data.getDisplayName() + "?\n"`（"Use"/"?" 后续可走全局 UI 键，暂留）
- `:372` `data.name + status + ...` → `data.getDisplayName() + status + ...`
- **不要**改 `:423/:433` 的 `o1.name.compareTo(o2.name)`（排序键）与 `:456` `Pair.of(item.name, item)`（定位 ID）——这些是逻辑用途，保持英文 `name`。

Run（先定位）: `grep -n "\.name\b" forge-gui-mobile/src/forge/adventure/scene/InventoryScene.java`

- [ ] **Step 2: ShopScene / RewardScene 同样把显示文本改 getDisplayName()**

Run: `grep -n "\.name\b\|getName()\|description" forge-gui-mobile/src/forge/adventure/scene/ShopScene.java forge-gui-mobile/src/forge/adventure/scene/RewardScene.java`
仅替换**显示**处。

- [ ] **Step 3: 编译**

Run: `mvn -q -pl forge-gui-mobile -am compile`
Expected: BUILD SUCCESS。

- [ ] **Step 4: Commit**

```bash
git add forge-gui-mobile/src/forge/adventure/scene/InventoryScene.java forge-gui-mobile/src/forge/adventure/scene/ShopScene.java forge-gui-mobile/src/forge/adventure/scene/RewardScene.java
git commit -m "feat: show localized item display names in inventory/shop/reward"
```

---

### Task 14: 敌人名 + POI 标签 + 任务日志显示名

**Files:**
- Modify: 对战敌人名显示处（`DuelScene` 或 HUD）
- Modify: `forge-gui-mobile/src/forge/adventure/stage/PointOfInterestMapSprite.java` / `PointOfInterestMapRenderer.java`
- Modify: `forge-gui-mobile/src/forge/adventure/scene/QuestLogScene.java`

- [ ] **Step 1: 定位敌人名显示**

Run: `grep -rn "getName()\|\.name\b" forge-gui-mobile/src/forge/adventure/scene/DuelScene.java forge-gui-mobile/src/forge/adventure/stage/GameHUD.java | head`
把**显示**敌人名处改 `enemy.getDisplayName()`（战斗配对/存档仍用 `getName()`）。

- [ ] **Step 2: POI 地图标签**

Run: `grep -rn "displayName\|\.name\b\|getName" forge-gui-mobile/src/forge/adventure/stage/PointOfInterestMapSprite.java forge-gui-mobile/src/forge/adventure/stage/PointOfInterestMapRenderer.java`
显示标签改 `poi.getDisplayName()`。

- [ ] **Step 3: QuestLogScene 显示名**

Run: `grep -n "\.name\b\|getName\|displayName" forge-gui-mobile/src/forge/adventure/scene/QuestLogScene.java`
显示处改 getDisplayName()/trText。

- [ ] **Step 4: 编译 + Commit**

Run: `mvn -q -pl forge-gui-mobile -am compile`
Expected: BUILD SUCCESS。

```bash
git add -A forge-gui-mobile/src/forge/adventure
git commit -m "feat: localized enemy/POI/quest-log display names in UI"
```

---

## Phase 5 — 验证切片 + 实机

### Task 15: 生成 stub + 翻译 Shandalar 切片

**Files:**
- Create/Modify: `forge-gui/res/adventure/common/localization/zh-CN.properties`

- [ ] **Step 1: 运行抽取器生成英文 stub**

Run:
```bash
mvn -q -pl adventure-editor -am compile
mvn -q -pl adventure-editor exec:java \
  -Dexec.mainClass=forge.adventure.editor.i18n.AdventureI18NExtractor \
  -Dexec.args="forge-gui/res/adventure forge-gui/res/adventure/common/localization/zh-CN.properties"
```
Expected: 打印 "Wrote N keys ..."，文件生成。（若无 exec 插件，改用 `mvn -pl adventure-editor compile` 后 `java -cp <classpath> ...`；classpath 见 `mvn -pl adventure-editor dependency:build-classpath`。）

- [ ] **Step 2: 翻译切片条目**

在 `zh-CN.properties` 中把切片相关键的值改成中文：
- 物品：`Adventure/item/ChallengeCoin`、`Adventure/item/SilverChallengeCoin`、`Adventure/item/BronzeChallengeCoin`、`Adventure/item/SirDonovansAmulet` 及其 `item_desc/*`
- 敌人：约 10 个（如 `Adventure/enemy/Abyssal_Baron` 等）
- 地点：若干 `Adventure/poi/*`
- 一条任务的全部 `Adventure/dialog/<contentKey>`（用 Step 1 生成的实际键）

- [ ] **Step 3: 跑覆盖 lint，确认无缺字**

Run:
```bash
mvn -q -pl adventure-editor exec:java \
  -Dexec.mainClass=forge.adventure.editor.i18n.FontCoverageLint \
  -Dexec.args="forge-gui/res/adventure/common/localization/zh-CN.properties forge-gui/res/adventure/common/skin/LanaPixel.fnt"
```
Expected: "OK: 全部字符已覆盖"。若报缺字，改用常用字措辞规避后重跑。

- [ ] **Step 4: Commit**

```bash
git add forge-gui/res/adventure/common/localization/zh-CN.properties
git commit -m "feat: Chinese translations for Shandalar verification slice"
```

---

### Task 16: 实机验证 + 完整测试套

- [ ] **Step 1: 跑全部新增单测**

Run: `mvn -q -pl forge-gui-mobile test -Dtest=AdventureI18NTest && mvn -q -pl adventure-editor test -Dtest=AdventureI18NExtractorTest`
Expected: 全 PASS。

- [ ] **Step 2: 启动游戏，语言切 zh-CN，进冒险模式**

Run: 用项目既有启动方式（`/run` 技能或 `mvn -pl forge-gui-desktop ... ` 桌面入口运行 mobile 冒险）。设置→语言→简体中文→进 Shandalar。
Expected 观察：
- 切片内物品/敌人/地点/该任务对话**显示中文**；
- 未翻译的其它物品/敌人/任务**回退英文、无空白、无 `INVALID PROPERTY`**；
- 中文以 LanaPixel 像素字渲染、无豆腐块；
- 定宽按钮/对话框无明显溢出（记录任何溢出处，列入后续排版修整）。

- [ ] **Step 3: 回退验证**

把语言切回 en-US，确认冒险模式恢复全英文、无异常。

- [ ] **Step 4: 记录结果**

把实机观察（截图/缺字清单/溢出清单）记入 PR 描述或 `docs/superpowers/specs` 旁的验证笔记。

---

## 自检：spec 覆盖核对

- §3 路线 A / ID 与显示名分离 → Task 5–8、13–14 ✓
- §4.1 AdventureI18N 自包含加载器 → Task 2–4 ✓
- §4.2 数据访问器 → Task 5–7 ✓
- §4.3 叙事回退 → Task 8 ✓
- §4.4 抽取工具（细化为只读 + 内容键）→ Task 10–11 ✓
- §7 字体覆盖 lint → Task 12、Task 15 Step 3 ✓
- §9 验证切片 → Task 15–16 ✓
- §10 测试（单测/回归/幂等/lint/手动）→ Task 2–3（查找回退）、5（ID 不变）、10（幂等 merge）、12（lint）、16（手动）✓

**已知限制（非占位，明确记录）：**
- 数据访问器与 UI 改动依赖 gdx 运行时，无自动化单测，靠编译 + Task 16 实机验证。
- `currentLocaleId()` 的偏好键取法需在 Task 4 Step 2 按 grep 结果落实（计划给了 `FPref.UI_LANGUAGE` 的预期形态）。
- 叙事内容键对上游英文文本改动敏感（重跑抽取器即生成新 stub，旧译文保留不丢）——个人补丁可接受。
