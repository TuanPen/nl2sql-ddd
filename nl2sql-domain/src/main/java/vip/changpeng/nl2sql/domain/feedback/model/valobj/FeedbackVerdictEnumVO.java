package vip.changpeng.nl2sql.domain.feedback.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** 用户对一条问答的判断。 */
@Getter
@AllArgsConstructor
public enum FeedbackVerdictEnumVO {

    /** 答错了：数字不对，或者根本不是用户要的东西 */
    WRONG_ANSWER("WRONG_ANSWER", "答错了"),

    /** 口径不对：数可能是对的，但不是按业务约定的口径算的（如含了退款、漏了运费） */
    WRONG_CALIBER("WRONG_CALIBER", "口径不对"),

    /** 太慢：结果可用，但等待时间不可接受 */
    TOO_SLOW("TOO_SLOW", "太慢"),

    /** 有用：正向信号，用于把"改完到底变好没有"算成可对比的比例 */
    GOOD("GOOD", "有用");

    private final String code;

    private final String info;

    /** 宽松解析：前端传小写或带空格也接受。 */
    public static FeedbackVerdictEnumVO of(String raw) {
        if (StringUtils.isBlank(raw)) {
            return null;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        return Arrays.stream(values())
                .filter(item -> item.code.equals(normalized))
                .findFirst()
                .orElse(null);
    }

    /** 正向判断的编码，唯一用途是给问题队列排除。 */
    private static final List<String> POSITIVE_CODES = List.of(GOOD.code);

    /** 正向判断的编码列表；无正向取值时返回空列表，此时队列认为"有反馈就算被质疑"。 */
    public static List<String> positiveCodes() {
        return POSITIVE_CODES;
    }
}
