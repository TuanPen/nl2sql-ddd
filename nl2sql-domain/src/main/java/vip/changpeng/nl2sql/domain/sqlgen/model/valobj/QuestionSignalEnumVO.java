package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;
import java.util.List;

/** 问句里的意图信号词。 */
@Getter
@AllArgsConstructor
public enum QuestionSignalEnumVO {

    /** 排行意图：要的是榜首，按指标值降序取前几名 */
    RANKING("ranking", "排行", List.of("最高", "最低", "最多", "最少", "最大", "最小",
            "排名", "排行", "前几", "top", "最畅销")),

    /** 走势意图：要的是时间序列，按时间维度排序 */
    TREND("trend", "走势", List.of("走势", "趋势", "变化", "增长", "波动", "每月", "按月",
            "逐月", "按天", "按周", "曲线"));

    private final String code;
    private final String info;
    private final List<String> keywords;

    /** 问句是否命中本信号。 */
    public boolean matches(String question) {
        if (StringUtils.isBlank(question)) {
            return false;
        }
        String text = question.toLowerCase(java.util.Locale.ROOT);
        return keywords.stream().anyMatch(text::contains);
    }

    public static QuestionSignalEnumVO getByCode(String code) {
        return Arrays.stream(values())
                .filter(item -> item.code.equals(code))
                .findFirst()
                .orElse(null);
    }
}
