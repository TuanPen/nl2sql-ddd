package vip.changpeng.nl2sql.infrastructure.dao;

import org.apache.ibatis.annotations.Param;
import vip.changpeng.nl2sql.infrastructure.dao.po.OpenApiUsagePO;

/** 开放平台用量查询。 */
public interface IOpenApiUsageDao {

    OpenApiUsagePO usage(@Param("appId") long appId, @Param("days") int days);
}
