package vip.changpeng.nl2sql.trigger.http.ask;

import jakarta.validation.Valid;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.dto.ask.AskFailureDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskExecuteDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskRequestDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResultDTO;
import vip.changpeng.nl2sql.api.error.AskErrorStageEnumVO;
import vip.changpeng.nl2sql.api.response.AjaxResult;
import vip.changpeng.nl2sql.cases.ask.IAskCase;
import vip.changpeng.nl2sql.domain.identity.AdminContext;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

/** 一次性问答：POST /api/ask。 */
@RestController
@RequestMapping("/api")
public class AskController {

    private final IAskCase askCase;

    public AskController(IAskCase askCase) {
        this.askCase = askCase;
    }

    @PostMapping("/ask")
    public ResponseEntity<Object> ask(@Valid @RequestBody AskRequestDTO request) {
        // 调用方身份由 AskAuthFilter 放进 AdminContext，这里显式搬到请求对象上。
        LoginUserVO actor = AdminContext.get();
        if (actor != null) {
            request.setActorTenantId(actor.getTenantId());
            request.setActorSuperAdmin(actor.isSuperAdmin());
        }
        // 会话 id 也必须在请求线程里搬：一次性问答在线程内写日志，但对象形状与 SSE 共用
        AskSession.bind(request);
        AskResultDTO result = askCase.ask(request);
        if (!result.failed()) {
            return ResponseEntity.ok(AjaxResult.success(result.getData()));
        }
        AskFailureDTO failure = result.getFailure();
        // 状态码由阶段决定（400/404/503/500），不在控制器里按文案猜
        return ResponseEntity
                .status(AskErrorStageEnumVO.getByCode(failure.getStage()).getHttpStatus())
                .body(failure);
    }

    /** 预览：只生成计划，不执行。 */
    @PostMapping("/ask/preview")
    public ResponseEntity<Object> preview(@Valid @RequestBody AskRequestDTO request) {
        // 由端点决定语义，不接受调用方在 body 里开关
        request.setPlanOnly(true);
        return run(request);
    }

    /** 执行已确认的计划。 */
    @PostMapping("/ask/execute")
    public ResponseEntity<Object> execute(@Valid @RequestBody AskExecuteDTO body) {
        if (body == null || StringUtils.isBlank(body.getPlanId())) {
            return failure(AskErrorStageEnumVO.INPUT, "缺少 planId", "用预览返回的 planId 执行");
        }
        AskRequestDTO request = new AskRequestDTO();
        moveActor(request);
        AskSession.bind(request);
        return response(askCase.executePlan(body.getPlanId(), request, null));
    }

    /** 把调用方身份从会话搬到请求对象。 */
    private void moveActor(AskRequestDTO request) {
        LoginUserVO actor = AdminContext.get();
        if (actor != null) {
            request.setActorTenantId(actor.getTenantId());
            request.setActorSuperAdmin(actor.isSuperAdmin());
        }
    }

    /** 统一执行入口：搬身份 → 调用例 → 装箱。 */
    private ResponseEntity<Object> run(AskRequestDTO request) {
        moveActor(request);
        AskSession.bind(request);
        return response(askCase.ask(request));
    }

    /** 用例结果 → HTTP。 */
    public static ResponseEntity<Object> response(AskResultDTO result) {
        if (!result.failed()) {
            return ResponseEntity.ok(AjaxResult.success(result.getData()));
        }
        AskFailureDTO failure = result.getFailure();
        return ResponseEntity
                .status(AskErrorStageEnumVO.getByCode(failure.getStage()).getHttpStatus())
                .body(failure);
    }

    private ResponseEntity<Object> failure(AskErrorStageEnumVO stage, String error, String hint) {
        return ResponseEntity.status(stage.getHttpStatus())
                .body(AskFailureDTO.builder().stage(stage.name()).error(error).hint(hint).build());
    }
}
