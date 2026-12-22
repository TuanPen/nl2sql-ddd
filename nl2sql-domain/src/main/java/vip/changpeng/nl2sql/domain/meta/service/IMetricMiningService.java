package vip.changpeng.nl2sql.domain.meta.service;

import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.valobj.AggSampleVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricMiningResultVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MiningSampleVO;

import java.util.List;

/** 指标挖掘：从问答日志里找出"该被做成指标"的聚合表达式。 */
public interface IMetricMiningService {

    /** 挖掘（含 SQL 解析）。 */
    MetricMiningResultVO mine(List<MiningSampleVO> samples, SemanticModelAggregate model, int windowDays);

    /** 纯计算部分：已经解析好的聚合结构 → 草稿。 */
    MetricMiningResultVO cluster(List<AggSampleVO> parsed, SemanticModelAggregate model, int windowDays);
}
