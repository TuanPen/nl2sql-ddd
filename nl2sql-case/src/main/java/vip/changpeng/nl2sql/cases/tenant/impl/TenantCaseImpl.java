package vip.changpeng.nl2sql.cases.tenant.impl;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.admin.TenantSaveDTO;
import vip.changpeng.nl2sql.api.dto.admin.TenantViewDTO;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.tenant.ITenantCase;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort;
import vip.changpeng.nl2sql.domain.identity.adapter.repository.ISysUserRepository;
import vip.changpeng.nl2sql.domain.openapi.adapter.repository.IOpenAppRepository;
import vip.changpeng.nl2sql.domain.tenant.adapter.repository.ITenantCommandRepository;
import vip.changpeng.nl2sql.domain.tenant.adapter.repository.ITenantRepository;
import vip.changpeng.nl2sql.domain.tenant.model.entity.TenantEntity;
import vip.changpeng.nl2sql.domain.tenant.model.valobj.QuotaCheckVO;
import vip.changpeng.nl2sql.domain.tenant.adapter.port.ITenantQuotaPort;
import vip.changpeng.nl2sql.domain.tenant.adapter.port.ITenantQuotaPort.Usage;
import vip.changpeng.nl2sql.domain.tenant.model.valobj.TenantStatusEnumVO;
import vip.changpeng.nl2sql.types.common.TenantConstants;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;

/** 租户管理用例。 */
@Slf4j
@Service
public class TenantCaseImpl implements ITenantCase {

    private static final String HINT_CODE =
            "租户编码用于登录名前缀与归属统计，创建后不可修改；建议用小写字母与数字";

    private static final String HINT_STATUS = "状态只能是 0（正常）或 1（停用）";

    private final ITenantRepository tenantRepository;

    private final ITenantCommandRepository commandRepository;

    private final ITenantQuotaPort quotaPort;

    private final ISessionPort sessionPort;

    private final IOpenAppRepository openAppRepository;

    private final ISysUserRepository userRepository;

    public TenantCaseImpl(ITenantRepository tenantRepository,
                          ITenantCommandRepository commandRepository,
                          ITenantQuotaPort quotaPort,
                          ISessionPort sessionPort,
                          IOpenAppRepository openAppRepository,
                          ISysUserRepository userRepository) {
        this.tenantRepository = tenantRepository;
        this.commandRepository = commandRepository;
        this.quotaPort = quotaPort;
        this.sessionPort = sessionPort;
        this.openAppRepository = openAppRepository;
        this.userRepository = userRepository;
    }

    @Override
    public List<TenantViewDTO> list() {
        return tenantRepository.findAll().stream().map(this::toView).toList();
    }

    @Override
    public TenantViewDTO detail(long tenantId) {
        return toView(require(tenantId));
    }

