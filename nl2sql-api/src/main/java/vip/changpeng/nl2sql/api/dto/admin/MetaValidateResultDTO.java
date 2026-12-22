package vip.changpeng.nl2sql.api.dto.admin;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.util.ArrayList;
import java.util.List;

/** 语义层校验报告（POST /meta/validate 的响应）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MetaValidateResultDTO {

    private String datasetCode;

    /** 阻断性问题：有它就不能提交 */
    @Builder.Default
    private List<Issue> errors = new ArrayList<>();

    /** 提醒性问题：可以提交，但值得看一眼 */
    @Builder.Default
    private List<Issue> warnings = new ArrayList<>();

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Issue {

        /** 出问题的对象标识（表名 / 列名 / 指标编码）。 */
        private String target;

        private String message;

        /** 原始严重度串，便于前端做样式分支 */
        private String severity;
    }
}
