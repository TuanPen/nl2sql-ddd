package vip.changpeng.nl2sql.trigger.http.ask.sse;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import vip.changpeng.nl2sql.api.dto.ask.AskFailureDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResponseDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskSseEventEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskProgressVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskStageEnumVO;
import vip.changpeng.nl2sql.domain.ask.service.IAskProgressListener;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** 把问答过程写成 SSE 帧。 */
public class AskSseWriter implements IAskProgressListener {

    private static final Logger log = LoggerFactory.getLogger(AskSseWriter.class);

    /** 结果帧里 detail 的取值，与 AskStageEnumVO 同一个来源 */
    private static final String KEY_STAGE = "stage";

    private static final String KEY_DETAIL = "detail";

    private static final String KEY_TEXT = "text";

    private static final String KEY_ANSWER = "answer";

    private static final String KEY_ERROR = "error";

    private static final String KEY_HINT = "hint";

    private static final String KEY_SQL_HIDDEN = "sqlHidden";

    private static final String KEY_SUMMARY = "summary";

    private static final String KEY_HIT = "hit";

    private static final String KEY_CONFIDENT = "confident";

    private static final String KEY_ROW_COUNT = "rowCount";

    private static final String KEY_TRUNCATED = "truncated";

    private static final String KEY_SQL = "sql";

    /** SQL 帧里的参数取值，形状是 {@code {"named": {"p0": 值}}}。 */
    private static final String KEY_PARAMS = "params";

    private static final String KEY_PARAMS_NAMED = "named";

    private static final String KEY_STATUS = "status";

    private static final String KEY_CHANNEL = "channel";

    private static final String KEY_ELAPSED_MS = "elapsedMs";

    private static final String KEY_CACHE_HIT = "cacheHit";

    private static final String KEY_CLARIFY = "clarify";

    /** 本次问答在 query_log 里的 id。 */
    private static final String KEY_QUERY_LOG_ID = "queryLogId";

    private final SseEmitter emitter;

    private final ObjectMapper objectMapper;

    /** 是否推 SQL（含表名列名） */
    private final boolean exposeSql;

    /** 连接已断：后续写入全部丢弃，不抛异常 */
    private volatile boolean closed;

    public AskSseWriter(SseEmitter emitter, ObjectMapper objectMapper, boolean exposeSql) {
        this.emitter = emitter;
        this.objectMapper = objectMapper;
        this.exposeSql = exposeSql;
    }

    /** 连接已经不可用（超时或客户端断开） */
    public boolean closed() {
        return closed;
    }

    /** 标记关闭：由 onTimeout / onError 调用，避免往死连接上写 */
    public void close() {
        this.closed = true;
    }

    // ── 进度阶段 ──────────────────────────────────────────────────────────

    @Override
    public void onStage(AskProgressVO progress) {
        if (progress == null || progress.getStage() == null) {
            return;
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        putIfPresent(detail, KEY_SUMMARY, progress.getSummary());
        putIfPresent(detail, KEY_HIT, progress.getHit());
        putIfPresent(detail, KEY_CONFIDENT, progress.getConfident());
        putIfPresent(detail, KEY_ROW_COUNT, progress.getRowCount());
        putIfPresent(detail, KEY_TRUNCATED, progress.getTruncated());
        if (progress.getSql() != null) {
            // SQL 含表名、列名。
            if (exposeSql) {
                detail.put(KEY_SQL, progress.getSql());
                // 参数与 SQL 同进同退：:p0 没有值就回答不了"按什么范围查的"， 而参数值本身也是业务数据（时间、状态码），所以不单独放行、也不单独关
                Map<String, Object> params = progress.getParams();
                if (params != null && !params.isEmpty()) {
                    Map<String, Object> wrapped = new LinkedHashMap<>();
                    wrapped.put(KEY_PARAMS_NAMED, params);
                    detail.put(KEY_PARAMS, wrapped);
                }
            } else {
                // 用独立的键而不是 hidden：hidden 的语义是"整份明细不可用"， 前端见它就整帧跳过，连"SQL 阶段发生过"这个事实一起丢掉。
                detail.put(KEY_SQL_HIDDEN, true);
            }
        }
        stage(progress.getStage(), detail);
    }

    /** 结果帧：仍然是 stage 事件，payload.stage == "result"。 */
    public void result(AskResponseDTO data) {
        AskResponseDTO payload = exposeSql ? data : data.toBuilder().sql(null).build();
        stage(AskStageEnumVO.RESULT, payload);
    }

    /** 答案增量。 */
    public void delta(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        send(AskSseEventEnumVO.DELTA, Map.of(KEY_TEXT, text));
    }

    /** 澄清：问题与选项一起给，之后照常发 done */
    public void clarify(AskResponseDTO data) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(KEY_ANSWER, data.getAnswer());
        payload.put(KEY_CLARIFY, data.getClarify() == null ? java.util.List.of() : data.getClarify());
        send(AskSseEventEnumVO.CLARIFY, payload);
    }

    /** 收尾：结局、通道、耗时。 */
    public void done(AskResponseDTO data) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(KEY_STATUS, data.getStatus());
        payload.put(KEY_CHANNEL, data.getChannel());
        payload.put(KEY_ELAPSED_MS, data.getElapsedMs());
        payload.put(KEY_CACHE_HIT, data.isCacheHit());
        payload.put(KEY_ANSWER, data.getAnswer());
        // 反馈要靠它定位"评的是哪一条"。
        payload.put(KEY_QUERY_LOG_ID, data.getQueryLogId());
        send(AskSseEventEnumVO.DONE, payload);
    }

    /** 业务失败：事件名 fail，不是 error。 */
    public void fail(AskFailureDTO failure) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(KEY_STAGE, failure.getStage());
        payload.put(KEY_ERROR, failure.getError());
        if (failure.getHint() != null) {
            payload.put(KEY_HINT, failure.getHint());
        }
        send(AskSseEventEnumVO.FAIL, payload);
    }

    // ── 内部 ──────────────────────────────────────────────────────────────

    private void stage(AskStageEnumVO stage, Object detail) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(KEY_STAGE, stage.getCode());
        payload.put(KEY_DETAIL, detail);
        send(AskSseEventEnumVO.STAGE, payload);
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    /** 写一帧。 */
    private void send(AskSseEventEnumVO event, Object payload) {
        if (closed) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(payload);
            emitter.send(SseEmitter.event().name(event.getCode())
                    .data(json, MediaType.APPLICATION_JSON));
        } catch (IOException e) {
            closed = true;
            log.debug("SSE 连接已断开，丢弃后续事件: {}", e.getMessage());
        } catch (RuntimeException e) {
            // SseEmitter 在超时后写入会抛 IllegalStateException，同样按"连接不可用"处理
            closed = true;
            log.debug("SSE 写入失败，丢弃后续事件: {}", e.getMessage());
        } catch (Exception e) {
            log.warn("SSE 事件序列化失败，丢弃这一帧: {}", e.getMessage());
        }
    }
}
