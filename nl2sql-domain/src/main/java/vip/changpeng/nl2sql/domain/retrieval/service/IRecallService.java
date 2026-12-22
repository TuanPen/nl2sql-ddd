package vip.changpeng.nl2sql.domain.retrieval.service;

import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;

/** 语义层召回：把一句自然语言问句收敛到"要看哪几张表、哪几个指标"。 */
public interface IRecallService {

    /** 召回。 */
    RecallResultVO recall(String question, SemanticModelAggregate model);
}
