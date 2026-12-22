package vip.changpeng.nl2sql.domain.ask.service;

import vip.changpeng.nl2sql.domain.ask.model.valobj.AskOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;

/** 问答编排：先走通道 A，拿不到答案再降级到通道 B。 */
public interface IAskRouteService {

    /** 回答一个问题。 */
    default AskOutcomeVO ask(AskRequestVO request) {
        return ask(request, IAskProgressListener.NONE);
    }

    /** 回答一个问题，并在过程中上报阶段。 */
    AskOutcomeVO ask(AskRequestVO request, IAskProgressListener listener);

    /** 执行一份 已存好的计划 （execute / stream/confirmed 用）。 */
    QueryResultVO executeStored(DatasourceEntity datasource, String sql,
                                java.util.Map<String, Object> params,
                                java.util.List<String> selectColumns,
                                AskRequestVO request, SemanticModelAggregate model);
}
