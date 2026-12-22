package vip.changpeng.nl2sql.domain.retrieval.adapter.port;

import java.util.List;

/** 向量化端口。 */
public interface IEmbeddingPort {

    /** 单条向量化 */
    float[] embed(String text);

    /** 批量向量化。 */
    List<float[]> embedAll(List<String> texts);

    /** 向量维度；必须与 schema_chunk.embedding 的列定义一致 */
    int dimension();

    /** 当前生效模式，写进索引版本：dashscope:text-embedding-v3 / hash */
    String mode();

    /** 是否接了真实模型 */
    boolean realModel();
}
