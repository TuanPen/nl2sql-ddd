package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanCacheAdminPort;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanCachePort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheHistoryVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheKeyVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheQuestionVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheStatsVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;
import vip.changpeng.nl2sql.infrastructure.dao.IPlanCacheDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.PlanCachePO;
import vip.changpeng.nl2sql.infrastructure.dao.po.PlanCacheStatsPO;

import java.util.List;
import java.util.Optional;

/** 计划缓存的持久化实现：IR 以 jsonb 存进 semantic_plan_cache。 */
@Slf4j
@Repository
public class PlanCacheRepository implements IPlanCachePort, IPlanCacheAdminPort {

    /** 归因最多看几条历史行。 */
    private static final int HISTORY_LIMIT = 20;

    @Resource
    private IPlanCacheDao planCacheDao;

    @Resource
    private ObjectMapper objectMapper;

    @Override
    public Optional<QueryIRVO> find(PlanCacheKeyVO key) {
        if (key == null) {
            return Optional.empty();
        }
        PlanCachePO po;
        try {
            po = planCacheDao.selectByKey(key.cacheKey());
        } catch (RuntimeException e) {
            log.warn("读取计划缓存失败，按未命中处理: {}", e.getMessage());
            return Optional.empty();
        }
        if (po == null || po.getPlanJson() == null) {
            return Optional.empty();
        }

        QueryIRVO plan;
        try {
            plan = objectMapper.readValue(po.getPlanJson(), QueryIRVO.class);
        } catch (Exception e) {
            // 脏数据只能让一条问句退化，不该让整个问答不可用；顺手清掉，否则每次都要反序列化失败一次
            log.warn("计划缓存反序列化失败，已清除该条: key={} 原因={}", key.cacheKey(), e.getMessage());
            deleteQuietly(key.cacheKey());
            return Optional.empty();
        }

        touchQuietly(key.cacheKey());
        return Optional.of(plan);
    }

    @Override
    public void save(PlanCacheKeyVO key, QueryIRVO plan) {
        if (key == null || plan == null) {
            return;
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(plan);
        } catch (Exception e) {
            // 见类注释：序列化失败说明 IR 的 Jackson 形状破了，必须当场暴露
            throw new IllegalStateException("计划序列化失败，缓存无法工作: " + e.getMessage(), e);
        }

        PlanCachePO po = new PlanCachePO();
        po.setCacheKey(key.cacheKey());
        po.setDatasetCode(key.getDatasetCode());
        po.setTenantId(key.getTenantId());
        po.setQuestionNorm(key.getQuestionNorm());
        po.setModelTier(key.getModelTier());
        po.setPlanFormat(key.getPlanFormat());
        po.setSemanticDigest(key.getSemanticDigest());
        po.setPlanJson(json);
        try {
            planCacheDao.upsert(po);
        } catch (RuntimeException e) {
            log.warn("写入计划缓存失败，不影响本次问答: {}", e.getMessage());
        }
    }

    @Override
    public void evict(PlanCacheKeyVO key) {
        if (key == null) {
            return;
        }
        deleteQuietly(key.cacheKey());
    }

    /** 归因用的历史行。 */
    @Override
    public List<PlanCacheHistoryVO> history(PlanCacheKeyVO key) {
        if (key == null) {
            return List.of();
        }
        try {
            return planCacheDao.selectHistoryByQuestion(key.getDatasetCode(), key.getTenantId(),
                            key.getQuestionNorm(), HISTORY_LIMIT).stream()
                    .map(row -> PlanCacheHistoryVO.builder()
                            .modelTier(row.getModelTier())
                            .planFormat(row.getPlanFormat())
                            .semanticDigest(row.getSemanticDigest())
                            .build())
                    .toList();
        } catch (RuntimeException e) {
            log.warn("读取缓存历史失败，本次归因按 NO_ENTRY 处理: {}", e.getMessage());
            return List.of();
        }
    }

    @Override
    public PlanCacheStatsVO stats(String datasetCode, long tenantId, String currentDigest,
                                  int topQuestions) {
        PlanCacheStatsPO po = planCacheDao.selectStats(datasetCode, tenantId, currentDigest);
        // 指纹为空时不算 stale，也不查问句列表：SQL 里 IS DISTINCT FROM NULL 为真， 会把整表都算成"已作废"，报出一个"影响 300 条"的假数字。
        boolean digestKnown = StringUtils.isNotBlank(currentDigest);
        List<PlanCacheQuestionVO> staleQuestions = digestKnown
                ? planCacheDao.selectStaleQuestions(datasetCode, tenantId, currentDigest, topQuestions)
                        .stream()
                        .map(row -> PlanCacheQuestionVO.builder()
                                .question(row.getQuestionNorm())
                                .lastUsedAt(row.getLastUsedAt())
                                .build())
                        .toList()
                : List.of();
        return PlanCacheStatsVO.builder()
                .datasetCode(datasetCode)
                .tenantId(tenantId)
                .semanticDigest(currentDigest)
                .total(valueOrZero(po == null ? null : po.getTotal()))
                .active7d(valueOrZero(po == null ? null : po.getActive7d()))
                .active30d(valueOrZero(po == null ? null : po.getActive30d()))
                .stale(digestKnown && po != null ? valueOrZero(po.getStale()) : 0)
                .staleQuestions(staleQuestions)
                .build();
    }

    /** count(*) 在这张表上永远有值；兜底只是防 selectStats 返回 null 行 */
    private int valueOrZero(Integer value) {
        return value == null ? 0 : value;
    }

    private void touchQuietly(String cacheKey) {
        try {
            planCacheDao.touchHit(cacheKey);
        } catch (RuntimeException e) {
            // 命中计数只服务运营统计，失败不该影响这次问答
            log.debug("更新缓存命中计数失败: {}", e.getMessage());
        }
    }

    private void deleteQuietly(String cacheKey) {
        try {
            planCacheDao.deleteByKey(cacheKey);
        } catch (RuntimeException e) {
            log.warn("清除计划缓存失败: key={} 原因={}", cacheKey, e.getMessage());
        }
    }
}
