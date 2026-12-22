package vip.changpeng.nl2sql.cases.openapi.impl;

import lombok.extern.slf4j.Slf4j;import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vip.changpeng.nl2sql.api.dto.admin.OpenAppQuotaDTO;
import vip.changpeng.nl2sql.api.dto.admin.OpenAppSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.OpenAppSecretDTO;
import vip.changpeng.nl2sql.api.dto.admin.OpenAppSelfTestDTO;
import vip.changpeng.nl2sql.api.dto.admin.OpenAppViewDTO;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiUsageDTO;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.openapi.IOpenApiUsageCase;
import vip.changpeng.nl2sql.cases.openapi.IOpenAppCase;
import vip.changpeng.nl2sql.cases.support.TenantScope;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasetRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.openapi.adapter.port.ISecretHashPort;
import vip.changpeng.nl2sql.domain.openapi.adapter.repository.IOpenAppCommandRepository;
import vip.changpeng.nl2sql.domain.openapi.adapter.repository.IOpenAppRepository;
import vip.changpeng.nl2sql.domain.openapi.model.entity.OpenAppEntity;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.AppChangeVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;
import vip.changpeng.nl2sql.domain.openapi.service.IOpenApiTokenService;
import vip.changpeng.nl2sql.domain.openapi.service.impl.OpenAppCredential;
import vip.changpeng.nl2sql.domain.tenant.adapter.port.ITenantQuotaPort;
import vip.changpeng.nl2sql.domain.tenant.model.entity.TenantEntity;
import vip.changpeng.nl2sql.domain.tenant.adapter.repository.ITenantRepository;
import vip.changpeng.nl2sql.domain.tenant.model.valobj.QuotaCheckVO;
import vip.changpeng.nl2sql.types.common.OpenApiConstants;
import vip.changpeng.nl2sql.types.common.TenantConstants;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 开放应用管理面用例。 */
@Slf4j
@Service
public class OpenAppCaseImpl implements IOpenAppCase {

    private static final String HINT_SCOPE =
            "可用取值：ask:query / ask:stream / feedback:write / stats:read（空格分隔）";

    private static final String HINT_STATUS = "状态只能是 0（启用）或 1（停用）";

    private static final String HINT_TENANT_MISSING =
            "平台视角新建应用必须指定归属租户 tenantId：平台本身不是租户，不能当作归属";

    /** QPS 上限：再高就失去"保护后端"的意义，而单应用打满会把整个进程拖住 */
    private static final int MAX_QPS = 100;

    private static final int MAX_TTL = 2_592_000;

    private static final int DEFAULT_IDLE_TTL = 7200;

    private static final int DEFAULT_ABSOLUTE_TTL = 604800;

    private static final int DEFAULT_QPS = 5;

    /** 变更记录默认与上限条数 */
    private static final int DEFAULT_CHANGES = 50;

    private static final int MAX_CHANGES = 200;

    private final IOpenAppRepository appRepository;

    private final IOpenAppCommandRepository commandRepository;

    private final ISecretHashPort secretHashPort;

    private final IOpenApiTokenService tokenService;

    private final ITenantRepository tenantRepository;

    private final ITenantQuotaPort quotaPort;

    private final IDatasetRepository datasetRepository;

    private final IMetaRepository metaRepository;

    /** 用量统计复用开放平台侧那一份实现。 */
    private final IOpenApiUsageCase usageCase;

    private final TransactionTemplate transactionTemplate;

