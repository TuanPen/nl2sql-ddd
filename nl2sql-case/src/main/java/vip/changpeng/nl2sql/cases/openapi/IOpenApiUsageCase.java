package vip.changpeng.nl2sql.cases.openapi;

import vip.changpeng.nl2sql.api.dto.openapi.OpenApiUsageDTO;

/** 开放平台用量用例。 */
public interface IOpenApiUsageCase {

    OpenApiUsageDTO usage(long appId, String rawDays);
}
