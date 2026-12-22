package vip.changpeng.nl2sql.domain.sqlgen.service;

import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlGuardPolicyVO;

/** SQL 安全网关：SQL 进数据库之前最后一道判定。 */
public interface ISqlGuardService {

    /** 通道 A 校验。 */
    String check(String sql, SemanticModelAggregate model, SqlDialectEnumVO dialect, SqlGuardPolicyVO policy);

    /** 通道 B 校验。 */
    String checkFreeform(String sql, SemanticModelAggregate model, SqlDialectEnumVO dialect,
                         SqlGuardPolicyVO policy);
}
