package vip.changpeng.nl2sql.domain.monitor.service.impl;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.monitor.adapter.repository.IQueryLogRepository;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogVO;
import vip.changpeng.nl2sql.domain.monitor.service.IQueryLogService;

/** 日志写入：截断超长文本，吞掉一切异常。 */
@Service
public class QueryLogServiceImpl implements IQueryLogService {

    private static final Logger log = LoggerFactory.getLogger(QueryLogServiceImpl.class);

    /** 文本列的长度上限（字符数）。 */
    private static final int MAX_TEXT = 500;

    private final IQueryLogRepository queryLogRepository;

    public QueryLogServiceImpl(IQueryLogRepository queryLogRepository) {
        this.queryLogRepository = queryLogRepository;
    }

    @Override
    public Long record(QueryLogVO entry) {
        if (entry == null || StringUtils.isBlank(entry.getDatasetCode())
                || StringUtils.isBlank(entry.getQuestion()) || entry.getOutcome() == null) {
            // 入参不完整是代码缺陷，不是运行时故障：只打日志，不抛
            log.warn("问句日志缺少必要字段，已跳过记录: dataset={}", entry == null ? null : entry.getDatasetCode());
            return null;
        }
        try {
            return queryLogRepository.save(truncate(entry));
        } catch (RuntimeException e) {
            log.warn("写入问句日志失败（不影响本次回答）: {}", e.getMessage());
            return null;
        }
    }

    /** 截断超长文本。 */
    private QueryLogVO truncate(QueryLogVO entry) {
        String question = cut(entry.getQuestion());
        String error = cut(entry.getError());
        if (question.equals(entry.getQuestion()) && StringUtils.equals(error, entry.getError())) {
            return entry;
        }
        return entry.toBuilder().question(question).error(error).build();
    }

    private String cut(String text) {
        if (text == null || text.length() <= MAX_TEXT) {
            return text;
        }
        return text.substring(0, MAX_TEXT) + "…";
    }
}
