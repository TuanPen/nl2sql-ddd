package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 一次挖掘的完整结果：草稿 + 诊断。 */
@Data
@Builder
public class MetricMiningResultVO {

    /** 按 score 降序的草稿；可能为空 */
    private List<MetricDraftVO> drafts;

    /** 诊断，永不为 null */
    private MetricDraftDiagnosisVO diagnosis;
}
