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

    /** 用法: FontCoverageLint &lt;zh-CN.properties&gt; &lt;LanaPixel.fnt&gt; */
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
