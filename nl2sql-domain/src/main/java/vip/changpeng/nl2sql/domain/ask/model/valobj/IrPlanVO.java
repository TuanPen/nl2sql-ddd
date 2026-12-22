package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrIssueVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;

import java.util.List;

/** 一次"问句 → 可执行计划"的产物。 */
@Getter
@Builder
public class IrPlanVO {

    /** 校验通过、可直接编译的 IR；null 表示没产出（拒答或失败） */
    private final QueryIRVO ir;

    /** 召回结果；命中缓存时为 null（没跑召回） */
    private final RecallResultVO recall;

    /** 这次是否命中缓存 */
    private final boolean cacheHit;

    /** 缓存 key，进日志与 query_log，用于事后定位与清理 */
    private final String cacheKey;

    /** 完整的缓存 key，只给 IIrPlanService#invalidate 淘汰用。 */
    private final PlanCacheKeyVO cacheKeyVO;

    /** 模型明确拒答（语义层覆盖不了） */
    private final boolean refused;

    /** 拒答原因，直接可以展示给用户 */
    private final String unsupported;

    /** 阻断性问题（未产出时为空列表） */
    @Builder.Default
    private final List<IrIssueVO> issues = List.of();

    /** 过程说明：缓存命中/失效、是否写缓存、自愈轮次等，进 SSE stage 与日志 */
    @Builder.Default
    private final List<String> notes = List.of();

    /** 自愈实际跑了几轮；0 = 没走自愈。 */
    private final int healRounds;

    /** 这次理解问句总共花了多少 token（含自愈各轮）。 */
    private final LlmUsageVO usage;

    /** 语义层指纹，进问句日志：答错率按版本对比才有意义 */
    private final String semanticDigest;

    /** 计划缓存未命中原因；命中时为 null。 */
    private final CacheMissReasonEnumVO cacheMissReason;

    public boolean executable() {
        return ir != null;
    }

    /** 是否走过自愈（用于统计"自愈成功率"，自愈与观测的验证指标之一） */
    public boolean isHealed() {
        return healRounds > 0;
    }
}
