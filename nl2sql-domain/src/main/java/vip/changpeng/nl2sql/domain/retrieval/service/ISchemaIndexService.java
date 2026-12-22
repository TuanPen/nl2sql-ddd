package vip.changpeng.nl2sql.domain.retrieval.service;

import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.SchemaIndexResultVO;

/** 索引重建服务。 */
public interface ISchemaIndexService {

    /** 全量重建。 */
    SchemaIndexResultVO rebuild(SemanticModelAggregate model, Long tenantId);
}
