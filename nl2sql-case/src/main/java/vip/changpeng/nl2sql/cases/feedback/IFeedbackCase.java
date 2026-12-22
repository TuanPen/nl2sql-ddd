package vip.changpeng.nl2sql.cases.feedback;

import vip.changpeng.nl2sql.api.dto.admin.FeedbackSubmitDTO;
import vip.changpeng.nl2sql.api.dto.admin.FeedbackViewDTO;
import vip.changpeng.nl2sql.api.dto.admin.TriagePatchDTO;
import vip.changpeng.nl2sql.api.dto.admin.TriageQueueItemDTO;

import java.util.List;

/** 反馈闭环用例：用户打分、回显、问题队列、处理流转。 */
public interface IFeedbackCase {

    /** 提交一条判断（幂等：同一日志同一判断重复提交不新增行）。 */
    FeedbackViewDTO submit(Long actingTenantId, FeedbackSubmitDTO dto);

    /** 开放平台提交反馈： 日志必须属于当前应用 。 */
    FeedbackViewDTO submitForApp(Long appId, FeedbackSubmitDTO dto);

    /** 查某条问答的全部判断。 */
    List<FeedbackViewDTO> listByQueryLog(Long queryLogId, Long actingTenantId);

    /** 待处置的问答列表，两个视角共用同一条处置状态机。 */
    List<TriageQueueItemDTO> queue(String datasetCode, Long actingTenantId, String view,
                                   String triageStatus, Integer limit);

    /** 流转处理状态（乐观锁：期间被人改过则 409）。 */
    TriageQueueItemDTO triage(Long queryLogId, Long actingTenantId, TriagePatchDTO dto);
}
