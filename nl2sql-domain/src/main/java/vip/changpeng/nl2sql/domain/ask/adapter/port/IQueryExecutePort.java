package vip.changpeng.nl2sql.domain.ask.adapter.port;

import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryOptionsVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;

import java.util.Map;

/** 查询执行端口：把编译好的 SQL 送到业务库跑一次。 */
public interface IQueryExecutePort {

    /** 执行查询。 */
    QueryResultVO execute(DatasourceEntity datasource, String sql,
                          Map<String, Object> params, QueryOptionsVO options);
}
