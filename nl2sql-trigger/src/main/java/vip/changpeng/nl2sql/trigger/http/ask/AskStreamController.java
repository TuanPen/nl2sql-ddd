package vip.changpeng.nl2sql.trigger.http.ask;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import vip.changpeng.nl2sql.api.dto.ask.AskExecuteDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskRequestDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResponseDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResultDTO;
import vip.changpeng.nl2sql.api.error.AskErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.ask.IAskCase;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanStorePort;
import vip.changpeng.nl2sql.domain.identity.AdminContext;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;
import vip.changpeng.nl2sql.trigger.http.ask.sse.AskSseWriter;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;

/** 流式问答：GET /api/ask/stream。 */
@RestController
@RequestMapping("/api")
public class AskStreamController {

    private static final Logger log = LoggerFactory.getLogger(AskStreamController.class);

    private final IAskCase askCase;

    private final ThreadPoolExecutor executor;

    private final ObjectMapper objectMapper;

    private final AskStreamProperties properties;

    private final IPlanStorePort planStore;

    public AskStreamController(IAskCase askCase, ThreadPoolExecutor executor,
                               ObjectMapper objectMapper, AskStreamProperties properties,
                               IPlanStorePort planStore) {
        this.askCase = askCase;
        this.executor = executor;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.planStore = planStore;
    }

    @GetMapping(value = "/ask/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@RequestParam("datasetCode") String datasetCode,
                             @RequestParam("question") String question,
                             @RequestParam(value = "tenantId", required = false) Long tenantId,
                             @RequestParam(value = "clarifyRound", required = false) Integer clarifyRound,
                             @RequestParam(value = "confirmed", required = false) List<String> confirmed) {
        SseEmitter emitter = new SseEmitter(properties.getTimeoutMillis());
        AskSseWriter writer = new AskSseWriter(emitter, objectMapper, properties.isExposeSql());
        emitter.onTimeout(() -> {
            writer.close();
            completeQuietly(emitter);
        });
        emitter.onError(e -> {
            writer.close();
            log.debug("SSE 连接异常: {}", e.getMessage());
        });

        AskRequestDTO request = new AskRequestDTO();
        request.setDatasetCode(datasetCode);
        request.setQuestion(question);
        request.setTenantId(tenantId);
        request.setClarifyRound(clarifyRound);
        request.setConfirmed(confirmed);
        // 流式有 clarify 出口：模型可以先把口径问清，再算
        request.setUserAvailable(true);
        AskSession.bind(request);
        // ★ 身份必须在 请求线程 里搬进请求对象：worker 在另一个线程上跑， AdminContext 是 ThreadLocal，进到 execute 里就读不到了。
        LoginUserVO actor = AdminContext.get();
        if (actor != null) {
            request.setActorTenantId(actor.getTenantId());
            request.setActorSuperAdmin(actor.isSuperAdmin());
        }

        executor.execute(() -> {
            try {
                AskResultDTO result = askCase.ask(request, writer);
                if (result.failed()) {
                    writer.fail(result.getFailure());
                    return;
                }
                AskResponseDTO data = result.getData();
                // 顺序固定：result（表）→ delta（文案）→ clarify（如有）→ done（收尾）。
                writer.result(data);
                writer.delta(data.getAnswer());
                if (data.isClarifying()) {
                    writer.clarify(data);
                }
                writer.done(data);
            } catch (RuntimeException e) {
                // 兜底：编排层本不该抛（拒答与失败都是返回值），走到这里说明是意料外的缺陷。
                log.error("流式问答异常, dataset={}", datasetCode, e);
                writer.fail(AskErrorStageEnumVO.INTERNAL.toFailure("服务端处理这次提问时出错，请稍后重试"));
            } finally {
                completeQuietly(emitter);
            }
        });
        return emitter;
    }

    /** 结束连接。 */
    private void completeQuietly(SseEmitter emitter) {
        try {
            emitter.complete();
        } catch (RuntimeException e) {
            log.debug("结束 SSE 连接失败（客户端可能已断开）: {}", e.getMessage());
        }
    }

    /** 按已确认的计划流式执行（POST /api/ask/stream/confirmed）。 */
    @PostMapping(value = "/ask/stream/confirmed", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Object streamConfirmed(@RequestBody(required = false) AskExecuteDTO body) {
        if (body == null || StringUtils.isBlank(body.getPlanId())) {
            return ResponseEntity.status(400)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("error", "缺少 planId", "hint", "用预览返回的 planId 执行",
                            "stage", "INPUT"));
        }
        AskRequestDTO request = new AskRequestDTO();
        // 身份必须在请求线程搬入：worker 在线程池里跑，读不到 AdminContext
        LoginUserVO actor = AdminContext.get();
        if (actor != null) {
            request.setActorTenantId(actor.getTenantId());
            request.setActorSuperAdmin(actor.isSuperAdmin());
        }
        AskSession.bind(request);

        // 先验一次句柄：无效就在开流前返回 4xx
        Long actorTenant = request.getActorTenantId();
        if (planStore.load(body.getPlanId(), actorTenant).isEmpty()) {
            return ResponseEntity.status(404)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("error", "计划已过期或不存在",
                            "hint", "计划 5 分钟内有效，请重新提问生成确认卡",
                            "stage", "NOT_FOUND"));
        }

        SseEmitter emitter = new SseEmitter(properties.getTimeoutMillis());
        AskSseWriter writer = new AskSseWriter(emitter, objectMapper, properties.isExposeSql());
        emitter.onTimeout(() -> {
            writer.close();
            completeQuietly(emitter);
        });
        emitter.onError(e -> {
            writer.close();
            log.debug("SSE 连接异常: {}", e.getMessage());
        });

        executor.execute(() -> {
            try {
                AskResultDTO result = askCase.executePlan(body.getPlanId(), request, writer);
                if (result.failed()) {
                    writer.fail(result.getFailure());
                    return;
                }
                AskResponseDTO data = result.getData();
                // 与直接提问那条保持同一顺序：result → delta → clarify → done。
                writer.result(data);
                writer.delta(data.getAnswer());
                if (data.isClarifying()) {
                    writer.clarify(data);
                }
                writer.done(data);
            } catch (RuntimeException e) {
                log.error("按计划流式执行异常: planId={}", body.getPlanId(), e);
                writer.fail(AskErrorStageEnumVO.INTERNAL.toFailure("服务端处理这次执行时出错，请稍后重试"));
            } finally {
                completeQuietly(emitter);
            }
        });
        return emitter;
    }
}
