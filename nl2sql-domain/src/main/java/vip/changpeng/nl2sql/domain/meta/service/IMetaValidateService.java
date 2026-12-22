package vip.changpeng.nl2sql.domain.meta.service;

import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateResultVO;

/** 元数据自检服务。 */
public interface IMetaValidateService {

    /** 执行全部自检规则。 */
    MetaValidateResultVO validate(SemanticModelAggregate model);
}
