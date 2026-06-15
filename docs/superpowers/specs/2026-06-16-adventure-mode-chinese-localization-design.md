# 冒险模式（像素版）汉化框架 — 设计文档

- 日期：2026-06-16
- 分支：`claude/eager-visvesvaraya-2f146a`（基于 `upstream/master`）
- 目标交付：个人汉化补丁（保留将来回贡上游的可能）
- 范围：MTG Forge **像素版冒险模式**（libGDX，`forge-gui-mobile` 的 `forge.adventure.*`）

## 1. 目标与非目标

### 目标
1. 建立一套**自包含、可增量、永不缺字**的冒险模式本地化框架，使冒险模式特有内容（物品、敌人、地点、英雄、任务/对话叙事）能够显示中文。
2. 译文缺失时**自动回退英文**，任何时候都不出现空白或 `INVALID PROPERTY`。
3. 提供**抽取工具**，把海量叙事文本一次性转成"填空"式翻译工作，支持分期填译。
4. 以一个端到端**纵切片**（Shandalar 主线的若干物品/敌人/地点 + 一条完整任务）证明框架跑通。

### 非目标（YAGNI）
- 不翻译卡牌名 / 规则文本（另有 `cardnames-zh-CN.txt` 体系处理）。
- 不做翻译管理 UI。
- 本期不做全量译文，也不做批量机翻；只交付框架 + 样例切片。其余 5 个世界的文本填充属于后续内容阶段。
- 不为 LanaPixel 补字形（仅当覆盖 lint 发现常用字无法规避时才进入后续考虑）。

## 2. 关键事实（来自代码勘察）

1. **`name` 兼作显示名与逻辑 ID。** `WorldData.getEnemy()` 用 `data.name.equals(enemy)` 查找敌人；`addItem`/`removeItem` 用物品英文名引用。因此**不能在加载时原地覆盖 `name` 为中文**，否则破坏引用。ID 与显示名必须分离。
2. **`Localizer.getMessageorUseDefault(key, defaultValue, args...)` 已存在**（`forge-core/.../Localizer.java:64`）：命中返回译文，缺失返回传入的默认值。是"有译文用译文、否则回退英文"的理想原语。
3. **数据加载点单一且集中**：
   - 物品：`ItemListData.java:13`（`Paths.ITEMS`）
   - 敌人：`WorldData.getAllEnemies()`（`Paths.ENEMIES`，带缓存）
   - 地点：`PointOfInterestData.java:38`（`Paths.POINTS_OF_INTEREST`）
4. **对话/任务已有本地化字段但未使用**：`DialogData` 定义了 `loctext`/`locname`（`DialogData.java:18,20`），消费端（`MapDialog`/`MenuScene`）有读取分支，但 quest JSON 普遍只填了硬编码 `text`/`name`。
5. **字体：冒险默认皮肤字体 = LanaPixel（已内置 CJK）。** 见第 7 节。

## 3. 技术路线

选定**路线 A：访问器 + 专用 properties**（详见决策记录第 11 节）。

核心原则：
- 英文 JSON 与英文 `name` **完全不动**（`name` 继续作逻辑 ID）。
- 新增"显示名"访问器，按稳定 key 查中文，缺失回退英文。
- 叙事文本沿用 `loctext`/`locname`，消费端改为"缺失回退英文"语义。
- 译文集中放冒险资源内的专用文件，**对 `forge-core` 零侵入**。

## 4. 架构与组件

### 4.1 本地化原语：`AdventureI18N`（新增）
- 位置：`forge-gui-mobile/src/forge/adventure/util/AdventureI18N.java`
- 自己用 `java.util.Properties` 加载 `res/adventure/common/localization/<locale>.properties`（如 `zh-CN.properties`）。
- API：
  - `tr(String category, String id, String englishFallback)` → 查 key `Adventure/<category>/<id>`，命中返回中文，否则返回 `englishFallback`。**永不空、不抛异常。**
  - `trText(String loctextKey, String englishFallback)` → 叙事文本用，语义同上。
- key 清理：`id` 优先用已有稳定字段（`iconName`/`id`），否则用英文名的确定性 slug（非字母数字→`_`，碰撞加序号后缀）。
- 监听现成的 `LocalizationChangeObserver`，语言切换时热重载 bundle。
- 全局 UI 键（已汉化部分）仍走核心 `Localizer`，本类只管冒险内容键。

