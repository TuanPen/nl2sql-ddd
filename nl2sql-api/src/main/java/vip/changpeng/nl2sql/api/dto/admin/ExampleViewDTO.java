package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 示例库的一条记录。 */
@Data
@Builder
public class ExampleViewDTO {

    private Long id;

    private String datasetCode;

    /** seed（人工登记）/ promoted（日志采纳）。 */
    private String kind;

    private String question;

    private String metric;

    private List<String> tags;

    /** IR 的 JSON 文本（通道 A 的示例） */
    private String ir;

    /** SQL 文本（通道 B 的示例） */
    private String sqlText;

    private String source;

    private Long sourceLogId;

    private Boolean enabled;

    private Integer ord;
}
