package vip.changpeng.nl2sql.cases.datasource.impl;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vip.changpeng.nl2sql.api.dto.admin.ConnectionProbeResultDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasourceProbeDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasourceSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.DatasourceViewDTO;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.datasource.IDatasourceCase;
import vip.changpeng.nl2sql.cases.support.CodeFormat;
import vip.changpeng.nl2sql.cases.support.TenantScope;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasetRepository;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceCommandRepository;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.datasource.model.valobj.DatasourceStatusEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.datasource.adapter.port.IConnectionProbePort;
import vip.changpeng.nl2sql.domain.datasource.adapter.port.ISecretPort;
import vip.changpeng.nl2sql.domain.datasource.model.valobj.ConnectionProbeVO;
import vip.changpeng.nl2sql.domain.tenant.adapter.port.ITenantQuotaPort;
import vip.changpeng.nl2sql.domain.tenant.model.valobj.QuotaCheckVO;
import vip.changpeng.nl2sql.types.common.TenantConstants;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.List;
import java.util.Locale;

/** 数据源管理用例实现。 */
@Service
public class DatasourceCaseImpl implements IDatasourceCase {

    private static final Logger log = LoggerFactory.getLogger(DatasourceCaseImpl.class);

    private static final String HINT_PASSWORD_IN_URL =
            "密码请写在 password 字段，不要拼进 JDBC URL：URL 会原样回显，拼进去等于明文存密码";

    private static final String HINT_URL_DIALECT =
            "支持的连接串前缀：jdbc:postgresql: / jdbc:mysql: / jdbc:mariadb:（方言由它推断）";

    private static final String HINT_STATUS = "状态只能是 active / disabled";

    private static final String HINT_NEW_PASSWORD = "新建数据源必须给出密码（password 字段）；密码只以密文落库，之后不再回显";

    /** 试连超时（秒）。 */
    private static final int PROBE_TIMEOUT_SECONDS = 5;

    private final IDatasourceRepository datasourceRepository;

    private final IDatasourceCommandRepository commandRepository;

    private final IDatasetRepository datasetRepository;

    private final ISecretPort secretPort;

    private final IConnectionProbePort probePort;

    private final ITenantQuotaPort quotaPort;

    private final TransactionTemplate transactionTemplate;

    public DatasourceCaseImpl(IDatasourceRepository datasourceRepository,
                              IDatasourceCommandRepository commandRepository,
                              IDatasetRepository datasetRepository,
                              ISecretPort secretPort,
                              IConnectionProbePort probePort,
                              ITenantQuotaPort quotaPort,
                              PlatformTransactionManager transactionManager) {
        this.datasourceRepository = datasourceRepository;
        this.commandRepository = commandRepository;
        this.datasetRepository = datasetRepository;
        this.secretPort = secretPort;
        this.probePort = probePort;
        this.quotaPort = quotaPort;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public List<DatasourceViewDTO> list(Long actingTenantId) {
        return datasourceRepository.list(TenantScope.listScope(actingTenantId)).stream()
                .map(this::toView)
                .toList();
    }

    @Override
    public DatasourceViewDTO detail(String code, Long actingTenantId) {
        return toView(require(code, actingTenantId));
    }

    @Override
    public DatasourceViewDTO create(Long actingTenantId, DatasourceSaveDTO dto) {
        String code = CodeFormat.require(dto.getCode(), "数据源编码");
        Long owner = TenantScope.resolveOwner(actingTenantId, dto.getTenantId(), "数据源");
        String jdbcUrl = requireJdbcUrl(dto.getJdbcUrl());
        String password = StringUtils.trimToNull(dto.getPassword());
        if (password == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "缺少密码", HINT_NEW_PASSWORD);
        }

        DatasourceEntity entity = baseEntity(dto, code, owner, jdbcUrl)
                .passwordEnc(secretPort.encrypt(password))
                .keyVersion(secretPort.currentVersion())
                .build();
        // 配额判定必须与插入在同一个事务里，且"锁租户行 → 数用量 → 插入"顺序不能换： 两个请求同时数到 2/3、同时插入，就变成 4 个。
        transactionTemplate.executeWithoutResult(status -> {
            QuotaCheckVO quota = quotaPort.checkDatasources(owner, true);
            if (quota.exhausted()) {
                throw new AppException(MetaErrorStageEnumVO.CONFLICT.getCode(),
                        "租户 " + owner + " 的" + quota.hint(),
                        "停用不等于让出名额（停用的也计数），确需更多请让平台调高该租户的 max_datasources");
            }
            try {
                commandRepository.insert(entity);
            } catch (DuplicateKeyException e) {
                // 不在写之前查重：查重与写入之间的空隙，正好是两个人同时建同一编码的窗口
                throw new AppException(MetaErrorStageEnumVO.CONFLICT.getCode(),
                        "数据源编码已存在：" + code, "换一个编码；改配置请用 PUT 更新已有数据源");
            }
        });
        log.info("数据源新增: code={} tenant={} dialect={}", code, owner,
                SqlDialectEnumVO.fromJdbcUrl(jdbcUrl));
        return toView(require(code, actingTenantId));
    }

