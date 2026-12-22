package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.meta.service.ExampleCandidateScorer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 示例候选打分与去重的边界。 */
class ExampleCandidateScorerTest {

    @Test
    @DisplayName("时间词剥掉后，同模板问法判为重复")
    void timeWordsAreIgnoredWhenComparing() {
        assertEquals("销售额是多少", ExampleCandidateScorer.normalize("上个月销售额是多少"));
        assertEquals("销售额是多少", ExampleCandidateScorer.normalize("本月，销售额是多少？"));
        assertTrue(ExampleCandidateScorer.duplicate("上个月销售额是多少", "本月销售额是多少"));
        assertTrue(ExampleCandidateScorer.duplicate("近7天客户数", "近30天客户数"));
    }

    @Test
    @DisplayName("不同口径的问法不能被判成重复")
    void differentQuestionsAreKept() {
        assertFalse(ExampleCandidateScorer.duplicate("销售额是多少", "客户数是多少"));
        assertFalse(ExampleCandidateScorer.duplicate("各地区的销售额", "各地区的退款金额"));
        assertFalse(ExampleCandidateScorer.duplicate("", "销售额是多少"));
        assertFalse(ExampleCandidateScorer.duplicate(null, null));
    }

    @Test
    @DisplayName("打分是四项信号之和，且只用于排序不设及格线")
    void scoreIsSumOfSignals() {
        assertEquals(12, ExampleCandidateScorer.score(true, true, true, 2));
        assertEquals(0, ExampleCandidateScorer.score(false, false, false, 0));
        assertEquals(5, ExampleCandidateScorer.score(true, false, false, 0));
        // 有筛选但没人确认过，仍然比"什么都没有"排前
        assertEquals(1, ExampleCandidateScorer.score(false, false, false, 1));
    }

    @Test
    @DisplayName("阈值与每指标上限与旧工程口径一致")
    void constantsMatchLegacyCaliber() {
        assertEquals(0.85, ExampleCandidateScorer.DUP_THRESHOLD, 1e-9);
        assertEquals(3, ExampleCandidateScorer.PER_METRIC_CAP);
        assertEquals(2, ExampleCandidateScorer.bigrams("abc").size());
        assertEquals(1, ExampleCandidateScorer.bigrams("额").size());
        assertTrue(ExampleCandidateScorer.bigrams("").isEmpty());
    }
}
