package vip.changpeng.nl2sql.cases.openapi;

import vip.changpeng.nl2sql.api.dto.admin.OpenAppQuotaDTO;
import vip.changpeng.nl2sql.api.dto.admin.OpenAppSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.OpenAppSecretDTO;
import vip.changpeng.nl2sql.api.dto.admin.OpenAppSelfTestDTO;
import vip.changpeng.nl2sql.api.dto.admin.OpenAppViewDTO;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiUsageDTO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.AppChangeVO;

import java.util.List;

/** 开放应用的管理面用例（/api/admin/apps）。 */
public interface IOpenAppCase {

    /** 清单：平台视角看全部租户，其余只看自己。 */
    List<OpenAppViewDTO> list(Long actingTenantId);

    /** 详情。 */
    OpenAppViewDTO detail(long appId, Long actingTenantId);

    /** 新建。 */
    OpenAppSecretDTO create(Long actingTenantId, OpenAppSaveDTO dto);

    /** 改配置。 */
    OpenAppViewDTO update(long appId, Long actingTenantId, OpenAppSaveDTO dto);

    /** 启用 / 停用。 */
    OpenAppViewDTO updateStatus(long appId, Long actingTenantId, String status);

    /** 重置密钥。 */
    OpenAppSecretDTO resetSecret(long appId, Long actingTenantId);

    /** 软删。 */
    OpenAppViewDTO delete(long appId, Long actingTenantId);

    /** 配额指示（列表页常驻） */
    OpenAppQuotaDTO quota(Long actingTenantId);

    /** 自检：把交付前必须满足的前置条件一次验完。 */
    OpenAppSelfTestDTO selfTest(long appId, Long actingTenantId);

    /** 变更记录，按时间倒序。 */
    List<AppChangeVO> changes(long appId, Long actingTenantId, Integer limit);

    /** 调用用量（管理台详情页的第一个 tab）。 */
    OpenApiUsageDTO usage(long appId, Long actingTenantId, String days);
}
