package vip.changpeng.nl2sql.domain.ask.adapter.port;

import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheHistoryVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheKeyVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;

import java.util.List;
import java.util.Optional;

/** 计划缓存端口：存的是校验通过的 IR，不是 SQL，也不是结果。 */
public interface IPlanCachePort {

    /** 查计划。 */
    Optional<QueryIRVO> find(PlanCacheKeyVO key);

    /** 写入计划，并累加命中计数不在此处（写入即新建）。 */
    void save(PlanCacheKeyVO key, QueryIRVO plan);

    /** 淘汰一条。 */
    void evict(PlanCacheKeyVO key);

    /** 这条问句 曾经在哪几套配置下 缓存过（只看档位/格式/指纹三维）。 */
    List<PlanCacheHistoryVO> history(PlanCacheKeyVO key);
}
