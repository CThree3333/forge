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

    /** 叙事文本查找：loctext 命中 -> 内容键命中 -> 英文。 */
    public String trText(String loctextKey, String englishText) {
        if (loctextKey != null && !loctextKey.isEmpty()) {
            String v = get(loctextKey);
            if (v != null) return v;
        }
        String v = get("Adventure/dialog/" + contentKey(englishText));
        return v != null ? v : englishText;
    }
}
