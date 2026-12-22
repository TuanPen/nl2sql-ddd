package vip.changpeng.nl2sql.trigger.http.openapi;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiFailureDTO;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;

/** 开放平台 业务端点 的异常出口：统一写成 {@code {error, hint, stage}}。 */
@Slf4j
@RestControllerAdvice(basePackages = "vip.changpeng.nl2sql.trigger.http.openapi")
public class OpenApiExceptionHandler {

    @ExceptionHandler(OpenApiException.class)
    public ResponseEntity<OpenApiFailureDTO> onOpenApi(OpenApiException e) {
        if (e.httpStatus() == 401) {
            // 令牌过期是常态，每次一条 warn 会把日志淹掉
            log.debug("开放平台鉴权失败: {}", e.getMessage());
        } else {
            log.info("开放平台拒绝请求: {} {} stage={}", e.httpStatus(), e.getMessage(), e.stage());
        }
        return ResponseEntity.status(e.httpStatus()).body(OpenApiFailureDTO.builder()
                .error(e.getMessage())
                .hint(e.getHint())
                .stage(e.stage())
                .build());
    }

    /** 兜底：参数解析失败、路径不存在等发生在控制器之前，默认会被 Spring 渲染成 ProblemDetail。 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<OpenApiFailureDTO> onOther(Exception e) {
        int status = 500;
        String stage = "UNAVAILABLE";
        String error = "服务暂时不可用";
        String hint = "请稍后重试；持续失败请联系平台（带 X-Request-Id）";
        if (e instanceof ErrorResponse er) {
            status = er.getStatusCode().value();
            if (status < 500) {
                stage = "INVALID_REQUEST";
                error = "请求不合法：" + er.getStatusCode().value();
                hint = "请核对请求路径、方法与参数后重试";
            }
        } else {
            log.error("开放平台接口未预期异常", e);
        }
        return ResponseEntity.status(status).body(OpenApiFailureDTO.builder()
                .error(error)
                .hint(hint)
                .stage(stage)
                .build());
    }
}
