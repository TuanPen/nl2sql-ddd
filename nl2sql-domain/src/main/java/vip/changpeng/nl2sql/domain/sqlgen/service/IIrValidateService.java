package vip.changpeng.nl2sql.domain.sqlgen.service;

import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrValidateResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;

/** IR 校验服务：把模型给出的中间表示修成能安全编译的形态，并报告改了什么。 */
public interface IIrValidateService {

    /** 执行校验与修正。 */
    IrValidateResultVO validate(QueryIRVO raw, SemanticModelAggregate model, String question);
}
