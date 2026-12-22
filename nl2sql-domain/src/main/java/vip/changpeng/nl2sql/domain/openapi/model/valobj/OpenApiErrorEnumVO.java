package vip.changpeng.nl2sql.domain.openapi.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 开放平台的错误种类。 */
@Getter
@AllArgsConstructor
public enum OpenApiErrorEnumVO {

    /** 缺少 Authorization、令牌无效/过期、应用已停用 */
    UNAUTHORIZED(401, "UNAUTHORIZED", "未授权"),

    /** 客户端凭证无效（client_id / client_secret 错、应用已删或停用）。 */
    INVALID_CLIENT(401, "INVALID_CLIENT", "客户端凭据无效"),

    /** 所属租户已停用或已过期。 */
    TENANT_DISABLED(403, "TENANT_DISABLED", "租户不可用"),

    /** 令牌有效但缺少所需 scope */
    FORBIDDEN(403, "FORBIDDEN", "权限不足"),

    /** 超过 QPS 配额，带 Retry-After */
    RATE_LIMITED(429, "RATE_LIMITED", "请求过于频繁"),

    /** 令牌服务（Redis）不可用。 */
    UNAVAILABLE(503, "UNAVAILABLE", "服务暂时不可用"),

    /** 端点没标 @RequireScope。 */
    MISCONFIGURED(500, "MISCONFIGURED", "服务端配置错误"),

    /** 入参不合法（如 body 的 datasetCode 与令牌不一致） */
    INVALID_REQUEST(400, "INVALID_REQUEST", "请求参数不合法"),

    /** 资源不存在或不属于本应用（反馈打分挂到别人的日志上） */
    NOT_FOUND(404, "NOT_FOUND", "资源不存在");

    private final int httpStatus;

    private final String stage;

    private final String info;
}
