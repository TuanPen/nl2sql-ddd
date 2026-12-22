package vip.changpeng.nl2sql.trigger.http.admin;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.admin.AdminConstants;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.api.response.AjaxResult;
import vip.changpeng.nl2sql.domain.datasource.adapter.port.IDataSourcePoolPort;
import vip.changpeng.nl2sql.types.exception.AppException;

import javax.sql.DataSource;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 平台看板（/api/admin/platform-stats/）。 */
@RestController
@RequestMapping("/api/admin/platform-stats")
public class PlatformStatsController {

    private final DataSource dataSource;

    /** 池水位走端口：连接池实现住在 infrastructure，trigger 不能反过来依赖它 */
    private final IDataSourcePoolPort poolPort;

    public PlatformStatsController(DataSource dataSource, IDataSourcePoolPort poolPort) {
        this.dataSource = dataSource;
        this.poolPort = poolPort;
    }

    /** 业务总览。 */
    @RequirePerm("nl2sql:platform:view")
    @GetMapping("/overview")
    public AjaxResult<Map<String, Object>> overview(
            @RequestParam(value = "days", required = false, defaultValue = "7") String days,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long tenantId = AdminActor.actingTenant(requestedTenant);
        int parsed = parseDays(days);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("days", parsed);
        result.put("datasets", queryLong(
                "SELECT count(*) FROM dataset WHERE status = 'active'"
                        + tenantFilter("tenant_id = ?", tenantId), tenantId));
        result.put("datasources", queryLong(
                "SELECT count(*) FROM datasource WHERE status = 'active'"
                        + tenantFilter("tenant_id = ?", tenantId), tenantId));
        result.put("queries", queryLong(
                "SELECT count(*) FROM query_log WHERE created_at >= CURRENT_DATE - (? || ' days')::interval"
                        + tenantFilter("tenant_id = ?", tenantId), days, tenantId));
        result.put("openApps", queryLong(
                "SELECT count(*) FROM open_app WHERE del_flag = '0'"
                        + tenantFilter("tenant_id = ?", tenantId), tenantId));
        // 准确度指标：只有"执行成功且有数据"才算交付
        result.put("answeredRate", queryRate(tenantId, parsed));
        // 租户规模：看板第一张卡片要的是"总共多少 / 启停各多少 / 有没有过期的"。
        result.put("tenants", tenantStats(tenantId));
        // 用量面板：前端读的是 d.usage.{queries,errors,errorRate,avgMs,cacheHitRate}， 而后端原本只平铺了 queries。
        result.put("usage", usageStats(tenantId, parsed));
        // 每日柱状图：前端遍历 d.series（每项含 date / queries / errors）
        result.put("series", dailySeries(tenantId, parsed));
        // 按租户用量：页面「按租户」表直接绑 d.byTenant。
        result.put("byTenant", tenantUsage(tenantId, parsed));
        result.put("generatedAt", java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        return AjaxResult.success(result);
    }

    /** 按租户拆分的用量明细（含 0 行租户）。 */
    private List<Map<String, Object>> tenantUsage(Long tenantId, int days) {
        boolean scoped = tenantId != null && tenantId != 0L;
        String sql = "SELECT t.tenant_id, t.tenant_code, t.tenant_name, t.status,"
                + " count(q.id) AS queries,"
                + " count(q.id) FILTER (WHERE q.outcome <> 'OK') AS errors,"
                + " count(q.id) FILTER (WHERE q.cache_hit) AS hits,"
                + " coalesce(round(avg(q.elapsed_ms)), 0) AS avg_ms,"
                + " max(q.created_at) AS last_at"
                + " FROM sys_tenant t"
                + " LEFT JOIN query_log q ON q.tenant_id = t.tenant_id"
                + "   AND q.created_at >= CURRENT_DATE - (? || ' days')::interval"
                + (scoped ? " WHERE t.tenant_id = ?" : "")
                + " GROUP BY t.tenant_id, t.tenant_code, t.tenant_name, t.status"
                + " ORDER BY t.tenant_id";
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        try (java.sql.Connection c = dataSource.getConnection();
             java.sql.PreparedStatement ps = c.prepareStatement(sql)) {
            int idx = 1;
            ps.setObject(idx++, days);
            if (scoped) {
                ps.setObject(idx, tenantId);
            }
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                java.time.format.DateTimeFormatter fmt =
                        java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm");
                while (rs.next()) {
                    long queries = rs.getLong("queries");
                    long errors = rs.getLong("errors");
                    long hits = rs.getLong("hits");
                    java.sql.Timestamp lastAt = rs.getTimestamp("last_at");
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("tenantId", rs.getLong("tenant_id"));
                    row.put("code", rs.getString("tenant_code"));
                    row.put("name", rs.getString("tenant_name"));
                    row.put("status", rs.getString("status"));
                    row.put("queries", queries);
                    row.put("errors", errors);
                    row.put("errorRate", queries == 0 ? 0.0
                            : Math.round(errors * 1000.0 / queries) / 10.0);
                    row.put("avgMs", rs.getLong("avg_ms"));
                    row.put("cacheHitRate", queries == 0 ? 0.0
                            : Math.round(hits * 1000.0 / queries) / 10.0);
                    row.put("lastAt", lastAt == null ? null : lastAt.toLocalDateTime().format(fmt));
                    out.add(row);
                }
            }
        } catch (java.sql.SQLException e) {
            // 明细取不到就给空数组：前端表格会显示空态，卡片数字仍然可用
            return List.of();
        }
        return out;
    }

