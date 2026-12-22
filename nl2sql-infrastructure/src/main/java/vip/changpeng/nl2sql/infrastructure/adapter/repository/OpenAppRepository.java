package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import jakarta.annotation.Resource;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.openapi.adapter.repository.IOpenAppRepository;
import vip.changpeng.nl2sql.domain.openapi.model.entity.OpenAppEntity;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;
import vip.changpeng.nl2sql.infrastructure.dao.IOpenAppDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.OpenAppPO;

/** 开放应用的仓储实现：PO → 实体，只做搬运与一次 scope 解析。 */
@Repository
public class OpenAppRepository implements IOpenAppRepository {

    @Resource
    private IOpenAppDao openAppDao;

    @Override
    public OpenAppEntity findById(long appId) {
        return toEntity(openAppDao.selectById(appId));
    }

    @Override
    public OpenAppEntity findByClientId(String clientId) {
        return toEntity(openAppDao.selectByClientId(clientId));
    }

    @Override
    public void touchLastUsed(long appId) {
        openAppDao.touchLastUsed(appId);
    }

    @Override
    public int countByTenant(long tenantId) {
        return openAppDao.countByTenant(tenantId);
    }

    private OpenAppEntity toEntity(OpenAppPO po) {
        if (po == null) {
            return null;
        }
        return OpenAppEntity.builder()
                .id(po.getId())
                .tenantId(po.getTenantId())
                .name(po.getName())
                .clientId(po.getClientId())
                .secretHash(po.getSecretHash())
                .secretPrefix(po.getSecretPrefix())
                .datasetCode(po.getDatasetCode())
                // 解析放在这里而不是 PO：库里可能存着词表外的值，parse 会原样保留它们， 于是"申请了但 token 里没有"不会发生
                .scopes(OpenApiScopeEnumVO.parse(po.getScopes()))
                .qps(po.getQps() == null ? 5 : po.getQps())
                .renewMode(po.getRenewMode())
                .idleTtl(po.getIdleTtl() == null ? 0 : po.getIdleTtl())
                .absoluteTtl(po.getAbsoluteTtl() == null ? 0 : po.getAbsoluteTtl())
                .uiTitle(po.getUiTitle())
                .uiWelcome(po.getUiWelcome())
                .uiPlaceholder(po.getUiPlaceholder())
                .status(po.getStatus())
                .delFlag(po.getDelFlag())
                .lastUsedAt(po.getLastUsedAt())
                .remark(po.getRemark())
                // 竖线分隔 → Set。
                .visibleColumns(parseVisibleColumns(po.getVisibleColumns()))
                .build();
    }

    /** 空/空白 → 空集合（不限制）。 */
    private java.util.Set<String> parseVisibleColumns(String raw) {
        if (raw == null || raw.isBlank()) {
            return java.util.Set.of();
        }
        return java.util.Arrays.stream(raw.split("\\|"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
    }
}
