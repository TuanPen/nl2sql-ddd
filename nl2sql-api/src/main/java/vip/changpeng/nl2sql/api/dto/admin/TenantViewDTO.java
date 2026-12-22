package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

/** 租户的回显。 */
@Data
@Builder
public class TenantViewDTO {

    private Long tenantId;

    private String tenantCode;

    private String tenantName;

    /** 0 正常 / 1 停用 */
    private String status;

    /** 到期时间；空表示不过期 */
    private String expireAt;

    /** 是否已过期（与 status 是两个独立闸门，任一不满足都算不可用） */
    private boolean expired;

    /** 综合可用性：status 正常且未过期 */
    private boolean available;

    /** 数据源上限；0 = 不限 */
    private int maxDatasources;

    private int datasourceUsed;

    /** 数据集上限；0 = 不限 */
    private int maxDatasets;

    private int datasetUsed;

    /** 开放应用上限；0 = 一个都不能建（与上面两列语义不同） */
    private int openAppQuota;

    private int appUsed;

    private String remark;

    private String createTime;
}
