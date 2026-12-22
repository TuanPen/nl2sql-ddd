package vip.changpeng.nl2sql.domain.meta.service;

import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaTodoViewVO;

/** 语义层体检：把元数据现状翻成"能点进去处理的待办"。 */
public interface IMetaTodoService {

    MetaTodoViewVO build(SemanticModelAggregate model, boolean indexStale);
}