    public OpenAppCaseImpl(IOpenAppRepository appRepository,
                           IOpenAppCommandRepository commandRepository,
                           ISecretHashPort secretHashPort,
                           IOpenApiTokenService tokenService,
                           ITenantRepository tenantRepository,
                           ITenantQuotaPort quotaPort,
                           IDatasetRepository datasetRepository,
                           IMetaRepository metaRepository,
                           IOpenApiUsageCase usageCase,
                           PlatformTransactionManager transactionManager) {
        this.appRepository = appRepository;
        this.commandRepository = commandRepository;
        this.secretHashPort = secretHashPort;
        this.tokenService = tokenService;
        this.tenantRepository = tenantRepository;
        this.quotaPort = quotaPort;
        this.datasetRepository = datasetRepository;
        this.metaRepository = metaRepository;
        this.usageCase = usageCase;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // 读

    @Override
    public List<OpenAppViewDTO> list(Long actingTenantId) {
        List<OpenAppEntity> rows = commandRepository.list(TenantScope.listScope(actingTenantId));
        // 一次查出租户与数据集，避免每行再查（列表里两个展示字段都要用）
        Map<Long, String> tenantCodes = new LinkedHashMap<>();
        for (TenantEntity tenant : tenantRepository.findAll()) {
            tenantCodes.put(tenant.getTenantId(), tenant.getTenantCode());
        }
        Map<String, DatasetEntity> datasets = new LinkedHashMap<>();
        for (DatasetEntity dataset : datasetRepository.list(null)) {
            datasets.put(dataset.getCode(), dataset);
        }
        return rows.stream()
                .map(row -> toView(row, tenantCodes.get(row.getTenantId()), datasets.get(row.getDatasetCode())))
                .toList();
    }

    @Override
    public OpenAppViewDTO detail(long appId, Long actingTenantId) {
        OpenAppEntity app = require(appId, actingTenantId);
        TenantEntity tenant = tenantRepository.findById(app.getTenantId());
        DatasetEntity dataset = datasetRepository.findByCode(app.getDatasetCode());
        return toView(app, tenant == null ? null : tenant.getTenantCode(), dataset);
    }

    @Override
    public OpenAppQuotaDTO quota(Long actingTenantId) {
        Long acting = TenantConstants.actingAs(actingTenantId);
        if (TenantConstants.PLATFORM_TENANT_ID.equals(acting)) {
            // 平台视角看全部应用，没有"配额"可言。
            long used = commandRepository.list(null).size();
            return OpenAppQuotaDTO.builder().used(used).quota(0).unlimited(true).remaining(-1).build();
        }
        // lockTenant=false：这是展示值，不值得占一把行锁
        QuotaCheckVO check = quotaPort.checkOpenApps(acting, false);
        return OpenAppQuotaDTO.builder()
                .used(check.getUsed())
                .quota(check.isUnlimited() ? 0 : check.getLimit())
                .unlimited(check.isUnlimited())
                .remaining(check.isUnlimited() ? -1 : check.remaining())
                .build();
    }

    // 写

    @Override
    public OpenAppSecretDTO create(Long actingTenantId, OpenAppSaveDTO dto) {
        String name = requireName(dto.getName());
        Long owner = resolveOwner(actingTenantId, dto.getTenantId());
        Validated v = validate(dto, owner);

        OpenAppCredential.Issued issued = OpenAppCredential.issue();
        OpenAppEntity entity = OpenAppEntity.builder()
                .tenantId(owner)
                .name(name)
                .clientId(issued.getClientId())
                .secretHash(secretHashPort.hash(issued.getSecret()))
                .secretPrefix(issued.getSecretPrefix())
                .datasetCode(v.datasetCode)
                .scopes(v.scopes)
                .qps(v.qps)
                .renewMode(v.renewMode)
                .idleTtl(v.idleTtl)
                .absoluteTtl(v.absoluteTtl)
                .uiTitle(v.uiTitle)
                .uiWelcome(v.uiWelcome)
                .uiPlaceholder(v.uiPlaceholder)
                // 空列表与 null 都表示"不限制"：集合直接给 Set.copyOf 会因为有 null 元素抛 NPE
                .visibleColumns(dto.getVisibleColumns() == null
                        ? java.util.Set.of()
                        : dto.getVisibleColumns().stream()
                                .filter(StringUtils::isNotBlank)
                                .map(String::trim)
                                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new)))
                .remark(StringUtils.trimToNull(dto.getRemark()))
                .status(OpenAppEntity.STATUS_ENABLED)
                .build();

