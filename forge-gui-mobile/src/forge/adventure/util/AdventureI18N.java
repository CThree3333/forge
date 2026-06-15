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

    /** 叙事文本查找：冒险 bundle(loctext) -> 内容键 -> 核心 Localizer(UI 键) -> 英文。 */
    public String trText(String loctextKey, String englishText) {
        if (loctextKey != null && !loctextKey.isEmpty()) {
            String v = get(loctextKey);
            if (v != null) return v;
        }
        String byContent = get("Adventure/dialog/" + contentKey(englishText));
        if (byContent != null) return byContent;
        // loctext/locname 可能引用核心 UI 键(如 "lblOK"/"lblInvalidDeck")——这些键在全局
        // Localizer bundle 而非冒险 bundle 中。回退英文前先查核心 Localizer，避免空白按钮。
        if (loctextKey != null && !loctextKey.isEmpty()) {
            try {
                return forge.Forge.getLocalizer().getMessageorUseDefault(loctextKey, englishText);
            } catch (Throwable ignored) { }
        }
        return englishText;
    }

    // ---- 运行时单例 ----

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

    private String currentLocaleId() {
        try {
            String lang = forge.model.FModel.getPreferences()
                .getPref(forge.localinstance.properties.ForgePreferences.FPref.UI_LANGUAGE);
            return (lang == null || lang.isEmpty()) ? "en-US" : lang;
        } catch (Throwable t) {
            return "en-US";
        }
    }
}
