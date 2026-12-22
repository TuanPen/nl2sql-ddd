package vip.changpeng.nl2sql.domain.openapi;

import lombok.Getter;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiErrorEnumVO;

/** 开放平台的拒绝理由： error + hint + stage 三段，与内部 ApiError 同形。 */
@Getter
public class OpenApiException extends RuntimeException {

    private final OpenApiErrorEnumVO error;

    private final String hint;

    public OpenApiException(OpenApiErrorEnumVO error, String message, String hint) {
        super(message);
        this.error = error;
        this.hint = hint;
    }

    public static OpenApiException unauthorized(String message, String hint) {
        return new OpenApiException(OpenApiErrorEnumVO.UNAUTHORIZED, message, hint);
    }

    /** 客户端凭证无效。 */
    public static OpenApiException invalidClient(String message, String hint) {
        return new OpenApiException(OpenApiErrorEnumVO.INVALID_CLIENT, message, hint);
    }

    /** 租户停用或到期。 */
    public static OpenApiException tenantDisabled(String message, String hint) {
        return new OpenApiException(OpenApiErrorEnumVO.TENANT_DISABLED, message, hint);
    }

    public static OpenApiException forbidden(String message, String hint) {
        return new OpenApiException(OpenApiErrorEnumVO.FORBIDDEN, message, hint);
    }

    public static OpenApiException invalidRequest(String message, String hint) {
        return new OpenApiException(OpenApiErrorEnumVO.INVALID_REQUEST, message, hint);
    }

    /** 资源不存在或不属于当前应用。 */
    public static OpenApiException notFound(String message, String hint) {
        return new OpenApiException(OpenApiErrorEnumVO.NOT_FOUND, message, hint);
    }

    /** 令牌服务（Redis）不可用。 */
    public static OpenApiException unavailable(String message, String hint) {
        return new OpenApiException(OpenApiErrorEnumVO.UNAVAILABLE, message, hint);
    }

    /** 端点没标 @RequireScope：平台侧缺陷，调用方无法自行解决 */
    public static OpenApiException misconfigured(String message, String hint) {
        return new OpenApiException(OpenApiErrorEnumVO.MISCONFIGURED, message, hint);
    }

    public int httpStatus() {
        return error.getHttpStatus();
    }

    public String stage() {
        return error.getStage();
    }
}
