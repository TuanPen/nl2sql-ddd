package vip.changpeng.nl2sql.domain.meta.adapter.repository;

import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;

/** 语义模型仓储。 */
public interface IMetaRepository {

    /** 加载指定数据集在某租户下的语义模型。 */
    SemanticModelAggregate load(String datasetCode, Long tenantId);

    /** 语义层指纹：语义层内容的短摘要，内容一变返回值就变。 */
    String semanticDigest(String datasetCode, Long tenantId);

    /** 向量索引是否落后于元数据。 */
    default boolean indexStale(String datasetCode, Long tenantId) {
        return false;
    }
}
