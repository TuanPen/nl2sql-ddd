package vip.changpeng.nl2sql.trigger.http.admin;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import vip.changpeng.nl2sql.api.dto.admin.AdminFailureDTO;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.types.exception.AppException;

/** 管理台异常出口：把失败写成 {@code {error, hint, stage}} 加真实状态码。 */
@RestControllerAdvice(basePackages = "vip.changpeng.nl2sql.trigger.http.admin")
public class AdminExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(AdminExceptionHandler.class);

    private static final String HINT_FIX_REQUEST = "请检查请求体字段后重试";

    /** @Valid 未通过：错误文案用字段上的那句话，它已经面向操作者 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<AdminFailureDTO> onInvalidArgument(MethodArgumentNotValidException e) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String message = fieldError == null ? null : fieldError.getDefaultMessage();
        MetaErrorStageEnumVO stage = MetaErrorStageEnumVO.INPUT;
        return ResponseEntity.status(stage.getHttpStatus()).body(AdminFailureDTO.builder()
                .error(message == null ? stage.getDefaultError() : message)
                .hint(HINT_FIX_REQUEST)
                .stage(stage.getCode())
                .build());
    }

    /** 请求体不是合法 JSON，或字段类型对不上 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<AdminFailureDTO> onUnreadable(HttpMessageNotReadableException e) {
        log.debug("请求体解析失败: {}", e.getMessage());
        MetaErrorStageEnumVO stage = MetaErrorStageEnumVO.INPUT;
        return ResponseEntity.status(stage.getHttpStatus()).body(AdminFailureDTO.builder()
                .error("请求体不是合法的 JSON")
                .hint("摘要指标需要 {\"code\":\"...\",\"bizName\":\"...\",\"expr\":\"...\"} 形状")
                .stage(stage.getCode())
                .build());
    }

    /** URL 少了必填参数（datasetCode） */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<AdminFailureDTO> onMissingParam(MissingServletRequestParameterException e) {
        MetaErrorStageEnumVO stage = MetaErrorStageEnumVO.INPUT;
        return ResponseEntity.status(stage.getHttpStatus()).body(AdminFailureDTO.builder()
                .error("缺少参数 " + e.getParameterName())
                .hint("维护指标必须指定数据集：?datasetCode=xxx")
                .stage(stage.getCode())
                .build());
    }

    /** 参数类型不对（X-Acting-Tenant: abc） */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<AdminFailureDTO> onTypeMismatch(MethodArgumentTypeMismatchException e) {
        MetaErrorStageEnumVO stage = MetaErrorStageEnumVO.INPUT;
        return ResponseEntity.status(stage.getHttpStatus()).body(AdminFailureDTO.builder()
                .error("参数 " + e.getName() + " 的格式不对")
                .hint(HINT_FIX_REQUEST)
                .stage(stage.getCode())
                .build());
    }

    /** 领域异常：状态码由异常自己的 code 决定，hint 原样带出。 */
    @ExceptionHandler(AppException.class)
    public ResponseEntity<AdminFailureDTO> onAppException(AppException e) {
        MetaErrorStageEnumVO stage = MetaErrorStageEnumVO.getByCode(e.getCode());
        log.warn("管理台操作失败: stage={} info={}", stage.getCode(), e.getMessage());
        AdminFailureDTO failure = AdminFailureDTO.builder()
                .error(e.getMessage() == null ? stage.getDefaultError() : e.getMessage())
                .hint(e.getHint())
                .stage(stage.getCode())
                .build();
        return ResponseEntity.status(stage.getHttpStatus()).body(failure);
    }

    /** 兜底。 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<AdminFailureDTO> onOther(Exception e) {
        if (e instanceof ErrorResponse errorResponse) {
            int status = errorResponse.getStatusCode().value();
            MetaErrorStageEnumVO stage = status >= 500
                    ? MetaErrorStageEnumVO.INTERNAL : MetaErrorStageEnumVO.INPUT;
            return ResponseEntity.status(status).body(stage.toFailure(null));
        }
        log.error("管理台接口未预期异常", e);
        MetaErrorStageEnumVO stage = MetaErrorStageEnumVO.INTERNAL;
        return ResponseEntity.status(stage.getHttpStatus()).body(stage.toFailure(null));
    }
}
