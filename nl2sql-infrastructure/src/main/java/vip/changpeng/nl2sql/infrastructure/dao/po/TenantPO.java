package vip.changpeng.nl2sql.infrastructure.dao.po;

import lombok.Data;

import java.time.LocalDateTime;

/** sys_tenant 的持久化对象，字段与表列一一对应。 */
@Data
public class TenantPO {

    private Long tenantId;
    private String tenantCode;
    private String tenantName;
    private String status;
    private LocalDateTime expireAt;
    private Integer maxDatasources;
    private Integer maxDatasets;
    private Integer openAppQuota;
    private String remark;
    private String createBy;
    private LocalDateTime createTime;
    private String updateBy;
    private LocalDateTime updateTime;
}
