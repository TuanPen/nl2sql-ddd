package vip.changpeng.nl2sql.domain.meta.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import vip.changpeng.nl2sql.types.enums.IssueSeverityEnumVO;

/** 一条元数据自检问题。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MetaValidateIssueVO {

    /** 严重级别 */
    private IssueSeverityEnumVO severity;

    /** 问题定位：table:xxx / column:表.列 / metric:code / relation:左->右 */
    private String target;

    /** 给维护者看的说明，指明怎么改 */
    private String message;

    public static MetaValidateIssueVO error(String target, String message) {
        return MetaValidateIssueVO.builder()
                .severity(IssueSeverityEnumVO.ERROR)
                .target(target)
                .message(message)
                .build();
    }

    public static MetaValidateIssueVO warn(String target, String message) {
        return MetaValidateIssueVO.builder()
                .severity(IssueSeverityEnumVO.WARN)
                .target(target)
                .message(message)
                .build();
    }
}
