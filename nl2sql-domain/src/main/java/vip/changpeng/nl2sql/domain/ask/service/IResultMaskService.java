package vip.changpeng.nl2sql.domain.ask.service;

import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;

/** 结果脱敏：把敏感列的值换成掩码。 */
public interface IResultMaskService {

    /** 按语义层的敏感标记脱敏。 */
    QueryResultVO mask(QueryResultVO result, SemanticModelAggregate model);
}
