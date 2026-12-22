package vip.changpeng.nl2sql.trigger.http.openapi;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import vip.changpeng.nl2sql.api.dto.ask.AskFailureDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskRequestDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResponseDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResultDTO;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiAskRequestDTO;
import vip.changpeng.nl2sql.api.error.AskErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.ask.IAskCase;
import vip.changpeng.nl2sql.cases.openapi.IOpenApiAskCase;
import vip.changpeng.nl2sql.domain.openapi.OpenApiContext;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiErrorEnumVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiPrincipalVO;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiScopeEnumVO;
import vip.changpeng.nl2sql.trigger.http.ask.AskStreamProperties;
import vip.changpeng.nl2sql.trigger.http.ask.sse.AskSseWriter;

import java.util.List;
import java.util.concurrent.ThreadPoolExecutor;

/** 开放平台的问答两个入口。 */
@RestController
@RequestMapping("/openapi/v1")
public class OpenApiAskController {

    private static final Logger log = LoggerFactory.getLogger(OpenApiAskController.class);

    private final IAskCase askCase;

    private final IOpenApiAskCase openApiAsk;

    private final ThreadPoolExecutor executor;

    private final ObjectMapper objectMapper;

    private final AskStreamProperties properties;

    public OpenApiAskController(IAskCase askCase, IOpenApiAskCase openApiAsk,
                                ThreadPoolExecutor executor, ObjectMapper objectMapper,
                                AskStreamProperties properties) {
        this.askCase = askCase;
        this.openApiAsk = openApiAsk;
        this.executor = executor;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    /** 同步问答。 */
    @RequireScope(OpenApiScopeEnumVO.ASK_QUERY)
    @PostMapping("/ask")
    public ResponseEntity<AskResponseDTO> ask(
            @RequestBody(required = false) OpenApiAskRequestDTO dto) {
        AskRequestDTO request = openApiAsk.prepare(dto, OpenApiContext.get(), false);
        AskResultDTO result = askCase.ask(request);
        if (result.failed()) {
            // 交给 OpenApiExceptionHandler 写三段式，与其它业务端点同一出口
            throw toOpenApiFailure(result.getFailure());
        }
        return ResponseEntity.ok(openApiAsk.sanitize(result.getData(),
                OpenApiContext.get() == null ? null : OpenApiContext.get().getVisibleColumns()));
    }

    /** 流式问答。 */
    @RequireScope(OpenApiScopeEnumVO.ASK_STREAM)
    @GetMapping(value = "/ask/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(
            @RequestParam(value = "question", required = false) String question,
            @RequestParam(value = "datasetCode", required = false) String datasetCode,
            @RequestParam(value = "clarifyRound", required = false) Integer clarifyRound,
            @RequestParam(value = "confirmed", required = false) List<String> confirmed) {
        // 全部在请求线程完成：之后 worker 只用 request 这个普通对象
        OpenApiPrincipalVO principal = OpenApiContext.get();
        // 可见列必须在请求线程取好：worker 在另一个线程上跑， OpenApiContext 是 ThreadLocal，进到 executor 里就读不到了
        java.util.Set<String> visibleColumns = principal == null ? null : principal.getVisibleColumns();
        OpenApiAskRequestDTO dto = new OpenApiAskRequestDTO();
        dto.setQuestion(question);
        dto.setDatasetCode(datasetCode);
        dto.setClarifyRound(clarifyRound);
        dto.setConfirmed(confirmed);
        AskRequestDTO request = openApiAsk.prepare(dto, principal, true);

        SseEmitter emitter = new SseEmitter(properties.getTimeoutMillis());
        // 写死 false：物理 SQL 含表名列名，不该交给第三方；sanitize 里 sql 已是 null， 这里是第二道，防止将来有人把内部配置反过来复用
        AskSseWriter writer = new AskSseWriter(emitter, objectMapper, false);
        emitter.onTimeout(() -> {
            writer.close();
            completeQuietly(emitter);
        });
        emitter.onError(e -> {
            writer.close();
            log.debug("开放平台 SSE 连接异常: {}", e.getMessage());
        });

        executor.execute(() -> {
            try {
                AskResultDTO result = askCase.ask(request, writer);
                if (result.failed()) {
                    // SSE 早已提交 200，抛异常只会留一条没人看的堆栈；发一帧 fail 让对接方可判
                    writer.fail(result.getFailure());
                    return;
                }
                AskResponseDTO data = openApiAsk.sanitize(result.getData(), visibleColumns);
                // 与内部顺序完全一致：result → delta → clarify（如有）→ done
                writer.result(data);
                writer.delta(data.getAnswer());
                if (data.isClarifying()) {
                    writer.clarify(data);
                }
                writer.done(data);
            } catch (RuntimeException e) {
                log.error("开放平台流式问答异常, appId={}", principal == null ? null : principal.getAppId(), e);
                writer.fail(AskErrorStageEnumVO.INTERNAL
                        .toFailure("服务端处理这次提问时出错，请带 X-Request-Id 联系平台；重试通常无效"));
            } finally {
                // 拦截器对 ASYNC 放行，这里不会再被追加一段 401 的 JSON 到流尾
                completeQuietly(emitter);
            }
        });
        return emitter;
    }

    /** 内部失败阶段 → 开放平台错误契约。 */
    private OpenApiException toOpenApiFailure(AskFailureDTO failure) {
        AskErrorStageEnumVO stage = AskErrorStageEnumVO.getByCode(failure.getStage());
        String hint = failure.getHint() == null || failure.getHint().isBlank()
                ? "请稍后重试；持续失败请联系平台（带 X-Request-Id）" : failure.getHint();
        String error = failure.getError() == null ? stage.getDefaultError() : failure.getError();
        return switch (stage) {
            case INPUT -> OpenApiException.invalidRequest(error, hint);
            case DATASET -> new OpenApiException(OpenApiErrorEnumVO.NOT_FOUND, error, hint);
            default -> OpenApiException.unavailable(error, hint);
        };
    }

    /** 结束连接。 */
    private void completeQuietly(SseEmitter emitter) {
        try {
            emitter.complete();
        } catch (RuntimeException e) {
            log.debug("结束 SSE 连接失败（客户端可能已断开）: {}", e.getMessage());
        }
    }
}
