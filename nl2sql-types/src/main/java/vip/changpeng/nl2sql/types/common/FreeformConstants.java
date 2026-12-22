package vip.changpeng.nl2sql.types.common;

/** 通道 B（模型直写 SQL）的默认上限。 */
public final class FreeformConstants {

    /** 单次提问最多重试几轮（含首轮）。 */
    public static final int MAX_ROUNDS = 2;

    /** 澄清轮次上限。 */
    public static final int MAX_CLARIFY_ROUNDS = 2;

    /** 单次澄清最多问几个问题。 */
    public static final int MAX_CLARIFY_QUESTIONS = 2;

    /** 通道 B 可下发的列数上限。 */
    public static final int MAX_COLUMNS = 120;

    private FreeformConstants() {
    }
}
