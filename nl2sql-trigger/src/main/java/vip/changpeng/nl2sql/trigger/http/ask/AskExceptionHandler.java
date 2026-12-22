package vip.changpeng.nl2sql.trigger.http.ask;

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
import vip.changpeng.nl2sql.api.dto.ask.AskFailureDTO;
import vip.changpeng.nl2sql.api.error.AskErrorStageEnumVO;
import vip.changpeng.nl2sql.types.exception.AppException;

/** 问答接口的异常出口：把"进不来"的请求也写成 {@code {error, hint, stage}}。 */
@RestControllerAdvice(basePackages = "vip.changpeng.nl2sql.trigger.http.ask")
public class AskExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(AskExceptionHandler.class);

    private static final String HINT_FIX_REQUEST = "请检查请求体字段后重试";

    /** 问答面与管理面共用的错误码；只有这几个才按问答面的阶段与状态码回 */
    private static final java.util.Set<String> SHARED_CODES =
            java.util.Set.of("INPUT", "DATASET", "CONFIG", "INTERNAL", "NOT_FOUND");

    /** @Valid 未通过：错误文案用字段上的那句话，它已经面向用户 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<AskFailureDTO> onInvalidArgument(MethodArgumentNotValidException e) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String message = fieldError == null ? null : fieldError.getDefaultMessage();
        AskFailureDTO failure = AskFailureDTO.builder()
                .error(message == null ? AskErrorStageEnumVO.INPUT.getDefaultError() : message)
                .hint(HINT_FIX_REQUEST)
                .stage(AskErrorStageEnumVO.INPUT.getCode())
                .build();
        return ResponseEntity.status(AskErrorStageEnumVO.INPUT.getHttpStatus()).body(failure);
    }

    /** 请求体不是合法 JSON，或字段类型对不上 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<AskFailureDTO> onUnreadable(HttpMessageNotReadableException e) {
        log.debug("请求体解析失败: {}", e.getMessage());
        return ResponseEntity.status(AskErrorStageEnumVO.INPUT.getHttpStatus())
                .body(AskFailureDTO.builder()
                        .error("请求体不是合法的 JSON")
                        .hint("请求体需要是 {\"datasetCode\":\"...\",\"question\":\"...\"} 形状")
                        .stage(AskErrorStageEnumVO.INPUT.getCode())
                        .build());
    }

    /** URL 少必填参数（GET /api/ask/stream 的 datasetCode / question） */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<AskFailureDTO> onMissingParam(MissingServletRequestParameterException e) {
        return ResponseEntity.status(AskErrorStageEnumVO.INPUT.getHttpStatus())
                .body(AskFailureDTO.builder()
                        .error("缺少参数 " + e.getParameterName())
                        .hint(HINT_FIX_REQUEST)
                        .stage(AskErrorStageEnumVO.INPUT.getCode())
                        .build());
    }

    /** 参数类型不对（tenantId=abc） */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<AskFailureDTO> onTypeMismatch(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.status(AskErrorStageEnumVO.INPUT.getHttpStatus())
                .body(AskFailureDTO.builder()
                        .error("参数 " + e.getName() + " 的格式不对")
                        .hint(HINT_FIX_REQUEST)
                        .stage(AskErrorStageEnumVO.INPUT.getCode())
                        .build());
    }

    /** 领域异常：hint 原样带出。 */
    @ExceptionHandler(AppException.class)
    public ResponseEntity<AskFailureDTO> onAppException(AppException e) {
        log.warn("问答链路异常: code={}, info={}", e.getCode(), e.getMessage());
        // 问答面有一部分用例复用管理台的 DatasetGuard（/api/meta、/api/history 的归属校验）， 它抛的是 INPUT / DATASET / CONFIG 这些码。
        AskErrorStageEnumVO stage = SHARED_CODES.contains(e.getCode())
                ? AskErrorStageEnumVO.getByCode(e.getCode())
                : AskErrorStageEnumVO.EXEC;
        AskFailureDTO failure = AskFailureDTO.builder()
                .error(e.getMessage() == null ? stage.getDefaultError() : e.getMessage())
                .hint(e.getHint())
                .stage(stage.getCode())
                .build();
        return ResponseEntity.status(stage.getHttpStatus()).body(failure);
    }

    /** 兜底。 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<AskFailureDTO> onOther(Exception e) {
        if (e instanceof ErrorResponse errorResponse) {
            int status = errorResponse.getStatusCode().value();
            AskErrorStageEnumVO stage = status >= 500
                    ? AskErrorStageEnumVO.INTERNAL : AskErrorStageEnumVO.INPUT;
            return ResponseEntity.status(status).body(stage.toFailure(null));
        }
        log.error("问答接口未预期异常", e);
        return ResponseEntity.status(AskErrorStageEnumVO.INTERNAL.getHttpStatus())
                .body(AskErrorStageEnumVO.INTERNAL.toFailure(null));
    }
}
