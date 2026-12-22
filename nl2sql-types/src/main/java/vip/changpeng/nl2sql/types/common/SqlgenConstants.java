package vip.changpeng.nl2sql.types.common;

/** SQL 生成与执行相关阈值。 */
public final class SqlgenConstants {

    /** 单次查询最大返回行数；模型给的 limit 超过此值时被裁剪 */
    public static final int MAX_LIMIT = 1000;

    /** 未指定 limit 时的默认返回行数 */
    public static final int DEFAULT_LIMIT = 200;

    /** 复合查询最多子计划数（一期只支持二元，留余量为后续扩展） */
    public static final int MAX_COMPOSITE_PLANS = 2;

    /** 指标 output name 的最大长度，超长别名会让表头与图表标签错位 */
    public static final int MAX_OUTPUT_NAME_LENGTH = 64;

    /** 自愈轮数上限。 */
    public static final int HEAL_MAX_ROUNDS = 2;

    private SqlgenConstants() {
    }
}
