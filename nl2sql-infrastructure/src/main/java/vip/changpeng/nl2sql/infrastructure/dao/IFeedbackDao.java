package vip.changpeng.nl2sql.infrastructure.dao;

import org.apache.ibatis.annotations.Param;
import vip.changpeng.nl2sql.infrastructure.dao.po.FeedbackPO;

import java.util.List;

/** query_feedback 数据访问接口。 */
public interface IFeedbackDao {

    /** 幂等写入：同一 (query_log_id, verdict) 只留一行，重复提交原地更新。 */
    int upsert(@Param("queryLogId") Long queryLogId,
               @Param("tenantId") Long tenantId,
               @Param("verdict") String verdict,
               @Param("comment") String comment);

    List<FeedbackPO> selectByQueryLogId(@Param("queryLogId") Long queryLogId);
}
