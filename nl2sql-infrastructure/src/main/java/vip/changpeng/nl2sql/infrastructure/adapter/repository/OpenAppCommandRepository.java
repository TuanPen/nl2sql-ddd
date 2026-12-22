package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.openapi.adapter.repository.IOpenAppCommandRepository;
import vip.changpeng.nl2sql.domain.openapi.model.entity.OpenAppEntity;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.AppChangeVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;
import vip.changpeng.nl2sql.infrastructure.dao.IOpenAppDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.OpenAppLogPO;
import vip.changpeng.nl2sql.infrastructure.dao.po.OpenAppPO;

import java.util.List;

/** 开放应用写侧仓储的实现：PO ↔ 实体搬运，不吞异常。 */
@Repository
public class OpenAppCommandRepository implements IOpenAppCommandRepository {

    @Resource
    private IOpenAppDao dao;

    @Resource
    private ObjectMapper objectMapper;

    @Override
    public long insert(OpenAppEntity app) {
        OpenAppPO po = toPO(app);
        dao.insert(po);
        return po.getId() == null ? 0L : po.getId();
    }

    @Override
    public int update(OpenAppEntity app) {
        return dao.update(toPO(app));
    }

    @Override
    public int updateSecret(long appId, String secretHash, String secretPrefix) {
        return dao.updateSecret(appId, secretHash, secretPrefix);
    }

    @Override
    public int updateStatus(long appId, String status) {
        return dao.updateStatus(appId, status);
    }

    @Override
    public int softDelete(long appId) {
        return dao.softDelete(appId);
    }

    @Override
    public List<OpenAppEntity> list(Long tenantId) {
        return dao.selectList(tenantId).stream().map(this::toEntity).toList();
    }

    @Override
    public boolean nameTaken(long tenantId, String name, long excludeAppId) {
        return dao.countByName(tenantId, name, excludeAppId) > 0;
    }

    @Override
    public void log(long appId, long tenantId, String action,
                    java.util.Map<String, Object> before, java.util.Map<String, Object> after,
                    String operator, Long operatorTenantId) {
        OpenAppLogPO po = new OpenAppLogPO();
        po.setAppId(appId);
        po.setAction(action);
        po.setBeforeJson(toJson(before));
        po.setAfterJson(toJson(after));
        po.setOperator(operator);
        po.setOperatorTenantId(operatorTenantId);
        po.setTenantId(tenantId);
        dao.insertLog(po);
    }

    /** Map → JSON 文本。 */
    private String toJson(java.util.Map<String, Object> map) {
        if (map == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(map);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("变更快照无法序列化: " + e.getMessage(), e);
        }
    }

    @Override
    public List<AppChangeVO> changes(long appId, int limit) {
        return dao.selectLogs(appId, limit).stream()
                .map(po -> AppChangeVO.builder()
                        .appId(po.getAppId())
                        .action(po.getAction())
                        .beforeJson(po.getBeforeJson())
                        .afterJson(po.getAfterJson())
                        .operator(po.getOperator())
                        .operatorTenantId(po.getOperatorTenantId())
                        .createdAt(po.getCreatedAt())
                        .build())
                .toList();
    }

    // 转换

    private OpenAppPO toPO(OpenAppEntity app) {
        OpenAppPO po = new OpenAppPO();
        po.setId(app.getId());
        po.setTenantId(app.getTenantId());
        po.setName(app.getName());
        po.setClientId(app.getClientId());
        po.setSecretHash(app.getSecretHash());
        po.setSecretPrefix(app.getSecretPrefix());
        po.setDatasetCode(app.getDatasetCode());
        // 入库前归一：去重 + 按词表排序。
        po.setScopes(OpenApiScopeEnumVO.join(app.getScopes()));
        po.setQps(app.getQps());
        po.setRenewMode(app.getRenewMode());
        po.setIdleTtl(app.getIdleTtl());
        po.setAbsoluteTtl(app.getAbsoluteTtl());
        po.setUiTitle(app.getUiTitle());
        po.setUiWelcome(app.getUiWelcome());
        po.setUiPlaceholder(app.getUiPlaceholder());
        po.setStatus(app.getStatus());
        po.setDelFlag(app.getDelFlag());
        po.setRemark(app.getRemark());
        // Set → 竖线分隔串，mapper 里 string_to_array 转回 text[]
        po.setVisibleColumns(app.getVisibleColumns() == null || app.getVisibleColumns().isEmpty()
                ? ""
                : String.join("|", app.getVisibleColumns()));
        return po;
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
                .build();
    }
}
