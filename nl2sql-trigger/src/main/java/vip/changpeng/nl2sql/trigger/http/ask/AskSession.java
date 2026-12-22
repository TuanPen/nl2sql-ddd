package vip.changpeng.nl2sql.trigger.http.ask;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import vip.changpeng.nl2sql.api.dto.ask.AskRequestDTO;

/** 问答面会话标识的唯一入口。 */
public final class AskSession {

    public static final String HEADER = "X-Session-Id";

    private AskSession() {
    }

    /** 当前请求的会话 id；没带或为空返回 null（调用方必须按"无会话"处理，不能退化成全库） */
    public static String current() {
        var attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servlet)) {
            return null;
        }
        String value = servlet.getRequest().getHeader(HEADER);
        return value == null || value.isBlank() ? null : value.trim();
    }

    public static void bind(AskRequestDTO request) {
        if (request != null) {
            request.setSessionId(current());
        }
    }
}
