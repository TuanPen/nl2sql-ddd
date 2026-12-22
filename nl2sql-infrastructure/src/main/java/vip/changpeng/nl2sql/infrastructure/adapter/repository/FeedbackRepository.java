package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.feedback.adapter.repository.IFeedbackRepository;
import vip.changpeng.nl2sql.domain.feedback.model.entity.FeedbackEntity;
import vip.changpeng.nl2sql.domain.feedback.model.valobj.FeedbackVerdictEnumVO;
import vip.changpeng.nl2sql.infrastructure.dao.IFeedbackDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.FeedbackPO;

import java.util.List;

/** 反馈仓储实现。 */
@Repository
public class FeedbackRepository implements IFeedbackRepository {

    @Resource
    private IFeedbackDao feedbackDao;

    @Override
    public void submit(Long queryLogId, Long tenantId, FeedbackVerdictEnumVO verdict, String comment) {
        feedbackDao.upsert(queryLogId, tenantId, verdict.getCode(), StringUtils.trimToNull(comment));
    }

    @Override
    public List<FeedbackEntity> findByQueryLogId(Long queryLogId) {
        return feedbackDao.selectByQueryLogId(queryLogId).stream()
                .map(this::toEntity)
                .toList();
    }

    private FeedbackEntity toEntity(FeedbackPO po) {
        return FeedbackEntity.builder()
                .queryLogId(po.getQueryLogId())
                .verdict(FeedbackVerdictEnumVO.of(po.getVerdict()))
                .comment(po.getComment())
                .createdAt(po.getCreatedAt())
                .build();
    }
}
