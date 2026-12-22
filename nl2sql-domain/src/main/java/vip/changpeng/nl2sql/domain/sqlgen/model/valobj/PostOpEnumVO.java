package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;
import java.util.Locale;

/** 指标列的后置算子：作用在已聚合列上的变换。 */
@Getter
@AllArgsConstructor
public enum PostOpEnumVO {

    /** 占全部行的比例：x / SUM(x) OVER ()，恒在 0~1；无分组维度时恒为 1。 */
    RATIO_TO_TOTAL("_share", "占比"),

    /** 累计：SUM(x) OVER (ORDER BY dt)，本期只放行时间维度。 */
    CUMULATIVE("_cum", "累计"),

    /** 环比：(x - LAG(x)) / LAG(x)。 */
    MOM("_mom", "环比"),

    /** 同比：(x - LAG(x, n)) / LAG(x, n)，n 由粒度决定。 */
    YOY("_yoy", "同比");

    private final String suffix;
    private final String info;

    /** 解析模型给的值；不认识的返回 null，由校验层给出"可用算子"清单而不是静默忽略。 */
    public static PostOpEnumVO getByCode(String code) {
        if (StringUtils.isBlank(code)) {
            return null;
        }
        String v = code.trim().toUpperCase(Locale.ROOT);
        return Arrays.stream(values())
                .filter(item -> item.name().equals(v))
                .findFirst()
                .orElse(null);
    }

    public static String allCodes() {
        return Arrays.stream(values()).map(Enum::name).toList().toString();
    }

    /** 是否需要窗口排序（占比不需要：它取全表合计，与行顺序无关）。 */
    public boolean needsOrdering() {
        return this != RATIO_TO_TOTAL;
    }

    /** 是否需要"上一期"。 */
    public boolean needsPreviousPeriod() {
        return this == MOM || this == YOY;
    }

    /** 同比的期数偏移：LAG(x, n) 里的 n。 */
    public int lagOffset(TimeGrainEnumVO grain) {
        if (this != YOY) {
            return 1;
        }
        return grain == null ? 365 : grain.periodsPerYear();
    }
}