    /** 每日问答量（柱状图数据）。 */
    private List<Map<String, Object>> dailySeries(Long tenantId, int days) {
        String sql = "SELECT created_at::date AS d, count(*) AS queries,"
                + " count(*) FILTER (WHERE outcome <> 'OK') AS errors"
                + " FROM query_log"
                + " WHERE created_at >= CURRENT_DATE - (? || ' days')::interval"
                + tenantFilter("tenant_id = ?", tenantId)
                + " GROUP BY 1 ORDER BY 1";
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        try (java.sql.Connection c = dataSource.getConnection();
             java.sql.PreparedStatement ps = c.prepareStatement(sql)) {
            int idx = 1;
            ps.setObject(idx++, days);
            if (tenantId != null && tenantId != 0L) {
                ps.setObject(idx, tenantId);
            }
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("date", rs.getDate("d").toString());
                    row.put("queries", rs.getLong("queries"));
                    row.put("errors", rs.getLong("errors"));
                    out.add(row);
                }
            }
        } catch (java.sql.SQLException e) {
            // 看板是"看"的：一块数据取不到就返回空数组，不让整页变错误页
            return List.of();
        }
        return out;
    }

    /** 用量面板：总量、答错量、答错率、平均耗时、缓存命中率。 */
    private Map<String, Object> usageStats(Long tenantId, int days) {
        String window = " WHERE created_at >= CURRENT_DATE - (? || ' days')::interval";
        String scope = tenantFilter("tenant_id = ?", tenantId);
        long total = queryLong("SELECT count(*) FROM query_log" + window + scope, days, tenantId);
        long errors = queryLong("SELECT count(*) FROM query_log" + window
                + " AND outcome <> 'OK'" + scope, days, tenantId);
        long hits = queryLong("SELECT count(*) FROM query_log" + window
                + " AND cache_hit = TRUE" + scope, days, tenantId);
        long avgMs = queryLong("SELECT coalesce(round(avg(elapsed_ms)), 0) FROM query_log"
                + window + scope, days, tenantId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("queries", total);
        out.put("errors", errors);
        out.put("errorRate", total == 0 ? 0.0 : Math.round(errors * 1000.0 / total) / 10.0);
        out.put("avgMs", avgMs);
        out.put("cacheHitRate", total == 0 ? 0.0 : Math.round(hits * 1000.0 / total) / 10.0);
        return out;
    }

    /** 租户规模统计。 */
    private Map<String, Object> tenantStats(Long tenantId) {
        String scope = tenantFilter("tenant_id = ?", tenantId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", queryLong("SELECT count(*) FROM sys_tenant WHERE 1 = 1" + scope, tenantId));
        out.put("active", queryLong("SELECT count(*) FROM sys_tenant WHERE status = '0'"
                + " AND (expire_at IS NULL OR expire_at > now())" + scope, tenantId));
        out.put("suspended", queryLong("SELECT count(*) FROM sys_tenant WHERE status <> '0'"
                + scope, tenantId));
        out.put("expired", queryLong("SELECT count(*) FROM sys_tenant"
                + " WHERE expire_at IS NOT NULL AND expire_at <= now()" + scope, tenantId));
        return out;
    }

    /** 连接池水位（按数据集分组，前端「连接池占用」面板直接消费）。 */
    @RequirePerm("nl2sql:platform:view")
    @GetMapping("/pools")
    public AjaxResult<Map<String, Object>> pools(
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        AdminActor.requireSuperAdmin("连接池状态");
        Long tenantId = AdminActor.actingTenant(requestedTenant);
        Map<Long, IDataSourcePoolPort.PoolSnapshot> byDatasource = new LinkedHashMap<>();
        for (IDataSourcePoolPort.PoolSnapshot snapshot : poolPort.snapshot()) {
            if (snapshot.getDatasourceId() != null) {
                byDatasource.put(snapshot.getDatasourceId(), snapshot);
            }
        }
        List<Map<String, Object>> rows = datasetPoolRows(byDatasource, tenantId);
        long active = 0;
        long idle = 0;
        long total = 0;
        long sumMax = 0;
        long waiting = 0;
        long pooled = 0;
        for (Map<String, Object> row : rows) {
            int rowActive = (Integer) row.get("active");
            int rowIdle = (Integer) row.get("idle");
            int rowTotal = (Integer) row.get("total");
            int rowMax = (Integer) row.get("max");
            active += rowActive;
            idle += rowIdle;
            total += rowTotal;
            sumMax += rowMax;
            waiting += (Integer) row.get("waiting");
            if (rowMax > 0) {
                pooled++;
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("available", true);
        result.put("pools", rows);
        result.put("datasets", rows.size());
        result.put("pooled", pooled);
        // 本工程没有"全局池个数上限"这个配置（老工程是 nl2sql.max-pools）； 分母取已登记数据集数 —— 每个数据集至多挂一个数据源池，这是能如实成立的上界
        result.put("maxPools", rows.size());
        result.put("active", active);
        result.put("idle", idle);
        result.put("total", total);
        result.put("sumMax", sumMax);
        result.put("waiting", waiting);
        result.put("usage", sumMax == 0 ? 0.0 : Math.round(total * 1000.0 / sumMax) / 10.0);
        result.put("generatedAt", java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        return AjaxResult.success(result);
    }

    /** 每个数据集一行：租户归属 + 它所用数据源的池水位。 */
    private List<Map<String, Object>> datasetPoolRows(
            Map<Long, IDataSourcePoolPort.PoolSnapshot> byDatasource, Long tenantId) {
        boolean scoped = tenantId != null && tenantId != 0L;
        String sql = "SELECT d.code, d.tenant_id, d.datasource_id, t.tenant_name"
                + " FROM dataset d LEFT JOIN sys_tenant t ON t.tenant_id = d.tenant_id"
                + " WHERE d.status = 'active'" + (scoped ? " AND d.tenant_id = ?" : "")
                + " ORDER BY d.tenant_id, d.code";
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        try (java.sql.Connection c = dataSource.getConnection();
             java.sql.PreparedStatement ps = c.prepareStatement(sql)) {
            if (scoped) {
                ps.setObject(1, tenantId);
            }
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long datasourceId = rs.getLong("datasource_id");
                    IDataSourcePoolPort.PoolSnapshot pool = rs.wasNull() ? null : byDatasource.get(datasourceId);
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("dataset", rs.getString("code"));
                    row.put("tenantId", rs.getLong("tenant_id"));
                    row.put("tenantName", rs.getString("tenant_name"));
                    row.put("datasourceId", datasourceId);
                    row.put("active", pool == null ? 0 : pool.getActive());
                    row.put("idle", pool == null ? 0 : pool.getIdle());
                    row.put("total", pool == null ? 0 : pool.getTotal());
                    row.put("max", pool == null ? 0 : pool.getMax());
                    row.put("waiting", pool == null ? 0 : pool.getWaiting());
                    out.add(row);
                }
            }
        } catch (java.sql.SQLException e) {
            // 读不到就返回空列表：看板显示"没有登记数据集"，而不是整页 500
            return List.of();
        }
        return out;
    }

    /** 开放平台用量。 */
    @RequirePerm("nl2sql:platform:view")
    @GetMapping("/openapi")
    public AjaxResult<Map<String, Object>> openapi(
            @RequestParam(value = "days", required = false, defaultValue = "7") String days,
            @RequestHeader(value = AdminConstants.HEADER_ACTING_TENANT, required = false) Long requestedTenant) {
        Long tenantId = AdminActor.actingTenant(requestedTenant);
        int parsed = parseDays(days);
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            long apps = queryLong("SELECT count(*) FROM open_app WHERE del_flag = '0'"
                    + tenantFilter("tenant_id = ?", tenantId), tenantId);
            long active = queryLong("SELECT count(*) FROM open_app WHERE del_flag = '0' AND status = '0'"
                    + tenantFilter("tenant_id = ?", tenantId), tenantId);
            long disabled = apps - active;
            // 总调用量：query_log 里带 app_id 的行
            long totalCalls = queryLong(
                    "SELECT count(*) FROM query_log WHERE app_id IS NOT NULL"
                            + " AND created_at >= CURRENT_DATE - (? || ' days')::interval"
                            + tenantFilter("tenant_id = ?", tenantId), days, tenantId);
            result.put("apps", apps);
            result.put("active", active);
            result.put("disabled", disabled);
            result.put("stale", 0L);
            result.put("totalCalls", totalCalls);
            result.put("share", 0.0);
            result.put("top", List.of());
        } catch (RuntimeException e) {
            result.put("apps", 0L);
            result.put("active", 0L);
            result.put("disabled", 0L);
            result.put("stale", 0L);
            result.put("totalCalls", 0L);
            result.put("share", 0.0);
            result.put("top", List.of());
        }
        return AjaxResult.success(result);
    }

    // 内部

    /** 租户过滤片段。 */
    private String tenantFilter(String clause, Long tenantId) {
        if (tenantId == null || tenantId == 0L) {
            return "";
        }
        return " AND " + clause;
    }

    /** 执行计数 SQL。 */
    private long queryLong(String sql, Object... params) {
        Object[] effective = params;
        // 最后一个参数若不是 0 才需要绑定（过滤片段才存在）
        if (params.length > 0) {
            Object last = params[params.length - 1];
            if (last instanceof Long l && l == 0L) {
                effective = java.util.Arrays.copyOf(params, params.length - 1);
            }
        }
        try (java.sql.Connection c = dataSource.getConnection();
             java.sql.PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < effective.length; i++) {
                ps.setObject(i + 1, effective[i]);
            }
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (java.sql.SQLException e) {
            // 观测接口出错不该 500：看板是"看"的，不是"办事"的
            return 0L;
        }
    }

    /** 交付率：OK / 总数。 */
    private double queryRate(Long tenantId, int days) {
        long total = queryLong(
                "SELECT count(*) FROM query_log WHERE created_at >= CURRENT_DATE - (? || ' days')::interval"
                        + tenantFilter("tenant_id = ?", tenantId), days, tenantId);
        if (total == 0) {
            return 0.0;
        }
        long ok = queryLong(
                "SELECT count(*) FROM query_log WHERE outcome = 'OK'"
                        + " AND created_at >= CURRENT_DATE - (? || ' days')::interval"
                        + tenantFilter("tenant_id = ?", tenantId), days, tenantId);
        return Math.round(ok * 1000.0 / total) / 1000.0;
    }


    private int parseDays(String days) {
        try {
            return Math.max(1, Math.min(Integer.parseInt(days), 365));
        } catch (NumberFormatException e) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "days 必须是整数：" + days, "例如 ?days=7");
        }
    }
}
