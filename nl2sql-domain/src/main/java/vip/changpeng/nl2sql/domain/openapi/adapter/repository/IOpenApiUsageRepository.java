package vip.changpeng.nl2sql.domain.openapi.adapter.repository;

import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiUsageVO;

/** 开放平台用量读端口。 */
public interface IOpenApiUsageRepository {

    OpenApiUsageVO usage(long appId, int days);
}
