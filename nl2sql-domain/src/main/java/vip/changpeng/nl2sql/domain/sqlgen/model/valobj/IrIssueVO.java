package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import vip.changpeng.nl2sql.types.enums.IssueSeverityEnumVO;

/** IR 校验发现的一个问题。 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class IrIssueVO {

    /** 严重级别：ERROR 阻断执行，WARN 只降低回答质量 */
    private IssueSeverityEnumVO severity;

    /** 出问题的位置：dimensions[0].grain、filters[2].op 这类可定位的路径 */
    private String location;

    /** 问题描述 */
    private String message;

    /** 修复建议；为空时前端不显示这一行 */
    private String hint;

    public static IrIssueVO error(String location, String message, String hint) {
        return IrIssueVO.builder()
                .severity(IssueSeverityEnumVO.ERROR)
                .location(location)
                .message(message)
                .hint(hint)
                .build();
    }

    public static IrIssueVO warn(String location, String message, String hint) {
        return IrIssueVO.builder()
                .severity(IssueSeverityEnumVO.WARN)
                .location(location)
                .message(message)
                .hint(hint)
                .build();
    }

    /** 是否阻断执行。 */
    public boolean blocking() {
        return IssueSeverityEnumVO.ERROR == severity;
    }
}
