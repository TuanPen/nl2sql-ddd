package vip.changpeng.nl2sql.api.dto.admin;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 保存结果：HTTP 200 的两种结局。 */
@Data
@Builder
public class MetaMetricSaveResultDTO {

    /** 是否落库；false 表示自检未通过、已回滚 */
    private boolean saved;

    /** 保存后的指标编码（新增时前端要拿到它做后续跳转） */
    private String code;

    /** 与本次改动有关的问题：ERROR 全量 + 本对象的 WARN */
    private List<MetaIssueDTO> issues;

    /** 与本次改动无关、因此未返回的 WARN 条数。 */
    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    private int otherWarnCount;

    public static MetaMetricSaveResultDTO saved(String code, List<MetaIssueDTO> issues, int otherWarnCount) {
        return MetaMetricSaveResultDTO.builder()
                .saved(true)
                .code(code)
                .issues(issues)
                .otherWarnCount(otherWarnCount)
                .build();
    }

    public static MetaMetricSaveResultDTO rejected(String code, List<MetaIssueDTO> issues, int otherWarnCount) {
        return MetaMetricSaveResultDTO.builder()
                .saved(false)
                .code(code)
                .issues(issues)
                .otherWarnCount(otherWarnCount)
                .build();
    }
}
