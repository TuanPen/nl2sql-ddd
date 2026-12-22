package vip.changpeng.nl2sql.domain.meta.adapter.repository;

import vip.changpeng.nl2sql.domain.meta.model.valobj.MiningSampleVO;

import java.util.List;

/** 指标挖掘的样本来源。 */
public interface IMiningSampleRepository {

    /** 取最近 window 天内可挖掘的样本。 */
    List<MiningSampleVO> recentSamples(String datasetCode, Long tenantId, int days, int limit);
}
