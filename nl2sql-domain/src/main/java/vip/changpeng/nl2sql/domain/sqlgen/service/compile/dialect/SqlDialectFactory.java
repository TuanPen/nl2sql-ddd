package vip.changpeng.nl2sql.domain.sqlgen.service.compile.dialect;

import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.types.enums.ResponseCode;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.EnumMap;
import java.util.Map;

/** 方言工厂。 */
@Service
public class SqlDialectFactory {

    private final Map<SqlDialectEnumVO, ISqlDialect> dialects = new EnumMap<>(SqlDialectEnumVO.class);

    public SqlDialectFactory() {
        register(new PostgresDialect());
        register(new MySqlDialect());
    }

    private void register(ISqlDialect dialect) {
        dialects.put(dialect.dialect(), dialect);
    }

    /** 取方言实现。 */
    public ISqlDialect of(SqlDialectEnumVO dialect) {
        ISqlDialect impl = dialects.get(dialect == null ? SqlDialectEnumVO.PG : dialect);
        if (impl == null) {
            throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(),
                    "方言实现未注册: " + dialect,
                    "可用方言: " + SqlDialectEnumVO.allCodes());
        }
        return impl;
    }

    /** 按编码取方言；编码不认识直接失败。 */
    public ISqlDialect ofCode(String code) {
        SqlDialectEnumVO dialect = SqlDialectEnumVO.getByCode(code);
        if (dialect == null) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "不支持的数据库方言: " + code,
                    "可用方言: " + SqlDialectEnumVO.allCodes());
        }
        return of(dialect);
    }
}
