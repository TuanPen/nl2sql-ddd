package vip.changpeng.nl2sql.cases.dataset.impl;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vip.changpeng.nl2sql.api.dto.admin.DatasetSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasetViewDTO;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.dataset.IDatasetCase;
import vip.changpeng.nl2sql.cases.support.CodeFormat;
import vip.changpeng.nl2sql.cases.support.TenantScope;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasetCommandRepository;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasetRepository;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.datasource.model.valobj.DatasetStatusEnumVO;
import vip.changpeng.nl2sql.domain.tenant.adapter.port.ITenantQuotaPort;
import vip.changpeng.nl2sql.domain.tenant.model.valobj.QuotaCheckVO;
import vip.changpeng.nl2sql.types.common.TenantConstants;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** 数据集管理用例实现。 */
@Service
public class DatasetCaseImpl implements IDatasetCase {

    private static final Logger log = LoggerFactory.getLogger(DatasetCaseImpl.class);

    private static final String HINT_STATUS = "状态只能是 active / disabled";

    private static final String HINT_DATASOURCE =
            "先确认数据源编码是否正确、是否已停用，以及它是否与数据集属于同一租户";

    private final IDatasetRepository datasetRepository;

    private final IDatasetCommandRepository commandRepository;

    private final IDatasourceRepository datasourceRepository;

    private final ITenantQuotaPort quotaPort;

    private final TransactionTemplate transactionTemplate;

    public DatasetCaseImpl(IDatasetRepository datasetRepository,
                           IDatasetCommandRepository commandRepository,
                           IDatasourceRepository datasourceRepository,
                           ITenantQuotaPort quotaPort,
                           PlatformTransactionManager transactionManager) {
        this.datasetRepository = datasetRepository;
        this.commandRepository = commandRepository;
        this.datasourceRepository = datasourceRepository;
        this.quotaPort = quotaPort;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public List<DatasetViewDTO> list(Long actingTenantId) {
        Long scope = TenantScope.listScope(actingTenantId);
        // 一次查出数据源建 id→code 映射，避免每行再查一次（N+1）
        Map<Long, String> codeById = datasourceRepository.list(scope).stream()
                .collect(Collectors.toMap(DatasourceEntity::getId, DatasourceEntity::getCode));
        return datasetRepository.list(scope).stream()
                .map(entity -> toView(entity, codeById))
                .toList();
    }

    @Override
    public DatasetViewDTO detail(String code, Long actingTenantId) {
        DatasetEntity entity = requireExisting(code, actingTenantId);
        return toView(entity, Map.of());
    }

    @Override
    public DatasetViewDTO create(Long actingTenantId, DatasetSaveDTO dto) {
        String code = CodeFormat.require(dto.getCode(), "数据集编码");
        Long owner = TenantScope.resolveOwner(actingTenantId, dto.getTenantId(), "数据集");
        DatasourceEntity datasource = requireUsableDatasource(dto.getDatasourceCode(), owner);

        DatasetEntity entity = DatasetEntity.builder()
                .code(code)
                .name(StringUtils.trim(dto.getName()))
                .tenantId(owner)
                .datasourceId(datasource.getId())
                .status(statusOf(dto.getStatus(), DatasetStatusEnumVO.ACTIVE))
                .build();
        // 配额与插入同一事务，顺序「锁租户行 → 数用量 → 插入」不能换。
        transactionTemplate.executeWithoutResult(status -> {
            QuotaCheckVO quota = quotaPort.checkDatasets(owner, true);
            if (quota.exhausted()) {
                throw new AppException(MetaErrorStageEnumVO.CONFLICT.getCode(),
                        "租户 " + owner + " 的" + quota.hint(),
                        "停用不等于让出名额（停用的也计数），确需更多请让平台调高该租户的 max_datasets");
            }
            insertOrConflict(entity, code);
        });
        log.info("数据集新增: code={} tenant={} datasource={}", code, owner, datasource.getCode());
        return toView(requireExisting(code, actingTenantId),
                Map.of(datasource.getId(), datasource.getCode()));
    }

    /** 插入并把唯一键冲突翻译成 409。 */
    private void insertOrConflict(DatasetEntity entity, String code) {
        try {
            commandRepository.insert(entity);
        } catch (DuplicateKeyException e) {
            // 编码是主键，重复就是重复
            throw new AppException(MetaErrorStageEnumVO.CONFLICT.getCode(),
                    "数据集编码已存在：" + code, "换一个编码；改登记信息请用 PUT 更新已有数据集");
        }
    }

    @Override
    public DatasetViewDTO update(String code, Long actingTenantId, DatasetSaveDTO dto) {
        String target = CodeFormat.require(code, "数据集编码");
        DatasetEntity existing = requireExisting(target, actingTenantId);
        if (StringUtils.isNotBlank(dto.getCode()) && !target.equals(dto.getCode().trim())) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "路径里的编码与请求体不一致",
                    "编码不可修改：它是 meta_* / schema_chunk / 计划缓存的命名空间，改编码等于把它们全部变成孤儿");
        }

