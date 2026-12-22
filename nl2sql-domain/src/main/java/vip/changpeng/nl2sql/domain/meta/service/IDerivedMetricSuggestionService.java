package vip.changpeng.nl2sql.domain.meta.service;

import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricSuggestionVO;

import java.util.List;

/** 派生指标建议：从列结构推出"业务上会被问"的比率指标。 */
public interface IDerivedMetricSuggestionService {

    List<MetricSuggestionVO> suggest(SemanticModelAggregate model);
}