    @Override
    public TenantViewDTO create(TenantSaveDTO dto) {
        String code = StringUtils.trimToNull(dto.getTenantCode());
        if (code == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "租户编码不能为空", HINT_CODE);
        }
        String name = StringUtils.trimToNull(dto.getTenantName());
        if (name == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "租户名称不能为空",
                    "名称用于界面展示，可以随时改；编码不可改");
        }
        if (tenantRepository.findByCode(code) != null) {
            // 先查一次只为给出更友好的文案；真正的兜底是唯一索引（并发下查重有窗口）
            throw new AppException(MetaErrorStageEnumVO.CONFLICT.getCode(),
                    "租户编码已存在：" + code, "换一个编码");
        }

        TenantEntity entity = TenantEntity.builder()
                .tenantCode(code)
                .tenantName(name)
                .status(statusOf(dto.getStatus(), TenantStatusEnumVO.NORMAL))
                .expireAt(parseExpire(dto.getExpireAt()))
                .maxDatasources(nz(dto.getMaxDatasources(), 3))
                .maxDatasets(nz(dto.getMaxDatasets(), 5))
                // 这里 0 是合法值（= 不许建应用），所以不能用"为空则默认"以外的兜底： 用户显式填 0 必须落 0
                .openAppQuota(dto.getOpenAppQuota() == null ? 5 : dto.getOpenAppQuota())
                .remark(StringUtils.trimToNull(dto.getRemark()))
                .build();

        long tenantId;
        try {
            tenantId = commandRepository.insert(entity);
        } catch (DuplicateKeyException e) {
            throw new AppException(MetaErrorStageEnumVO.CONFLICT.getCode(),
                    "租户编码已存在：" + code, "换一个编码");
        }
        if (tenantId <= 0) {
            throw new AppException(MetaErrorStageEnumVO.INTERNAL.getCode(), "租户创建失败：未取到主键",
                    "重试；持续失败请联系平台");
        }
        log.info("新建租户: id={} code={} name={}", tenantId, code, name);
        return detail(tenantId);
    }

    @Override
    public TenantViewDTO update(long tenantId, TenantSaveDTO dto) {
        TenantEntity existing = require(tenantId);
        if (StringUtils.isNotBlank(dto.getTenantCode())
                && !dto.getTenantCode().trim().equals(existing.getTenantCode())) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "租户编码不可修改",
                    "编码是登录名前缀与归属统计的锚点，改了老数据会查不到；如需换编码请新建租户");
        }
        String name = StringUtils.trimToNull(dto.getTenantName());
        if (name == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(), "租户名称不能为空",
                    "名称用于界面展示");
        }

        TenantEntity updated = TenantEntity.builder()
                .tenantId(tenantId)
                .tenantCode(existing.getTenantCode())
                .tenantName(name)
                .status(statusOf(dto.getStatus(), existing.getStatus()))
                .expireAt(dto.getExpireAt() == null ? existing.getExpireAt() : parseExpire(dto.getExpireAt()))
                .maxDatasources(dto.getMaxDatasources() == null
                        ? existing.getMaxDatasources() : dto.getMaxDatasources())
                .maxDatasets(dto.getMaxDatasets() == null
                        ? existing.getMaxDatasets() : dto.getMaxDatasets())
                .openAppQuota(dto.getOpenAppQuota() == null
                        ? existing.getOpenAppQuota() : dto.getOpenAppQuota())
                .remark(dto.getRemark() == null ? existing.getRemark() : StringUtils.trimToNull(dto.getRemark()))
                .build();

        if (commandRepository.update(updated) == 0) {
            throw new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(), "租户不存在：" + tenantId);
        }
        warnIfQuotaBelowUsage(tenantId, updated);

        // 状态在这次更新里被改成停用，同样要踢会话 —— 否则"跟着别的字段一起改状态"会成为绕过路径
        if (TenantStatusEnumVO.DISABLED.equals(updated.getStatus())
                && !TenantStatusEnumVO.DISABLED.equals(existing.getStatus())) {
            kickUsers(tenantId, "租户配置更新为停用");
        }
        log.info("更新租户: id={} code={} status={}", tenantId, existing.getTenantCode(), updated.getStatus());
        return detail(tenantId);
    }

    @Override
    public TenantViewDTO updateStatus(long tenantId, String status) {
        TenantEntity existing = require(tenantId);
        String raw = StringUtils.trimToNull(status);
        TenantStatusEnumVO target = TenantStatusEnumVO.getByCode(raw);
        if (target == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "状态不合法：" + status, HINT_STATUS);
        }
        if (target == existing.getStatus()) {
            // 幂等：重复点同一个开关不该报错，也不该再踢一次会话
            return detail(tenantId);
        }
        if (commandRepository.updateStatus(tenantId, target.getCode()) == 0) {
            throw new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(), "租户不存在：" + tenantId);
        }
        if (TenantStatusEnumVO.DISABLED.equals(target)) {
            // ★ 停用必须踢会话：只改 status 的话，已登录的人还能继续操作， 而"停用"这个动作看起来生效了
            kickUsers(tenantId, "租户被停用");
        }
        log.warn("租户状态变更: id={} code={} {} -> {}", tenantId, existing.getTenantCode(),
                existing.getStatus(), target.getCode());
        return detail(tenantId);
    }

    // 内部

    /** 踢掉该租户全部用户的会话。 */
    private void kickUsers(long tenantId, String why) {
        try {
            List<Long> userIds = kickTargets(tenantId);
            int removed = 0;
            for (Long userId : userIds) {
                removed += sessionPort.removeAllOf(userId);
            }
            log.warn("{}，已失效会话 {} 个（租户 {}，用户 {} 人）", why, removed, tenantId, userIds.size());
        } catch (RuntimeException e) {
            log.warn("{}，但失效会话失败（用户下次请求时会再次被拦）: tenantId={} err={}",
                    why, tenantId, e.getMessage());
        }
    }

    /** 配额被调低到低于已用时给 warn。 */
    private void warnIfQuotaBelowUsage(long tenantId, TenantEntity updated) {
        Usage usage = quotaPort.usageOf(tenantId);
        warnOne("数据源", updated.getMaxDatasources(), usage.getDatasources());
        warnOne("数据集", updated.getMaxDatasets(), usage.getDatasets());
        int appUsed = usage.getApps();
        if (updated.getOpenAppQuota() != null && updated.getOpenAppQuota() < appUsed) {
            log.warn("租户 {} 的开放应用配额（{}）低于已用（{}），该租户将无法新建应用",
                    tenantId, updated.getOpenAppQuota(), appUsed);
        }
    }

    private void warnOne(String what, Integer limit, int used) {
        // 0 = 不限，不算"低于已用"
        if (limit != null && limit > 0 && limit < used) {
            log.warn("租户配额低于已用：{} 上限={} 已用={}，该租户将无法新建{}",
                    what, limit, used, what);
        }
    }

    /** 停用时要踢的用户。 */
    private List<Long> kickTargets(long tenantId) {
        return userRepository.findUserIdsOfTenant(tenantId);
    }

    private TenantEntity require(long tenantId) {
        TenantEntity tenant = tenantRepository.findById(tenantId);
        if (tenant == null) {
            throw new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(), "租户不存在：" + tenantId);
        }
        return tenant;
    }

    private TenantStatusEnumVO statusOf(String raw, TenantStatusEnumVO fallback) {
        if (StringUtils.isBlank(raw)) {
            return fallback;
        }
        TenantStatusEnumVO status = TenantStatusEnumVO.getByCode(raw.trim());
        if (status == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "状态不合法：" + raw, HINT_STATUS);
        }
        return status;
    }

    /** 解析到期时间。 */
    private LocalDateTime parseExpire(String raw) {
        if (raw == null) {
            return null;
        }
        if (StringUtils.isBlank(raw)) {
            return null;
        }
        try {
            return LocalDateTime.parse(raw.trim());
        } catch (DateTimeParseException e) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "到期时间格式不对：" + raw,
                    "用 ISO-8601 本地时间，如 2027-12-31T23:59:59；留空表示不过期");
        }
    }

    private int nz(Integer value, int fallback) {
        return value == null ? fallback : value;
    }

    /** 实体 → 视图，带上用量。 */
    private TenantViewDTO toView(TenantEntity tenant) {
        LocalDateTime now = LocalDateTime.now();
        Usage usage = quotaPort.usageOf(tenant.getTenantId());
        int dsUsed = usage.getDatasources();
        int dsSetUsed = usage.getDatasets();
        int appUsed = usage.getApps();
        return TenantViewDTO.builder()
                .tenantId(tenant.getTenantId())
                .tenantCode(tenant.getTenantCode())
                .tenantName(tenant.getTenantName())
                .status(tenant.getStatus() == null ? null : tenant.getStatus().getCode())
                .expireAt(tenant.getExpireAt() == null ? null : tenant.getExpireAt().toString())
                .expired(tenant.isExpired(now))
                .available(tenant.isAvailable(now))
                .maxDatasources(tenant.getMaxDatasources() == null ? 0 : tenant.getMaxDatasources())
                .datasourceUsed(dsUsed)
                .maxDatasets(tenant.getMaxDatasets() == null ? 0 : tenant.getMaxDatasets())
                .datasetUsed(dsSetUsed)
                .openAppQuota(tenant.getOpenAppQuota() == null ? 0 : tenant.getOpenAppQuota())
                .appUsed(appUsed)
                .remark(tenant.getRemark())
                .createTime(tenant.getCreateTime() == null ? null : tenant.getCreateTime().toString())
                .build();
    }
}
