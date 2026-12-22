package vip.changpeng.nl2sql.infrastructure.dao;

import org.apache.ibatis.annotations.Param;
import vip.changpeng.nl2sql.infrastructure.dao.po.MiningSamplePO;

import java.util.List;

/** 指标挖掘的样本访问。 */
public interface IMiningSampleDao {

    /** ir / freeform 两种取值（不会返回 NULL） */
    List<MiningSamplePO> selectMiningSamples(@Param("datasetCode") String datasetCode,
                                             @Param("tenantId") Long tenantId,
                                             @Param("days") int days,
                                             @Param("limit") int limit);
}
