package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

/** 语义层质量摘要（待办页顶部卡片）。 */
@Data
@Builder
public class MetaSummaryDTO {

    private int tables;

    private int columns;

    private int businessColumns;

    private int relations;

    private int metrics;

    private int metricsWithoutFilter;

    private int columnsMissingBizName;

    private int enumWithoutDict;

    private int pendingReview;

    private int notQueryable;
}