        // 配额与插入同一事务，顺序「锁租户行 → 数用量 → 插入」不能换： 两个并发请求同时数到 4/5、同时插入，就变成 6 个
        long appId = transactionTemplate.execute(status -> {
            QuotaCheckVO quota = quotaPort.checkOpenApps(owner, true);
            if (quota.exhausted()) {
                throw new AppException(MetaErrorStageEnumVO.CONFLICT.getCode(),
                        "租户 " + owner + " 的" + quota.hint(),
                        "停用不等于让出名额（停用的也计数）；确需更多请让平台调高该租户的 open_app_quota");
            }
            try {
                return commandRepository.insert(entity);
            } catch (DuplicateKeyException e) {
                // 名字租户内唯一 + client_id 全局唯一，两条索引都在兜并发
                String hint = commandRepository.nameTaken(owner, name, 0L)
                        ? "该租户下已有同名应用，换个名字" : "client_id 冲突，请重试";
                throw new AppException(MetaErrorStageEnumVO.CONFLICT.getCode(),
                        "创建应用失败：应用名或 client_id 已存在", hint);
            }
        });
        if (appId <= 0) {
            throw new AppException(MetaErrorStageEnumVO.INTERNAL.getCode(), "应用创建失败：未取到主键",
                    "重试；持续失败请联系平台");
        }

