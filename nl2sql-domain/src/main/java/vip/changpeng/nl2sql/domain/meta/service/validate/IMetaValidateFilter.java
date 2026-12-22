package vip.changpeng.nl2sql.domain.meta.service.validate;

import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateResultVO;

/** 元数据自检过滤器（责任链的一环）。 */
public interface IMetaValidateFilter {

    /** 执行本环校验。 */
    void validate(SemanticModelAggregate model, MetaValidateResultVO result);
}
