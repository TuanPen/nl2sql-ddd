package vip.changpeng.nl2sql.types.common;

/** 召回相关阈值与维度。 */
public final class RecallConstants {

    /** 向量维度。 */
    public static final int EMBEDDING_DIMENSION = 1024;

    /** 单次向量化条数上限。 */
    public static final int EMBEDDING_BATCH_SIZE = 25;

    /** 向量召回条数：太少漏召回，太多把噪声带进 prompt 挤掉真正相关的表 */
    public static final int VECTOR_TOP_K = 12;

    /** 向量相似度噪声底线：低于此值的 chunk 直接丢弃。 */
    public static final double VECTOR_MIN_SCORE = 0.35;

    /** 相对截断：只保留得分不低于"最高分 × 该比例"的块。 */
    public static final double VECTOR_RELATIVE_RATIO = 0.75;

    /** 置信门槛：向量最高分达到此值才认为「语义层确实覆盖了这个问题」。 */
    public static final double VECTOR_CONFIDENT_SCORE = 0.50;

    /** 关键词命中权重：整词命中比向量相似更可信，给更高的分 */
    public static final double KEYWORD_EXACT_SCORE = 1.0;

    /** 关键词部分命中（问题里包含别名）权重 */
    public static final double KEYWORD_PARTIAL_SCORE = 0.6;

    /** 命中表数量超过此值时判定为"范围太宽"，交给上层决定是否换通道 */
    public static final int SCOPE_WIDE_TABLE_THRESHOLD = 6;

    /** 一个都没命中时的兜底表数量上限 */
    public static final int FALLBACK_TABLE_LIMIT = 3;

    private RecallConstants() {
    }
}
