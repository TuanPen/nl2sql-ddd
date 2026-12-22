package vip.changpeng.nl2sql.infrastructure.adapter.port;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.openapi.adapter.port.ITenantStatePort;
import vip.changpeng.nl2sql.domain.tenant.adapter.repository.ITenantRepository;
import vip.changpeng.nl2sql.domain.tenant.model.entity.TenantEntity;
import vip.changpeng.nl2sql.types.common.TenantConstants;

import java.time.LocalDateTime;

/** 租户可用性判断，复用管理台的租户仓储。 */
@Slf4j
@Repository
public class TenantStateAdapter implements ITenantStatePort {

    private final ITenantRepository tenantRepository;

    public TenantStateAdapter(ITenantRepository tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    @Override
    public boolean active(long tenantId) {
        if (TenantConstants.PLATFORM_TENANT_ID == tenantId) {
            return true;
        }
        TenantEntity tenant = tenantRepository.findById(tenantId);
        if (tenant == null) {
            // 未注册租户放行（与配额判定、登录判定同一口径，见 ITenantStatePort 注释）。
            log.warn("应用所属租户未在 sys_tenant 中注册，开放平台放行: tenantId={}", tenantId);
            return true;
        }
        return tenant.isAvailable(LocalDateTime.now());
    }
}
