package vip.changpeng.nl2sql.infrastructure.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import vip.changpeng.nl2sql.infrastructure.dao.po.SchemaChunkPO;

import java.util.List;

/** 索引块 DAO（平台库 schema_chunk）。 */
@Mapper
public interface ISchemaChunkDao {

    /** 向量检索。 */
    List<SchemaChunkPO> searchByVector(@Param("datasetId") String datasetId,
                                       @Param("vector") String vector,
                                       @Param("topK") int topK,
                                       @Param("minScore") double minScore);

    List<SchemaChunkPO> listByDataset(@Param("datasetId") String datasetId);

    /** 当前索引的构建模式；没有索引返回 null */
    String selectIndexVersion(@Param("datasetId") String datasetId);

    int countByDataset(@Param("datasetId") String datasetId);

    int deleteByDataset(@Param("datasetId") String datasetId);

    int insertBatch(@Param("list") List<SchemaChunkPO> chunks);
}
