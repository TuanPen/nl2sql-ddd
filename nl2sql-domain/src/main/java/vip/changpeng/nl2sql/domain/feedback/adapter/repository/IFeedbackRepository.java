package vip.changpeng.nl2sql.domain.feedback.adapter.repository;

import vip.changpeng.nl2sql.domain.feedback.model.entity.FeedbackEntity;
import vip.changpeng.nl2sql.domain.feedback.model.valobj.FeedbackVerdictEnumVO;

import java.util.List;

/** 反馈仓储。 */
public interface IFeedbackRepository {

    /** 提交一条反馈（幂等）。 */
    void submit(Long queryLogId, Long tenantId, FeedbackVerdictEnumVO verdict, String comment);

    /** 查某条问答的全部反馈。 */
    List<FeedbackEntity> findByQueryLogId(Long queryLogId);
}
