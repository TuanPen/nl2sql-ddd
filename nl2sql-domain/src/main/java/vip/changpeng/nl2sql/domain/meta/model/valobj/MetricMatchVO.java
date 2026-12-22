package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.Getter;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** 指标术语匹配结果。 */
@Getter
public final class MetricMatchVO {

    private final MetaMetricEntity matched;

    private final List<MetaMetricEntity> candidates;

    private MetricMatchVO(MetaMetricEntity matched, List<MetaMetricEntity> candidates) {
        this.matched = matched;
        this.candidates = candidates == null ? List.of() : List.copyOf(candidates);
    }

    public static MetricMatchVO exact(MetaMetricEntity metric) {
        return new MetricMatchVO(metric, List.of());
    }

    public static MetricMatchVO ambiguous(List<MetaMetricEntity> candidates) {
        return new MetricMatchVO(null, candidates);
    }

    public static MetricMatchVO none() {
        return new MetricMatchVO(null, Collections.emptyList());
    }

    public boolean isMatched() {
        return matched != null;
    }

    /** 是否命中多个同优先级候选，需要澄清。 */
    public boolean isAmbiguous() {
        return matched == null && candidates.size() > 1;
    }

    public Optional<MetaMetricEntity> matchedMetric() {
        return Optional.ofNullable(matched);
    }

    /** 候选指标的业务名，用于澄清话术；无候选时返回空列表。 */
    public List<String> candidateNames() {
        return candidates.stream()
                .map(MetaMetricEntity::getBizName)
                .toList();
    }
}
