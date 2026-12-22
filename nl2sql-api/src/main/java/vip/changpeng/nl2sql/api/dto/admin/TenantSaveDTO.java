package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Data;

/** 租户新增 / 更新请求。 */
@Data
public class TenantSaveDTO {

    /** 仅新增。 */
    private String tenantCode;

    private String tenantName;

    /** 0 正常 / 1 停用 */
    private String status;

    /** 到期时间（ISO-8601）；空表示不过期 */
    private String expireAt;

    /** 数据源上限；0 = 不限 */
    private Integer maxDatasources;

    /** 数据集上限；0 = 不限 */
    private Integer maxDatasets;

    /** 开放应用上限；0 = 一个都不能建 */
    private Integer openAppQuota;

    private String remark;
}
