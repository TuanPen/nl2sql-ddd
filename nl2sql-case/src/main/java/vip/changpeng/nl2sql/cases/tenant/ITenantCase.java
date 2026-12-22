package vip.changpeng.nl2sql.cases.tenant;

import vip.changpeng.nl2sql.api.dto.admin.TenantSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.TenantViewDTO;

import java.util.List;

/** 租户管理（/api/admin/tenants）。 */
public interface ITenantCase {

    /** 清单：全部租户，带用量。 */
    List<TenantViewDTO> list();

    TenantViewDTO detail(long tenantId);

    /** 新建。 */
    TenantViewDTO create(TenantSaveDTO dto);

    /** 改配置。 */
    TenantViewDTO update(long tenantId, TenantSaveDTO dto);

    /** 启停。 */
    TenantViewDTO updateStatus(long tenantId, String status);
}