    @Override
    public DatasourceViewDTO update(String code, Long actingTenantId, DatasourceSaveDTO dto) {
        String target = CodeFormat.require(code, "数据源编码");
        // 先取一次：既做越权判断，也拿到权威的归属租户——租户不随更新改变
        DatasourceEntity existing = require(target, actingTenantId);
        if (StringUtils.isNotBlank(dto.getCode()) && !target.equals(dto.getCode().trim())) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "路径里的编码与请求体不一致", "更新时以路径编码为准，body 里不要改 code");
        }

        String jdbcUrl = requireJdbcUrl(dto.getJdbcUrl());
        String password = StringUtils.trimToNull(dto.getPassword());
        DatasourceEntity entity = baseEntity(dto, target, existing.getTenantId(), jdbcUrl)
                // 空 = 不改密码：SQL 里 COALESCE 保留原密文，同时也保留原 key_version
                .passwordEnc(password == null ? null : secretPort.encrypt(password))
                .keyVersion(password == null ? null : secretPort.currentVersion())
                .build();

        int rows = commandRepository.update(entity);
        if (rows == 0) {
            throw notFound(target);
        }
        log.info("数据源更新: code={} tenant={} 改密码={}", target, existing.getTenantId(), password != null);
        return toView(require(target, actingTenantId));
    }

    @Override
    public DatasourceViewDTO disable(String code, Long actingTenantId) {
        DatasourceEntity existing = require(code, actingTenantId);
        int active = datasetRepository.countActiveByDatasource(existing.getId());
        if (active > 0) {
            throw new AppException(MetaErrorStageEnumVO.CONFLICT.getCode(),
                    "该数据源下还有 " + active + " 个可用数据集，不能停用：" + existing.getCode(),
                    "先把这些数据集停用或改挂到别的数据源；直接停数据源会让它们立刻答不出数，而它们自己的配置页看起来一切正常");
        }
        int rows = commandRepository.updateStatus(existing.getCode(), existing.getTenantId(),
                DatasourceStatusEnumVO.DISABLED);
        if (rows == 0) {
            throw notFound(existing.getCode());
        }
        log.info("数据源停用: code={} tenant={}", existing.getCode(), existing.getTenantId());
        return toView(require(existing.getCode(), actingTenantId));
    }

    @Override
    public ConnectionProbeResultDTO probe(DatasourceProbeDTO dto) {
        if (dto == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "缺少试连参数");
        }
        String url = requireJdbcUrl(dto.getJdbcUrl());
        String username = StringUtils.trimToNull(dto.getUsername());
        if (username == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "缺少账号 username");
        }
        // 密码允许为空：trust / peer 认证的库确实不需要密码， 强制非空会让这类库永远通不过试连，而它们本来能用
        String password = dto.getPassword() == null ? "" : dto.getPassword();
        log.info("试连请求: url={} user={}", safeUrl(url), username);
        return toResult(probePort.probe(url, username, password, PROBE_TIMEOUT_SECONDS));
    }

    @Override
    public ConnectionProbeResultDTO probeStored(String code, Long actingTenantId) {
        DatasourceEntity existing = require(code, actingTenantId);
        log.info("试连已存配置: code={} tenant={}", existing.getCode(), existing.getTenantId());
        return toResult(probePort.probeStored(existing, PROBE_TIMEOUT_SECONDS));
    }

    private ConnectionProbeResultDTO toResult(ConnectionProbeVO vo) {
        return ConnectionProbeResultDTO.builder()
                .ok(vo.isOk())
                .elapsedMillis(vo.getElapsedMillis())
                .product(vo.getProduct())
                .driverVersion(vo.getDriverVersion())
                .error(vo.getError())
                .build();
    }

    /** 日志里去掉查询串：连接串常带账号与网络参数，整串进日志等于散播内部拓扑 */
    private String safeUrl(String jdbcUrl) {
        if (jdbcUrl == null) {
            return "-";
        }
        int mark = jdbcUrl.indexOf('?');
        return mark < 0 ? jdbcUrl : jdbcUrl.substring(0, mark);
    }

    // 归属与校验

    private DatasourceEntity require(String code, Long actingTenantId) {
        String target = CodeFormat.require(code, "数据源编码");
        DatasourceEntity entity = datasourceRepository.findByCode(target);
        if (entity == null || !TenantConstants.canAct(entity.getTenantId(), actingTenantId)) {
            if (entity != null) {
                log.warn("越权访问数据源: code={} owner={} acting={}", target, entity.getTenantId(),
                        TenantConstants.actingAs(actingTenantId));
            }
            throw notFound(target);
        }
        return entity;
    }

    private String requireJdbcUrl(String raw) {
        String url = StringUtils.trimToNull(raw);
        if (url == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "缺少 JDBC URL");
        }
        if (url.toLowerCase(Locale.ROOT).contains("password=")) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "JDBC URL 里不允许出现 password 参数", HINT_PASSWORD_IN_URL);
        }
        if (SqlDialectEnumVO.fromJdbcUrl(url) == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "无法从 JDBC URL 识别方言：" + url, HINT_URL_DIALECT);
        }
        return url;
    }

    /** 状态解析：不认的取值直接 400，不兜底。 */
    private DatasourceStatusEnumVO statusOf(String raw, DatasourceStatusEnumVO fallback) {
        String value = StringUtils.trimToNull(raw);
        if (value == null) {
            return fallback;
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        for (DatasourceStatusEnumVO candidate : DatasourceStatusEnumVO.values()) {
            if (candidate.getCode().equals(normalized)) {
                return candidate;
            }
        }
        throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "状态不合法：" + raw, HINT_STATUS);
    }

    private DatasourceEntity.DatasourceEntityBuilder baseEntity(DatasourceSaveDTO dto, String code,
                                                               Long owner, String jdbcUrl) {
        return DatasourceEntity.builder()
                .code(code)
                .name(StringUtils.trim(dto.getName()))
                .jdbcUrl(jdbcUrl)
                .username(StringUtils.trim(dto.getUsername()))
                .poolMax(positive(dto.getPoolMax(), DatasourceEntity.DEFAULT_POOL_MAX))
                .connTimeoutMillis(positive(dto.getConnTimeoutMillis(),
                        DatasourceEntity.DEFAULT_CONN_TIMEOUT_MILLIS))
                .idleTimeoutMillis(positive(dto.getIdleTimeoutMillis(),
                        DatasourceEntity.DEFAULT_IDLE_TIMEOUT_MILLIS))
                .maxLifetimeMillis(positive(dto.getMaxLifetimeMillis(),
                        DatasourceEntity.DEFAULT_MAX_LIFETIME_MILLIS))
                .queryTimeoutSeconds(positive(dto.getQueryTimeoutSeconds(),
                        DatasourceEntity.DEFAULT_QUERY_TIMEOUT_SECONDS))
                .maxRows(positive(dto.getMaxRows(), DatasourceEntity.DEFAULT_MAX_ROWS))
                // 只有明确写 false 才关只读；null 视为开启，"没填"不该等于"允许写"
                .readOnly(!Boolean.FALSE.equals(dto.getReadOnly()))
                .status(statusOf(dto.getStatus(), DatasourceStatusEnumVO.ACTIVE))
                .tenantId(owner);
    }

    private int positive(Integer value, int fallback) {
        return value == null || value <= 0 ? fallback : value;
    }

    private AppException notFound(String code) {
        return new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(),
                "数据源不存在：" + code, "确认编码是否正确，以及它是否属于当前租户");
    }

    private DatasourceViewDTO toView(DatasourceEntity entity) {
        return DatasourceViewDTO.builder()
                .code(entity.getCode())
                .name(entity.getName())
                .jdbcUrl(entity.getJdbcUrl())
                .username(entity.getUsername())
                // 只报"有没有配"，不报内容：密文也不下发。
                .passwordConfigured(entity.getPasswordEnc() != null && !entity.getPasswordEnc().isBlank())
                .keyVersion(entity.getKeyVersion())
                .dbProduct(entity.getDbProduct())
                .poolMax(entity.getPoolMax())
                .connTimeoutMillis(entity.getConnTimeoutMillis())
                .idleTimeoutMillis(entity.getIdleTimeoutMillis())
                .maxLifetimeMillis(entity.getMaxLifetimeMillis())
                .queryTimeoutSeconds(entity.getQueryTimeoutSeconds())
                .maxRows(entity.getMaxRows())
                .readOnly(entity.isReadOnly())
                .status(entity.getStatus() == null ? null : entity.getStatus().getCode())
                .revision(entity.getRevision())
                .tenantId(entity.getTenantId())
                .build();
    }
}
