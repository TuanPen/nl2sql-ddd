package vip.changpeng.nl2sql.domain.sqlgen.adapter.port;

import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlAstSummaryVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;

/** SQL 语法解析端口：把一段 SQL 文本解析成结构摘要。 */
public interface ISqlSyntaxPort {

    /** 解析。 */
    SqlAstSummaryVO inspect(String sql, SqlDialectEnumVO dialect);

    /** 去掉尾部多余分号后的文本。 */
    String sanitize(String sql);
}
