package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.Data;

import java.util.List;

/** 复合查询：两个独立计划 + 一次服务端合并计算，用于跨粒度比值。 */
@Data
public class CompositeQueryVO {

    /** 子计划，下标即 CombineVO 里 numerator / denominator 引用的序号。 */
    private List<QueryIRVO> plans;

    /** 合并方式。 */
    private CombineVO combine;

    public CompositeQueryVO() {
        this.plans = List.of();
    }

    public CompositeQueryVO(List<QueryIRVO> plans, CombineVO combine) {
        setPlans(plans);
        this.combine = combine;
    }

    public void setPlans(List<QueryIRVO> plans) {
        this.plans = plans == null ? List.of() : List.copyOf(plans);
    }

    /** 下标是否落在 plans 范围内。 */
    public boolean indexValid(int index) {
        return index >= 0 && index < plans.size();
    }
}