        // 归属租户不随更新改变：跨租户迁移数据集没有语义（元数据、索引、缓存都还挂在旧租户语义上）
        DatasourceEntity datasource = requireUsableDatasource(dto.getDatasourceCode(), existing.getTenantId());
        DatasetEntity entity = DatasetEntity.builder()
                .code(target)
                .name(StringUtils.trim(dto.getName()))
                .tenantId(existing.getTenantId())
                .datasourceId(datasource.getId())
                .status(statusOf(dto.getStatus(), existing.getStatus()))
                .build();

        int rows = commandRepository.update(entity);
        if (rows == 0) {
            throw notFound(target);
        }
        log.info("数据集更新: code={} tenant={} datasource={}", target, existing.getTenantId(),
                datasource.getCode());
        return toView(requireExisting(target, actingTenantId), Map.of(datasource.getId(), datasource.getCode()));
    }

    @Override
    public DatasetViewDTO disable(String code, Long actingTenantId) {
        DatasetEntity existing = requireExisting(code, actingTenantId);
        int rows = commandRepository.updateStatus(existing.getCode(), existing.getTenantId(),
                DatasetStatusEnumVO.DISABLED);
        if (rows == 0) {
            throw notFound(existing.getCode());
        }
        log.info("数据集停用: code={} tenant={}", existing.getCode(), existing.getTenantId());
        return toView(requireExisting(existing.getCode(), actingTenantId), Map.of());
    }

    // 归属与校验

    /** 取数据集并判归属： 只看存在与归属，不看状态 。 */
    private DatasetEntity requireExisting(String code, Long actingTenantId) {
        String target = CodeFormat.require(code, "数据集编码");
        DatasetEntity entity = datasetRepository.findByCode(target);
        if (entity == null || entity.getTenantId() == null
                || !TenantConstants.canAct(entity.getTenantId(), actingTenantId)) {
            if (entity != null) {
                log.warn("越权访问数据集: code={} owner={} acting={}", target, entity.getTenantId(),
                        TenantConstants.actingAs(actingTenantId));
            }
            throw notFound(target);
        }
        return entity;
    }

    /** 取数据源，要求"存在 + 可用 + 与目标租户一致"。 */
    private DatasourceEntity requireUsableDatasource(String datasourceCode, Long ownerTenantId) {
        String code = StringUtils.trimToNull(datasourceCode);
        if (code == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "缺少所属数据源 datasourceCode");
        }
        DatasourceEntity datasource = datasourceRepository.findByCode(code);
        if (datasource == null || !datasource.usable()
                || !ownerTenantId.equals(datasource.getTenantId())) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "所属数据源不可用：" + code, HINT_DATASOURCE);
        }
        return datasource;
    }

    private DatasetStatusEnumVO statusOf(String raw, DatasetStatusEnumVO fallback) {
        String value = StringUtils.trimToNull(raw);
        if (value == null) {
            return fallback;
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        for (DatasetStatusEnumVO candidate : DatasetStatusEnumVO.values()) {
            if (candidate.getCode().equals(normalized)) {
                return candidate;
            }
        }
        throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "状态不合法：" + raw, HINT_STATUS);
    }

    private AppException notFound(String code) {
        return new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(),
                "数据集不存在：" + code, "确认编码是否正确，以及它是否属于当前租户");
    }

    private DatasetViewDTO toView(DatasetEntity entity, Map<Long, String> codeById) {
        String datasourceCode = codeById.get(entity.getDatasourceId());
        if (datasourceCode == null) {
            DatasourceEntity datasource = datasourceRepository.findById(entity.getDatasourceId());
            datasourceCode = datasource == null ? "" : datasource.getCode();
        }
        return DatasetViewDTO.builder()
                .code(entity.getCode())
                .name(entity.getName())
                .datasourceCode(datasourceCode)
                .status(entity.getStatus() == null ? null : entity.getStatus().getCode())
                .tenantId(entity.getTenantId())
                .build();
    }
}
