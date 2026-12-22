package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.List;

/** 一个澄清问题。 */
@Getter
@Builder
@AllArgsConstructor
public class FreeformClarifyVO {

    /** 问题标识，用户回答时带回；模型没给时由解析层按序号补 */
    private final String id;

    /** 问用户的话 */
    private final String question;

    /** 预置选项；为空表示只能自由输入 */
    @Builder.Default
    private final List<String> options = List.of();

    /** 是否允许自由输入。 */
    @Builder.Default
    private final boolean allowFreeText = true;

    public boolean valid() {
        return StringUtils.isNotBlank(question);
    }
}
