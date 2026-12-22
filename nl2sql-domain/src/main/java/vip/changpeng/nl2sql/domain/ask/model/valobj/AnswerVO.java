package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;

import java.util.List;
import java.util.Map;

/** 一句人话答案 + 表头的中文列名。 */
@Getter
@Builder
public class AnswerVO {

    /** 一句话答案；澄清时是提示语，不是结论 */
    private final String text;

    /** 结果列的中文名，顺序与结果列一致；拒答或澄清时为空 */
    @Builder.Default
    private final List<String> columns = List.of();

    /** 原始列名 → 中文名；前端做单元格级提示时用 */
    @Builder.Default
    private final Map<String, String> labels = Map.of();

    /** 这次要不要先问用户一句。 */
    private final boolean clarifying;

    /** 澄清问题；结构与通道 B 的一致，前端只实现一种卡片 */
    @Builder.Default
    private final List<FreeformClarifyVO> clarify = List.of();

    /** 答案由哪条通道产出，用于前端提示"请核对口径" */
    private final AskChannelEnumVO channel;

    /** 纯文本答案 */
    public static AnswerVO text(String text, AskChannelEnumVO channel) {
        return AnswerVO.builder().text(text).channel(channel).build();
    }
}
