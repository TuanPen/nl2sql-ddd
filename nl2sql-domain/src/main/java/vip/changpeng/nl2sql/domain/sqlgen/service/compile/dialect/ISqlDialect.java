package vip.changpeng.nl2sql.domain.sqlgen.service.compile.dialect;

import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeGrainEnumVO;

import java.util.Map;

/** 数据库方言策略。 */
public interface ISqlDialect {

    /** 方言标识 */
    SqlDialectEnumVO dialect();

    /** 时间粒度表达式。 */
    String timeExpr(TimeGrainEnumVO grain, String field);

    /** 标识符引号：PG 用双引号，MySQL 用反引号 */
    String quote(String identifier);

    /** 行数上限子句；limit 由编译器按上下文算出，不接受 null */
    String limitClause(int limit);

    /** 面向模型的产品名，写进通道 B 的 prompt（模型据此选函数） */
    String displayName();

    /** 本方言上 不存在 的函数 → 替代写法（键大写，值会被原样回灌给模型）。 */
    Map<String, String> unsupportedFunctions();

    /** 连接建立时执行的会话级兜底 SQL。 */
    String sessionInitSql(long timeoutSeconds);
}
