package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

/** 业务词典的一行（meta_term）。 */
@Data
@Builder
public class TermViewDTO {

    private Long id;

    /** 用户嘴里的说法，如「流水」 */
    private String term;

    /** TABLE / COLUMN / METRIC */
    private String targetType;

    /** TABLE→表名；COLUMN→表名.列名（允许 schema 三段）；METRIC→指标 code */
    private String targetRef;

    /** 目标对象的业务名，找不到时退回 {@link #targetRef} */
    private String targetLabel;

    /** SYNONYM / ABBR / DIALECT / MISTAKE */
    private String kind;

    private String note;

    private Boolean enabled;
}
