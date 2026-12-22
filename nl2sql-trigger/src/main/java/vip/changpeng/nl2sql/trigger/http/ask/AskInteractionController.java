package vip.changpeng.nl2sql.trigger.http.ask;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.cases.ask.IAskInteractionCase;
import vip.changpeng.nl2sql.domain.identity.AdminContext;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 问答页的另外两个出口：POST /api/ask/clarify 与 POST /api/ask/drill。 */
@RestController
@RequestMapping("/api")
public class AskInteractionController {

    private final IAskInteractionCase interactionCase;

    public AskInteractionController(IAskInteractionCase interactionCase) {
        this.interactionCase = interactionCase;
    }

    /** 答完一轮澄清，回一张新的澄清卡或一份可执行预览 */
    @PostMapping("/ask/clarify")
    public ResponseEntity<Object> clarify(@RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> safe = body == null ? Map.of() : body;
        String clarifyId = str(safe.get("clarifyId"));
        List<IAskInteractionCase.ClarifyAnswer> answers = new ArrayList<>();
        if (safe.get("answers") instanceof List<?> raw) {
            for (Object one : raw) {
                if (one instanceof Map<?, ?> item) {
                    answers.add(new IAskInteractionCase.ClarifyAnswer(
                            str(item.get("id")), str(item.get("value"))));
                }
            }
        }
        LoginUserVO actor = AdminContext.get();
        return AskController.response(interactionCase.clarify(
                clarifyId, answers, actorTenant(), actor != null && actor.isSuperAdmin(),
                AskSession.current()));
    }

    /** 点结果表的一行，回一张确认卡（带 planId，确认后才执行） */
    @PostMapping("/ask/drill")
    public ResponseEntity<Object> drill(@RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> safe = body == null ? Map.of() : body;
        return AskController.response(interactionCase.drill(
                str(safe.get("token")), str(safe.get("column")), str(safe.get("value")),
                actorTenant()));
    }

    private Long actorTenant() {
        LoginUserVO actor = AdminContext.get();
        return actor == null ? null : actor.getTenantId();
    }

    private String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