        audit(appId, owner, "CREATE", null, snapshot(entity), actingTenantId);
        log.info("创建开放应用: id={} tenant={} dataset={} scopes={}", appId, owner,
                v.datasetCode, OpenApiScopeEnumVO.join(v.scopes));
        return OpenAppSecretDTO.builder()
                .id(appId)
                .name(name)
                .clientId(issued.getClientId())
                // 唯一一次明文。
                .clientSecret(issued.getSecret())
                .build();
    }

    @Override
    public OpenAppViewDTO update(long appId, Long actingTenantId, OpenAppSaveDTO dto) {
        OpenAppEntity before = require(appId, actingTenantId);
        String name = requireName(dto.getName());
        Validated v = validate(dto, before.getTenantId());
        // PUT 是整份替换语义，但"没传 scopes" 不能等于"取消全部授权"。
        java.util.Set<String> scopes = dto.getScopes() == null
                ? before.getScopes()
                : v.scopes;

        OpenAppEntity entity = before.toBuilder()
                .name(name)
                .datasetCode(v.datasetCode)
                .scopes(scopes)
                .qps(v.qps)
                .renewMode(v.renewMode)
                .idleTtl(v.idleTtl)
                .absoluteTtl(v.absoluteTtl)
                .uiTitle(v.uiTitle)
                .uiWelcome(v.uiWelcome)
                .uiPlaceholder(v.uiPlaceholder)
                // visibleColumns 也走"null = 保持原值"（与上面 scopes 同理）： 传 [] 才是"取消白名单限制"，漏传不能把已经配好的白名单清掉。
                .visibleColumns(dto.getVisibleColumns() == null
                        ? before.getVisibleColumns()
                        : dto.getVisibleColumns().stream()
                                .filter(StringUtils::isNotBlank)
                                .map(String::trim)
                                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new)))
                .remark(StringUtils.trimToNull(dto.getRemark()))
                .build();

        int rows;
        try {
            rows = commandRepository.update(entity);
        } catch (DuplicateKeyException e) {
            throw new AppException(MetaErrorStageEnumVO.CONFLICT.getCode(),
                    "该租户下已有同名应用：" + name, "换个名字");
        }
        if (rows == 0) {
            throw new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(), "应用不存在或已删除：" + appId);
        }

        // ★ 改域必须清在途令牌。
        boolean datasetChanged = !StringUtils.equals(before.getDatasetCode(), v.datasetCode);
        if (datasetChanged) {
            int revoked = tokenService.revokeAll(appId);
            log.warn("应用绑定域变更，已失效在途令牌: appId={} {} -> {} 张数={}", appId,
                    before.getDatasetCode(), v.datasetCode, revoked);
        }
        audit(appId, before.getTenantId(), "UPDATE", snapshot(before), snapshot(entity), actingTenantId);
        log.info("更新开放应用: id={} tenant={} datasetChanged={}", appId, before.getTenantId(), datasetChanged);
        return detail(appId, actingTenantId);
    }

    @Override
    public OpenAppViewDTO updateStatus(long appId, Long actingTenantId, String status) {
        OpenAppEntity before = require(appId, actingTenantId);
        String target = StringUtils.trimToNull(status);
        if (!OpenAppEntity.STATUS_ENABLED.equals(target) && !OpenAppEntity.STATUS_DISABLED.equals(target)) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "状态不合法：" + status, HINT_STATUS);
        }
        if (target.equals(before.getStatus())) {
            // 幂等：重复点同一个开关不该报错，也不该再清一次令牌
            return detail(appId, actingTenantId);
        }
        if (commandRepository.updateStatus(appId, target) == 0) {
            throw new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(), "应用不存在或已删除：" + appId);
        }
        if (OpenAppEntity.STATUS_DISABLED.equals(target)) {
            // 停用必须立即失效：否则"停用了但令牌还能用"，停用就只是列表上的一个标记
            int revoked = tokenService.revokeAll(appId);
            log.warn("停用应用并失效令牌: appId={} 张数={}", appId, revoked);
        }
        Map<String, Object> after = snapshot(before);
        after.put("status", target);
        audit(appId, before.getTenantId(), "STATUS", snapshot(before), after, actingTenantId);
        return detail(appId, actingTenantId);
    }

    @Override
    public OpenAppSecretDTO resetSecret(long appId, Long actingTenantId) {
        OpenAppEntity before = require(appId, actingTenantId);
        OpenAppCredential.Issued issued = OpenAppCredential.issue();
        // client_id 不变：它是应用的身份，改了等于换一个应用，而对接方配置里写的是旧的
        String secret = OpenAppCredential.SECRET_PREFIX + issued.getSecret()
                .substring(OpenAppCredential.SECRET_PREFIX.length());
        String prefix = OpenAppCredential.prefixOf(secret);

        if (commandRepository.updateSecret(appId, secretHashPort.hash(secret), prefix) == 0) {
            throw new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(), "应用不存在或已删除：" + appId);
        }
        // 旧密钥已不可用，但用旧密钥换出来的令牌还能调用 —— 不清就等于"重置了但没生效"
        int revoked = tokenService.revokeAll(appId);

        // 审计只记前后两个前缀：明文或哈希进审计表 = 密钥泄露，那审计就白做了
        Map<String, Object> beforeSnap = new LinkedHashMap<>();
        beforeSnap.put("secretPrefix", before.getSecretPrefix());
        Map<String, Object> afterSnap = new LinkedHashMap<>();
        afterSnap.put("secretPrefix", prefix);
        audit(appId, before.getTenantId(), "SECRET", beforeSnap, afterSnap, actingTenantId);

        log.warn("重置应用密钥: appId={} tenant={} 新前缀={} 失效令牌={}",
                appId, before.getTenantId(), prefix, revoked);
        return OpenAppSecretDTO.builder()
                .id(appId)
                .name(before.getName())
                .clientId(before.getClientId())
                .clientSecret(secret)
                .build();
    }

    @Override
    public OpenAppViewDTO delete(long appId, Long actingTenantId) {
        OpenAppEntity before = require(appId, actingTenantId);
        if (commandRepository.softDelete(appId) == 0) {
            // 条件写在 SQL 的 WHERE 里（已停用满 7 天），0 行就是前置条件不满足
            throw new AppException(MetaErrorStageEnumVO.CONFLICT.getCode(),
                    "删除前置条件不满足",
                    "应用需先停用并满 7 天才能删除：删除不可逆，历史用量会失去应用名");
        }
        // 删之前先吊销：否则软删之后令牌还在，而鉴权路径会发现"应用已删除"再 401， 那是靠兜底逻辑补救，不是设计
        tokenService.revokeAll(appId);
        audit(appId, before.getTenantId(), "DELETE", snapshot(before), null, actingTenantId);
        log.warn("删除开放应用: id={} tenant={}", appId, before.getTenantId());
        return toView(before, null, datasetRepository.findByCode(before.getDatasetCode()));
    }

    // 自检

    @Override
    public OpenAppSelfTestDTO selfTest(long appId, Long actingTenantId) {
        OpenAppEntity app = require(appId, actingTenantId);
        List<OpenAppSelfTestDTO.Step> steps = new ArrayList<>();

        boolean enabled = OpenAppEntity.STATUS_ENABLED.equals(app.getStatus());
        steps.add(step("应用状态", enabled,
                enabled ? "已启用" : "应用已停用：调用方换令牌会拿到 invalid_client"));

        DatasetEntity dataset = datasetRepository.findByCode(app.getDatasetCode());
        if (dataset == null) {
            steps.add(new OpenAppSelfTestDTO.Step("业务域", "FAIL",
                    "域不存在：" + app.getDatasetCode() + "。调用会返回 DATASET 不存在"));
        } else if (!dataset.usable()) {
            steps.add(new OpenAppSelfTestDTO.Step("业务域", "FAIL",
                    "域已停用：" + app.getDatasetCode() + "。调用会返回数据集不存在，去数据集页启用它"));
        } else {
            steps.add(new OpenAppSelfTestDTO.Step("业务域", "OK",
                    app.getDatasetCode() + "（" + dataset.getName() + "）"));
        }

        if (dataset == null) {
            steps.add(new OpenAppSelfTestDTO.Step("元数据", "SKIP", "域不存在，跳过"));
        } else {
            boolean hasMeta = !metaRepository.load(app.getDatasetCode(), dataset.getTenantId()).isEmpty();
            if (hasMeta) {
                steps.add(new OpenAppSelfTestDTO.Step("元数据", "OK", "已抽取并标注"));
            } else {
                // FAIL 而不是 SKIP：接口能通但答案不可信，是最难发现的一种"看起来正常"
                steps.add(new OpenAppSelfTestDTO.Step("元数据", "FAIL",
                        "这个域还没有表结构：先 introspect 再标注口径。现在接口能通，但答案不可信"));
            }
        }

        boolean canAsk = app.hasScope(OpenApiScopeEnumVO.ASK_QUERY.getCode())
                || app.hasScope(OpenApiScopeEnumVO.ASK_STREAM.getCode());
        steps.add(step("scope", canAsk,
                canAsk ? OpenApiScopeEnumVO.join(app.getScopes())
                        : "至少要有 ask:query 或 ask:stream，否则问不了"));

        steps.add(tokenRoundTrip(app));

        boolean ok = steps.stream().noneMatch(s -> "FAIL".equals(s.getStatus()));
        audit(appId, app.getTenantId(), "SELFTEST", null,
                Map.of("ok", ok), actingTenantId);
        return OpenAppSelfTestDTO.builder().ok(ok).steps(steps).build();
    }

    /** 令牌往返：真的签一张、验一张、撤一张。 */
    private OpenAppSelfTestDTO.Step tokenRoundTrip(OpenAppEntity app) {
        if (!app.usable()) {
            return new OpenAppSelfTestDTO.Step("令牌往返", "SKIP",
                    "应用不可用（停用或已删除），签发必然失败，跳过");
        }
        try {
            var issued = tokenService.issue(app);
            boolean verified = tokenService.verify(issued.getRaw()).isPresent();
            tokenService.revoke(issued.getRaw());
            if (!verified) {
                return new OpenAppSelfTestDTO.Step("令牌往返", "FAIL",
                        "签发成功但校验失败：令牌存储（Redis）读写不一致，检查 Redis 配置");
            }
            return new OpenAppSelfTestDTO.Step("令牌往返", "OK",
                    "签发 → 校验 → 吊销 全部成功（令牌已撤销，不留凭证）");
        } catch (RuntimeException e) {
            // 令牌服务不可用是 503 的语义，但对"自检"这个动作来说它是一个检查项失败
            log.warn("自检令牌往返失败: appId={} err={}", app.getId(), e.getMessage());
            return new OpenAppSelfTestDTO.Step("令牌往返", "FAIL",
                    "令牌服务不可用：" + e.getMessage() + "。检查 Redis（16379）是否在跑");
        }
    }

    // 变更记录

    @Override
    public List<AppChangeVO> changes(long appId, Long actingTenantId, Integer limit) {
        // 先判归属：变更记录里有 operator 与快照，越权读到等于看到别人应用的历史
        require(appId, actingTenantId);
        int max = limit == null || limit <= 0 ? DEFAULT_CHANGES : Math.min(limit, MAX_CHANGES);
        return commandRepository.changes(appId, max);
    }

    @Override
    public OpenApiUsageDTO usage(long appId, Long actingTenantId, String days) {
        // 先判归属：appId 来自 URL，不校验就是"换个数字看别人应用调了多少、花了多少 token"
        require(appId, actingTenantId);
        return usageCase.usage(appId, days);
    }

    // 内部

    /** 取应用并判越权。 */
    private OpenAppEntity require(long appId, Long actingTenantId) {
        OpenAppEntity app = appRepository.findById(appId);
        if (app == null || OpenAppEntity.DEL_YES.equals(app.getDelFlag())) {
            throw new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(), "应用不存在：" + appId);
        }
        if (!TenantConstants.canAct(app.getTenantId(), actingTenantId)) {
            log.warn("越权访问开放应用: id={} owner={} acting={}", appId, app.getTenantId(),
                    TenantConstants.actingAs(actingTenantId));
            // 同一个 404：403 会确认"这个 id 存在"，可以用状态码差异枚举别人的应用
            throw new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(), "应用不存在：" + appId);
        }
        return app;
    }

    /** 新建的归属租户。 */
    private Long resolveOwner(Long actingTenantId, Long bodyTenantId) {
        Long acting = TenantConstants.actingAs(actingTenantId);
        if (TenantConstants.PLATFORM_TENANT_ID.equals(acting)) {
            if (bodyTenantId == null || bodyTenantId <= 0) {
                throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), HINT_TENANT_MISSING,
                        "tenantId 表示这个应用属于谁；先确认租户已在 sys_tenant 中注册");
            }
            return bodyTenantId;
        }
        if (bodyTenantId != null && !acting.equals(bodyTenantId)) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "不能替其他租户新建应用", "请求体里的 tenantId 与生效租户不一致");
        }
        return acting;
    }

    private String requireName(String raw) {
        String name = StringUtils.trimToNull(raw);
        if (name == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "应用名不能为空",
                    "应用名在租户内唯一，用于列表辨认与「重置密钥前输入应用名确认」");
        }
        return name;
    }

    /** 校验并归一配置。 */
    private Validated validate(OpenAppSaveDTO dto, Long owner) {
        String datasetCode = StringUtils.trimToNull(dto.getDatasetCode());
        if (datasetCode == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "必须指定绑定的业务域 datasetCode",
                    "一个应用绑定一个域；要查多个域就建多个应用");
        }
        DatasetEntity dataset = datasetRepository.findByCode(datasetCode);
        if (dataset == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "域不存在：" + datasetCode, "先建数据集，再回来绑定");
        }
        if (!owner.equals(dataset.getTenantId())) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "域 " + datasetCode + " 不属于租户 " + owner,
                    "应用与域必须同租户：跨租户绑定等于让一个租户查另一个租户的数");
        }

        List<String> unknown = OpenApiScopeEnumVO.unknown(dto.getScopes());
        if (!unknown.isEmpty()) {
            // 严格拒绝而不是静默丢弃：拼错的 scope 若被丢掉，应用能建起来但调不了问答， 而现象是"403 缺少 ask:qury"——对接方会去找一个不存在的权限
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "scope 不合法：" + String.join(",", unknown), HINT_SCOPE);
        }

        String renewMode = StringUtils.trimToNull(dto.getRenewMode());
        if (renewMode != null && !OpenAppEntity.RENEW_SLIDING.equals(renewMode)
                && !OpenAppEntity.RENEW_MANUAL.equals(renewMode)) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "renewMode 不合法：" + renewMode, "可用取值：sliding（用着就续）/ manual（到点必换）");
        }

        return Validated.builder()
                .datasetCode(datasetCode)
                .scopes(OpenApiScopeEnumVO.parse(dto.getScopes()))
                .qps(clamp(dto.getQps(), 1, MAX_QPS, DEFAULT_QPS))
                .renewMode(renewMode == null ? OpenAppEntity.RENEW_SLIDING : renewMode)
                .idleTtl(clamp(dto.getIdleTtl(), 60, MAX_TTL, DEFAULT_IDLE_TTL))
                .absoluteTtl(clamp(dto.getAbsoluteTtl(), 60, MAX_TTL, DEFAULT_ABSOLUTE_TTL))
                .uiTitle(StringUtils.trimToNull(dto.getUiTitle()))
                .uiWelcome(StringUtils.trimToNull(dto.getUiWelcome()))
                .uiPlaceholder(StringUtils.trimToNull(dto.getUiPlaceholder()))
                .build();
    }

    private int clamp(Integer value, int min, int max, int fallback) {
        if (value == null) {
            return fallback;
        }
        return Math.max(min, Math.min(max, value));
    }

    /** 记一条变更。 */
    private void audit(long appId, long tenantId, String action,
                       Map<String, Object> before, Map<String, Object> after, Long actingTenantId) {
        try {
            // 序列化在仓储层做：用例不依赖 Jackson（分层约束），传 Map 让 "哪些字段进快照"在调用点一眼可见
            commandRepository.log(appId, tenantId, action, before, after,
                    // 接入登录鉴权之前没有登录态，一律 null。
                    null,
                    TenantConstants.actingAs(actingTenantId));
        } catch (Exception e) {
            log.warn("写应用变更审计失败（不影响本次操作）: appId={} action={} err={}",
                    appId, action, e.getMessage());
        }
    }

    /** 变更快照。 */
    private Map<String, Object> snapshot(OpenAppEntity app) {
        Map<String, Object> snap = new LinkedHashMap<>();
        snap.put("name", app.getName());
        snap.put("clientId", app.getClientId());
        snap.put("secretPrefix", app.getSecretPrefix());
        snap.put("datasetCode", app.getDatasetCode());
        snap.put("scopes", OpenApiScopeEnumVO.join(app.getScopes()));
        snap.put("qps", app.getQps());
        snap.put("renewMode", app.getRenewMode());
        snap.put("idleTtl", app.getIdleTtl());
        snap.put("absoluteTtl", app.getAbsoluteTtl());
        snap.put("status", app.getStatus());
        return snap;
    }

    private OpenAppSelfTestDTO.Step step(String name, boolean ok, String detail) {
        return new OpenAppSelfTestDTO.Step(name, ok ? "OK" : "FAIL", detail);
    }

    private OpenAppViewDTO toView(OpenAppEntity app, String tenantCode, DatasetEntity dataset) {
        return OpenAppViewDTO.builder()
                .id(app.getId())
                .tenantId(app.getTenantId())
                .tenantCode(tenantCode)
                .name(app.getName())
                .clientId(app.getClientId())
                // 只有前缀。
                .secretPrefix(app.getSecretPrefix())
                .datasetCode(app.getDatasetCode())
                .datasetName(dataset == null ? null : dataset.getName())
                .datasetActive(dataset != null && dataset.usable())
                .scopes(OpenApiScopeEnumVO.join(app.getScopes()))
                .unknownScopes(OpenApiScopeEnumVO.unknown(OpenApiScopeEnumVO.join(app.getScopes())))
                .qps(app.getQps())
                .renewMode(app.getRenewMode())
                .idleTtl(app.getIdleTtl())
                .absoluteTtl(app.getAbsoluteTtl())
                .uiTitle(app.effectiveUiTitle(OpenApiConstants.DEFAULT_UI_TITLE))
                .uiWelcome(app.effectiveUiWelcome(OpenApiConstants.DEFAULT_UI_WELCOME))
                .uiPlaceholder(app.effectiveUiPlaceholder(OpenApiConstants.DEFAULT_UI_PLACEHOLDER))
                .status(app.getStatus())
                .lastUsedAt(app.getLastUsedAt())
                .remark(app.getRemark())
                // 回显：不回显的话，运营配完白名单在详情里看不到自己配了什么， 下次要改只能凭记忆重填
                .visibleColumns(app.getVisibleColumns() == null ? java.util.List.of()
                        : new java.util.ArrayList<>(app.getVisibleColumns()))
                .build();
    }

    /** 校验后的归一配置 */
    @lombok.Builder
    private static class Validated {
        private final String datasetCode;
        private final java.util.Set<String> scopes;
        private final int qps;
        private final String renewMode;
        private final int idleTtl;
        private final int absoluteTtl;
        private final String uiTitle;
        private final String uiWelcome;
        private final String uiPlaceholder;
    }
}