> 决策：不复用核心 `Localizer` 的单一 bundle，避免向 `forge-core` 的全局 `zh-CN.properties` 注入数千冒险条目，并保持补丁自包含、易回贡。

### 4.2 数据访问器（ID/显示名分离）
为以下数据类新增显示访问器，内部调用 `AdventureI18N.tr(...)`，`name` 字段保持英文不变：
- `ItemData.getDisplayName()` → `tr("item", iconName, name)`；本地化 `getDescription()`（描述走 `tr("item_desc", iconName, description)`，`"Slot:"` 等固定标签复用全局 UI 键）。category 命名统一用下划线小写（`item` / `item_desc` / `enemy` / `poi` / `hero`）。
- `EnemyData.getDisplayName()` → `tr("enemy", slug(name), name)`。
- `PointOfInterestData`/`PointOfInterest.getDisplayName()` → `tr("poi", id?:slug(name), name)`。
- 英雄（`HeroListData`）名/描述同理。

### 4.3 叙事文本路径（对话/任务）
- 沿用 `DialogData.loctext`/`locname`。
- 把消费端（`MapDialog`、`MenuScene`、`QuestLogScene` 等）的取值统一改为：`loctext` 非空且能解析→用译文；否则用内嵌 `text`。即用 `getMessageorUseDefault(loctext, text)` 的等价语义（经 `AdventureI18N.trText`）。
- 海量 quest/dialog 文本由抽取工具（4.4）一次性补 `loctext`/`locname` key。

### 4.4 抽取工具（让分期填译成为"填空"）
- 位置：`adventure-editor` 内一个独立 Java main（不进游戏运行时）。
- 能力（可重复运行、**幂等**）：
  1. 遍历 `items/enemies/points_of_interest/heroes.json` → 生成 `Adventure/<category>/<key>=<英文>` 条目。
  2. 遍历各世界 `quests.json` 及剧情 TMX → 给叙事文本分配**确定性** `loctext`/`locname` key 并写回 JSON。
  3. 产出 `localization/en-US.properties`（英文母版，自动生成）+ `localization/zh-CN.properties`（待译，**合并而非覆盖**，保留已译条目）。
- 跨世界文本去重：相同英文文本复用同一 key（见第 8 节体量数据，5 世界任务文本高度复用）。

### 4.5 显示调用点改造（有限集合）
把直接读 `.name`/`.description` 用于**显示**的位置改用访问器：`InventoryScene`、`ShopScene`、`RewardScene`、对战中敌人名（`DuelScene`）、地图 POI 标签（`PointOfInterestMapSprite`/`PointOfInterestMapRenderer`）、`QuestLogScene`。
- **只改显示，不改查找/引用/存档逻辑**（那些继续用英文 `name` 作 ID）。

## 5. 数据流

```
JSON(英文, name=ID 不变)
        │ 加载
        ▼
Data 对象(name=ID)  ──getDisplayName()──►  AdventureI18N.tr("cat", key, 英文name)
                                                  │
                                                  ▼
                                  res/adventure/common/localization/<locale>.properties
                                                  │ 命中→中文 / 缺失→英文回退
                                                  ▼
                                            UI 显示(LanaPixel 渲染)
```

## 6. 错误处理与边界情况
- 译文缺失 → 英文回退（永不空、永不 `INVALID PROPERTY`）。
- key 含特殊字符 → 确定性 slug；碰撞加序号后缀。
- 运行时切换语言 → `AdventureI18N` 经观察者重载 bundle。
- 上游新增英文内容 → 重跑抽取器，新增 stub key，旧译文合并保留。
- 存档兼容：存档引用英文 `name`/id（未改），跨语言读档安全。

## 7. 字体与排版

### 结论：字形风格零工作量
- 冒险默认皮肤字体为 **LanaPixel**（`res/adventure/common/skin/ui_skin.json` → `"default": {"file": "LanaPixel.fnt"}`）。
- LanaPixel：`size=11` 单页位图字体，19516 字形，**已内置 CJK**——`中/文/你/好` 及全角标点 `、。「」！，？·` 均在 `LanaPixel.png` 图集中。
- 故中文与英文**共用同一像素字体、同样 11px 渲染，像素风一致**。不需要 SourceHanSans、不需要 FreeType 运行时生成、不需要字体切换逻辑。

