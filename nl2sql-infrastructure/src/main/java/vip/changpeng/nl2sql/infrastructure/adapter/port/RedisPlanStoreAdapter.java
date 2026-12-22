package vip.changpeng.nl2sql.infrastructure.adapter.port;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanStorePort;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/** 预览计划的 Redis 实现。 */
@Slf4j
@Repository
public class RedisPlanStoreAdapter implements IPlanStorePort {

    private static final String KEY_PREFIX = "ask:plan:";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final StringRedisTemplate redis;

    private final ObjectMapper json;

    public RedisPlanStoreAdapter(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }

    @Override
    public String save(StoredPlan plan) {
        String planId = randomId();
        PlanJson dto = new PlanJson();
        dto.setTenantId(plan.getTenantId());
        dto.setDatasourceId(plan.getDatasourceId());
        dto.setSql(plan.getSql());
        dto.setParams(plan.getParams());
        dto.setSelectColumns(plan.getSelectColumns());
        dto.setDatasetCode(plan.getDatasetCode());
        dto.setIr(plan.getIr());
        dto.setQuestion(plan.getQuestion());
        dto.setCreatedAt(plan.getCreatedAt());
        // 通道要一起存：execute 回放时不重新规划，只能从这里知道"这条 SQL 是模型直写的"
        dto.setChannel(plan.getChannel());
        dto.setLabels(plan.getLabels());
        dto.setDimensions(plan.getDimensions());
        dto.setAssumptions(plan.getAssumptions());
        dto.setConfirmed(plan.getConfirmed());
        dto.setReasoning(plan.getReasoning());
        String payload;
        try {
            payload = json.writeValueAsString(dto);
        } catch (Exception e) {
            // 序列化失败说明计划里有不可序列化的参数类型（代码缺陷）。
            throw new IllegalStateException("计划无法序列化: " + e.getMessage(), e);
        }
        try {
            redis.opsForValue().set(KEY_PREFIX + planId, payload, TTL_SECONDS, TimeUnit.SECONDS);
        } catch (DataAccessException e) {
            throw new IllegalStateException("无法暂存计划：" + e.getMessage(), e);
        }
        return planId;
    }

    @Override
    public Optional<StoredPlan> load(String planId, Long actingTenantId) {
        if (planId == null || planId.isBlank()) {
            return Optional.empty();
        }
        String payload;
        try {
            payload = redis.opsForValue().get(KEY_PREFIX + planId);
        } catch (DataAccessException e) {
            // 存储不可用不放行：这里返回 empty 会让用户看到"计划已过期"， 那是误导（计划还在，是存储挂了）。
            throw new IllegalStateException("计划存储不可用：" + e.getMessage(), e);
        }
        if (payload == null) {
            return Optional.empty();
        }
        PlanJson dto;
        try {
            dto = json.readValue(payload, PlanJson.class);
        } catch (Exception e) {
            log.warn("计划载荷无法解析，按失效处理: {}", e.getMessage());
            return Optional.empty();
        }
        // ★ 归属校验：不校验的话，拿到别人的 planId 就能执行别人的查询。
        boolean superAdmin = actingTenantId != null && actingTenantId == 0L;
        if (!superAdmin && dto.getTenantId() != null && actingTenantId != null
                && !dto.getTenantId().equals(actingTenantId)) {
            log.warn("越权取用 planId: planTenant={} acting={}", dto.getTenantId(), actingTenantId);
            // 与"不存在"同一个回答：403 会确认这个 planId 存在
            return Optional.empty();
        }
        return Optional.of(StoredPlan.builder()
                .tenantId(dto.getTenantId())
                .datasourceId(dto.getDatasourceId())
                .sql(dto.getSql())
                .params(dto.getParams() == null ? java.util.Map.of() : new java.util.LinkedHashMap<>(dto.getParams()))
                .selectColumns(dto.getSelectColumns() == null ? List.of() : new ArrayList<>(dto.getSelectColumns()))
                .datasetCode(dto.getDatasetCode())
                .ir(dto.getIr())
                .question(dto.getQuestion())
                .createdAt(dto.getCreatedAt())
                .channel(dto.getChannel())
                .labels(dto.getLabels())
                .dimensions(dto.getDimensions() == null ? List.of() : new ArrayList<>(dto.getDimensions()))
                .assumptions(dto.getAssumptions() == null ? List.of() : new ArrayList<>(dto.getAssumptions()))
                .confirmed(dto.getConfirmed() == null ? List.of() : new ArrayList<>(dto.getConfirmed()))
                .reasoning(dto.getReasoning())
                .build());
    }

    /** 32 字节随机 → base64url 无填充。 */
    private String randomId() {
        byte[] buf = new byte[32];
        RANDOM.nextBytes(buf);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
    }

    /** 存储形态。 */
    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PlanJson {

        private Long tenantId;
        private Long datasourceId;
        private String sql;
        private java.util.Map<String, Object> params;
        private List<String> selectColumns;
        private String datasetCode;
        /** 编译用的 IR。 */
        private vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO ir;
        private String question;
        private long createdAt;
        /** 产出这份 SQL 的通道码。 */
        private String channel;

        /** 通道 B 的中文表头 / 维度 / 假设 / 取数思路；通道 A 的计划为 null */
        private java.util.Map<String, String> labels;
        private List<String> dimensions;
        private List<String> assumptions;
        private List<String> confirmed;
        private String reasoning;
    }
}
