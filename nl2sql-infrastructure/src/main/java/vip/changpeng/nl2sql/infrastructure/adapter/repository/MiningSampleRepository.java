package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMiningSampleRepository;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MiningSampleVO;
import vip.changpeng.nl2sql.infrastructure.dao.IMiningSampleDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.MiningSamplePO;

import java.util.List;

/** 挖掘样本仓储：query_log → 领域样本。 */
@Component
public class MiningSampleRepository implements IMiningSampleRepository {

    private static final Logger log = LoggerFactory.getLogger(MiningSampleRepository.class);

    /** 默认与最大采样条数 */
    private static final int MAX_LIMIT = 5000;

    /** 窗口上限：90 天 */
    private static final int MAX_DAYS = 90;

    private final IMiningSampleDao miningSampleDao;

    public MiningSampleRepository(IMiningSampleDao miningSampleDao) {
        this.miningSampleDao = miningSampleDao;
    }

    @Override
    public List<MiningSampleVO> recentSamples(String datasetCode, Long tenantId, int days, int limit) {
        if (datasetCode == null || tenantId == null) {
            log.warn("挖掘取数跳过: datasetCode={} tenantId={}", datasetCode, tenantId);
            return List.of();
        }
        int safeDays = Math.max(1, Math.min(days, MAX_DAYS));
        int safeLimit = Math.max(1, Math.min(limit, MAX_LIMIT));
        List<MiningSamplePO> rows =
                miningSampleDao.selectMiningSamples(datasetCode, tenantId, safeDays, safeLimit);
        log.info("挖掘取数: dataset={} tenant={} days={} limit={} rows={}",
                datasetCode, tenantId, safeDays, safeLimit, rows.size());
        return rows.stream().map(this::toVO).toList();
    }

    private MiningSampleVO toVO(MiningSamplePO po) {
        return MiningSampleVO.builder()
                .question(po.getQuestion())
                .sqlText(po.getSqlText())
                .channel(po.getChannel())
                .build();
    }
}
