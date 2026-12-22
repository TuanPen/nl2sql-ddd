package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.ask.model.valobj.CacheMissReasonEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheHistoryVO;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 未命中归因规则（纯函数，不连库）。 */
class CacheMissReasonTest {

    private static final String TIER = "openai-compatible:deepseek-chat";

    private static final String FORMAT = "v1:split";

    private static PlanCacheHistoryVO row(String tier, String format) {
        return PlanCacheHistoryVO.builder()
                .modelTier(tier)
                .planFormat(format)
                .semanticDigest("old-digest")
                .build();
    }

    @Test
    @DisplayName("没有任何历史行 = 从没缓存过，不是任何形式的失效")
    void emptyHistoryIsNoEntry() {
        assertEquals(CacheMissReasonEnumVO.NO_ENTRY,
                CacheMissReasonEnumVO.diagnose(TIER, FORMAT, List.of()));
        assertEquals(CacheMissReasonEnumVO.NO_ENTRY,
                CacheMissReasonEnumVO.diagnose(TIER, FORMAT, null));
    }

    @Test
    @DisplayName("档位与格式都相同 = 只可能是语义指纹变了")
    void sameTierAndFormatIsDigestChange() {
        assertEquals(CacheMissReasonEnumVO.DIGEST_CHANGED,
                CacheMissReasonEnumVO.diagnose(TIER, FORMAT, List.of(row(TIER, FORMAT))));
    }

    @Test
    @DisplayName("档位相同但格式不同 = 发过版，不是运营改了语义层")
    void sameTierDifferentFormatIsFormatChange() {
        assertEquals(CacheMissReasonEnumVO.FORMAT_CHANGED,
                CacheMissReasonEnumVO.diagnose(TIER, FORMAT, List.of(row(TIER, "v0:legacy"))));
    }

    @Test
    @DisplayName("档位不同 = 换过模型；换档位后命中率不能与前一天直接比")
    void differentTierIsTierChange() {
        assertEquals(CacheMissReasonEnumVO.TIER_CHANGED,
                CacheMissReasonEnumVO.diagnose(TIER, FORMAT,
                        List.of(row("mock:offline", FORMAT))));
    }

    @Test
    @DisplayName("多行历史取最精确的一条：有一行档位+格式都对，就报 digest 变化")
    void picksMostPreciseRow() {
        List<PlanCacheHistoryVO> history = List.of(
                row("mock:offline", "v0:legacy"),
                row(TIER, "v0:legacy"),
                row(TIER, FORMAT));

        // 反过来先判档位的话，这里会报 TIER_CHANGED，于是运营看到一堆"换档位"， 去找一个根本没发生过的动作
        assertEquals(CacheMissReasonEnumVO.DIGEST_CHANGED,
                CacheMissReasonEnumVO.diagnose(TIER, FORMAT, history));
    }

    @Test
    @DisplayName("历史行里混了 null 不炸，也不影响判定")
    void toleratesNullRows() {
        assertEquals(CacheMissReasonEnumVO.DIGEST_CHANGED,
                CacheMissReasonEnumVO.diagnose(TIER, FORMAT,
                        java.util.Arrays.asList(null, row(TIER, FORMAT))));
    }

    @Test
    @DisplayName("未知 code 解析成 null 而不是某个默认值：编一个原因比没有原因更糟")
    void unknownCodeIsNull() {
        assertNull(CacheMissReasonEnumVO.getByCode("DIGEST_CHANGD"));
        assertNull(CacheMissReasonEnumVO.getByCode(""));
        assertNull(CacheMissReasonEnumVO.getByCode(null));
        assertEquals(CacheMissReasonEnumVO.DIGEST_CHANGED,
                CacheMissReasonEnumVO.getByCode(" digest_changed "));
    }
}
