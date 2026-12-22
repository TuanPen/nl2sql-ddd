package vip.changpeng.nl2sql.domain.tenant.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import vip.changpeng.nl2sql.domain.tenant.model.valobj.TenantStatusEnumVO;

import java.time.LocalDateTime;

/** 租户实体。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TenantEntity {

    /** 租户主键，平台视角为 0 时代表超管上下文 */
    private Long tenantId;

    /** 租户编码，全局唯一，用于按编码解析数据归属 */
    private String tenantCode;

    /** 租户名称 */
    private String tenantName;

    /** 状态 */
    private TenantStatusEnumVO status;

    /** 到期时间，为空表示长期有效 */
    private LocalDateTime expireAt;

    /** 数据源数量上限 */
    private Integer maxDatasources;

    /** 数据集数量上限 */
    private Integer maxDatasets;

    /** 开放应用数量上限 */
    private Integer openAppQuota;

    /** 备注 */
    private String remark;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 租户当前是否可用：状态正常且未过期。 */
    public boolean isAvailable(LocalDateTime now) {
        return TenantStatusEnumVO.NORMAL.equals(status) && !isExpired(now);
    }

    /** 是否已过期。 */
    public boolean isExpired(LocalDateTime now) {
        return expireAt != null && now != null && expireAt.isBefore(now);
    }
}
