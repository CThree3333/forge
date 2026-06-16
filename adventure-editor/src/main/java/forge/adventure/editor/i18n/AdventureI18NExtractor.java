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

    static String contentKey(String text) {
        if (text == null) text = "";
        return text.length() + "_" + Integer.toHexString(text.hashCode());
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

    /** 用法: AdventureI18NExtractor &lt;res/adventure 根&gt; &lt;输出 properties 路径&gt; */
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
}
