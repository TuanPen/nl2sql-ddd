package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheKeyVO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 缓存 key 的六个维度。 */
class PlanCacheKeyTest {

    private static final String DIGEST = "b183fd30818d41d1be3ae002b7091ef2";

    private PlanCacheKeyVO key(String question) {
        return new PlanCacheKeyVO("t100_erp", 100L, question, "openai-compatible:deepseek-chat",
                "legacy", DIGEST);
    }

    @Test
    @DisplayName("空白、全角、句尾标点归一：换个输入法不该少一次命中")
    void normalizationMakesEquivalentQuestionsShareKey() {
        String base = key("今年 的销售总额是多少").cacheKey();

        assertEquals(base, key("今年  的销售总额是多少").cacheKey(), "连续空格压成一个");
        assertEquals(base, key("  今年 的销售总额是多少  ").cacheKey(), "首尾空白去掉");
        assertEquals(base, key("今年 的销售总额是多少？").cacheKey(), "句尾问号不承载语义");
        assertEquals(base, key("今年 的销售总额是多少。").cacheKey(), "句号同理");
        assertEquals(base, key("今年 的销售总额是多少?").cacheKey(), "全角经 NFKC 变半角后同样剥掉");
    }

    @Test
    @DisplayName("内部空白刻意保留不删：删了会让英文的 order line 与 orderline 撞成一句")
    void internalWhitespaceIsNotRemoved() {
        assertNotEquals(key("order line 销售额").cacheKey(), key("orderline 销售额").cacheKey(),
                "缓存宁可少命中，也不能把两句不同的话归成一句");
    }

    @Test
    @DisplayName("内部标点必须保留：删掉会把「华东/华南」和「华东南」归成一句")
    void internalPunctuationIsKept() {
        assertNotEquals(key("华东/华南的销售额").cacheKey(), key("华东南的销售额").cacheKey());
    }

    @Test
    @DisplayName("只差一个字的句子不能归到一起：上半年 vs 下半年")
    void differentQuestionsDoNotCollide() {
        assertNotEquals(key("上半年的销售额是多少").cacheKey(),
                key("下半年的销售额是多少").cacheKey(),
                "把上一个人的答案给下一个人看，比缓存不命中严重得多");
    }

    @Test
    @DisplayName("换模型档位要换 key：否则「换模型有没有变好」永远测不出来")
    void modelTierIsPartOfKey() {
        PlanCacheKeyVO deepseek = key("今年销售额");
        PlanCacheKeyVO qwen = new PlanCacheKeyVO("t100_erp", 100L, "今年销售额",
                "openai-compatible:qwen-plus", "legacy", DIGEST);

        assertNotEquals(deepseek.cacheKey(), qwen.cacheKey());
    }

    @Test
    @DisplayName("换提示词布局要换 key：布局是配置项，没人会记得顺手升版本号")
    void promptProfileIsPartOfKey() {
        PlanCacheKeyVO legacy = key("今年销售额");
        PlanCacheKeyVO split = new PlanCacheKeyVO("t100_erp", 100L, "今年销售额",
                "openai-compatible:deepseek-chat", "split", DIGEST);

        assertNotEquals(legacy.cacheKey(), split.cacheKey(),
                "切到 split 后若命中 legacy 的计划，A/B 从此测不出任何差别");
        assertTrue(legacy.getPlanFormat().contains("legacy"));
    }

    @Test
    @DisplayName("语义层改了要换 key：否则改了指标口径，SQL 还是老口径且数字看起来正常")
    void semanticDigestIsPartOfKey() {
        PlanCacheKeyVO before = key("今年销售额");
        PlanCacheKeyVO after = new PlanCacheKeyVO("t100_erp", 100L, "今年销售额",
                "openai-compatible:deepseek-chat", "legacy", "deadbeef");

        assertNotEquals(before.cacheKey(), after.cacheKey());
    }

    @Test
    @DisplayName("数据集与租户都在 key 里：租户各自维护语义层，串计划等于越权")
    void datasetAndTenantArePartOfKey() {
        PlanCacheKeyVO origin = key("今年销售额");
        PlanCacheKeyVO otherDataset = new PlanCacheKeyVO("erp", 100L, "今年销售额",
                "openai-compatible:deepseek-chat", "legacy", DIGEST);
        PlanCacheKeyVO otherTenant = new PlanCacheKeyVO("t100_erp", 101L, "今年销售额",
                "openai-compatible:deepseek-chat", "legacy", DIGEST);

        assertNotEquals(origin.cacheKey(), otherDataset.cacheKey());
        assertNotEquals(origin.cacheKey(), otherTenant.cacheKey());
    }

    @Test
    @DisplayName("key 是稳定的 64 位十六进制：同一输入两次必须一致，否则永远命中不了")
    void keyIsStableAndHex() {
        String first = key("今年销售额是多少").cacheKey();
        String second = key("今年销售额是多少").cacheKey();

        assertEquals(first, second);
        assertEquals(64, first.length(), "sha256 的十六进制表示固定 64 位");
        assertTrue(first.matches("[0-9a-f]{64}"));
    }

    @Test
    @DisplayName("空问句直接拒绝：否则所有空输入共用一个 key，第一个空请求决定后面所有人的计划")
    void blankQuestionIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> key(""));
        assertThrows(IllegalArgumentException.class, () -> key("   "));
        assertThrows(IllegalArgumentException.class, () -> key("？？？"));
        assertThrows(IllegalArgumentException.class, () -> key(null));
    }

    @Test
    @DisplayName("缺数据集直接拒绝：不同数据集的同名表含义不同")
    void blankDatasetIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new PlanCacheKeyVO(" ", 100L, "今年销售额",
                "m", "legacy", DIGEST));
    }

    @Test
    @DisplayName("日志描述要能一眼看出数据集与档位，但不含问句原文")
    void descriptionIsReadable() {
        String described = key("今年销售额").describe();

        assertTrue(described.contains("dataset=t100_erp"));
        assertTrue(described.contains("tier=openai-compatible:deepseek-chat"));
        assertTrue(described.contains("legacy"));
        assertTrue(described.contains(DIGEST));
    }
}
