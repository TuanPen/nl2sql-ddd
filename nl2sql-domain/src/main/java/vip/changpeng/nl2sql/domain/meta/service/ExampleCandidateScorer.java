package vip.changpeng.nl2sql.domain.meta.service;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** 示例候选的打分与相似度去重（纯算法，不碰库、不碰 Spring）。 */
public final class ExampleCandidateScorer {

    /** 相邻 2-gram 的 Jaccard 阈值；0.85 与旧工程 ExampleCandidateService 保持一致 */
    public static final double DUP_THRESHOLD = 0.85;

    /** 每个指标最多保留几条，对齐示例检索的 TOP_K */
    public static final int PER_METRIC_CAP = 3;

    private static final Pattern TIME_WORDS = Pattern.compile(
            "上个月|本月|上月|这个月|去年|今年|近\\s*\\d+\\s*[天日周月年]|"
                    + "最近\\s*\\d+\\s*[天日周月年]|\\d{4}\\s*年|第?[一二三四]季度");

    /** 只保留中文、字母、数字；标点与空格会让同一句话因一个逗号被判成两句 */
    private static final Pattern NOISE = Pattern.compile("[^\\u4e00-\\u9fa5a-zA-Z0-9]");

    private ExampleCandidateScorer() {
    }

    /** 候选分。 */
    public static int score(boolean confirmed, boolean hasDims, boolean hasTimeHint, int filterCount) {
        int score = 0;
        if (confirmed) {
            score += 5;
        }
        if (hasDims) {
            score += 3;
        }
        if (hasTimeHint) {
            score += 3;
        }
        if (filterCount > 0) {
            score += 1;
        }
        return score;
    }

    /** 归一化：去时间词、去标点、小写。 */
    public static String normalize(String question) {
        if (question == null) {
            return "";
        }
        String cleaned = TIME_WORDS.matcher(question).replaceAll("");
        return NOISE.matcher(cleaned).replaceAll("").toLowerCase(Locale.ROOT);
    }

    /** 相邻 2-gram 集合。 */
    public static Set<String> bigrams(String normalized) {
        Set<String> grams = new LinkedHashSet<>();
        if (normalized == null || normalized.isEmpty()) {
            return grams;
        }
        if (normalized.length() == 1) {
            grams.add(normalized);
            return grams;
        }
        for (int i = 0; i < normalized.length() - 1; i++) {
            grams.add(normalized.substring(i, i + 2));
        }
        return grams;
    }

    /** 两句是否为同一问法（Jaccard ≥ {@link #DUP_THRESHOLD}） */
    public static boolean duplicate(String a, String b) {
        Set<String> ga = bigrams(normalize(a));
        Set<String> gb = bigrams(normalize(b));
        if (ga.isEmpty() || gb.isEmpty()) {
            return false;
        }
        int intersection = 0;
        for (String gram : ga) {
            if (gb.contains(gram)) {
                intersection++;
            }
        }
        int union = ga.size() + gb.size() - intersection;
        return union > 0 && (double) intersection / union >= DUP_THRESHOLD;
    }
}
