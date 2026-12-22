package vip.changpeng.nl2sql.domain.monitor.service;

import vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogVO;

/** 问句日志。 */
public interface IQueryLogService {

    /** 记一条问答日志。 */
    Long record(QueryLogVO log);
}
