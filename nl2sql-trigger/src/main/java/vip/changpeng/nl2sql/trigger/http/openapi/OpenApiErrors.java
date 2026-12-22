package vip.changpeng.nl2sql.trigger.http.openapi;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiFailureDTO;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;

/** 把 OpenApiException 写成对外的错误响应。 */
@Slf4j
public final class OpenApiErrors {

    private OpenApiErrors() {
    }

    public static void write(HttpServletResponse response, ObjectMapper json, OpenApiException e)
            throws java.io.IOException {
        if (e.httpStatus() == 401) {
            // 鉴权失败是常态（令牌过期），不打 warn：每次过期都一条 warn 会把日志淹掉
            log.debug("开放平台鉴权失败: {}", e.getMessage());
        } else {
            log.info("开放平台拒绝请求: {} {} stage={}", e.httpStatus(), e.getMessage(), e.stage());
        }
        write(response, json, e.httpStatus(), e.getMessage(), e.getHint(), e.stage());
    }

    /** 缺 scope 时的专用出口。 */
    public static void writeMissingScope(HttpServletResponse response, ObjectMapper json,
                                         String required) throws java.io.IOException {
        String scope = required == null || required.isBlank()
                ? "（端点未声明）" : required;
        String message = "缺少 scope：" + scope;
        String hint = OpenApiScopeEnumVO.NONE.getCode().equals(required)
                ? "该端点不需要额外权限，此错误说明服务端配置异常，请联系平台"
                : "请到开放平台管理台为当前应用勾选 " + scope + " 后重新换令牌";
        log.info("开放平台缺 scope: required={}", scope);
        write(response, json, 403, message, hint, "FORBIDDEN");
    }

    public static void write(HttpServletResponse response, ObjectMapper json, int status,
                             String error, String hint, String stage) throws java.io.IOException {
        response.setStatus(status);
        // 明确 UTF-8：不写的话部分客户端按 ISO-8859-1 解，中文 hint 变成乱码， 而乱码的错误提示等于没有提示
        response.setContentType("application/json;charset=UTF-8");
        json.writeValue(response.getWriter(), OpenApiFailureDTO.builder()
                .error(error)
                .hint(hint)
                .stage(stage)
                .build());
        response.getWriter().flush();
    }
}