### 唯一注意点：覆盖不完整
- LanaPixel 在 CJK 基本区（U+4E00–U+9FFF）仅烘焙 **6928 / 20992** 字——覆盖绝大多数现代常用汉字，但**生僻字/部分异体字/某些繁体专用字会缺字**（显示空白）。
- 缓解（成本由低到高）：① 译文优先用常用字、措辞规避缺字；② 必须用的缺字再考虑补图集字形/换更全 LanaPixel 版本（后续，不进本里程碑）。

### 真正的风险在排版
- 中文每字 advance ≈ 10px，拉丁字母 ≈ 5–7px；现有 `res/adventure/.../ui/*.json` 的按钮宽/对话框是按英文排版的，中文更密，**可能溢出定宽控件**。在切片验证时重点检查。

## 8. 内容体量（去重后，来自实测）

| 类别 | 唯一条数 | 英文字符 |
|---|---|---|
| 任务/对话叙事 `text`（全 6 世界去重） | ~467 | ~69k |
| 选项/按钮 `name` | ~300–500（多为短词、可复用） | 小 |
| 物品 名+描述 | 290 | ~13k |
| 敌人 名 | 466 | ~10k |
| 地点 名 | 264 | ~5.5k |
| 英雄 | 16 | ~0.3k |
| **去重总计** | **~1800–2000 条** | **~100–110k 英文字符（≈ 5–7 万中文字输出）** |

关键：5 个世界任务文本高度复用，去重后叙事仅 ~467 条。译完即基本覆盖全部世界，边际成本极低。

## 9. 验证切片（框架里程碑的"证据"）
选 Shandalar 主线，完整翻译一个纵切片：
- 物品：挑战币系列 + Sir Donovan's Amulet
- 敌人：约 10 个代表性敌人
- 地点：若干 POI
- 一条**完整任务**的对话
以 `zh-CN` 启动冒险模式，确认：中文正确显示 + 未翻译处正常回退英文 + 定宽控件无明显溢出 + 无缺字。

## 10. 测试
- `AdventureI18N` 单测：命中→中文；缺失→英文回退；语言切换→重载。
- 回归守卫：`getDisplayName()` 出中文的同时 `name`(ID) 不变（防破坏敌人/物品查找）。
- 抽取器幂等性测试：跑两次 JSON 不变、key 稳定、已译条目不被覆盖。
- 字符覆盖 lint：扫描中文译文，对照 `LanaPixel.fnt` 标出缺字。
- 手动：zh-CN 启动跑通切片（含字体显示与排版）。

## 11. 决策记录
- **路线 A vs B vs C**：选 A（访问器 + properties）。B（加载时原地覆盖）因 `name` 兼作 ID 会破坏引用，否决；C（整份中文 JSON 副本）数据翻倍、与上游同步困难、易腐化，仅适合一次性补丁，否决。
- **承载工具**：用 superpowers（spec doc + writing-plans），不引入 OpenSpec。
- **仓库**：已 fork 到 `CThree3333/forge`；`origin`=fork，`upstream`=`Card-Forge/forge`。

## 12. 预期开发量
- **框架工程（里程碑 1，一次性）**：~3–5 理想工程日 + ~1 天排版/字体缓冲 ≈ **4–6 工程日**。其中抽取工具是最大单块（~1–1.5 天）。
- **全量译文（分期，独立）**：机翻打底几小时；人工校对按 ~1000–1500 条/天，全量过一遍 ≈ **2–4 天校对工**。纯人工从零 ≈ 1–2 周。

## 13. 实现顺序（交给 writing-plans 细化）
1. `AdventureI18N` + properties 加载 + 单测。
2. 数据访问器（Item/Enemy/POI/Hero）+ ID 不变回归测试。
3. 叙事文本回退接线（消费端改造）。
4. 抽取工具 + 覆盖 lint + 幂等测试。
5. 显示调用点替换。
6. 翻译验证切片 + zh-CN 实机验证。
