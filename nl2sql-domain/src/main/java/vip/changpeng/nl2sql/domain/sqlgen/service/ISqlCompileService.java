package vip.changpeng.nl2sql.domain.sqlgen.service;

import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.CompiledSqlVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;

/** IR → 参数化 SQL 的确定性编译器。 */
public interface ISqlCompileService {

    /** 编译。 */
    CompiledSqlVO compile(QueryIRVO ir, SemanticModelAggregate model, SqlDialectEnumVO dialect);
}
