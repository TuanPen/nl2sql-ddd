package vip.changpeng.nl2sql.test;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import vip.changpeng.nl2sql.api.dto.ask.AskFailureDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResponseDTO;
import vip.changpeng.nl2sql.api.dto.ask.ClarifyItemDTO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskProgressVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskStageEnumVO;
import vip.changpeng.nl2sql.trigger.http.ask.sse.AskSseWriter;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SSE 帧的词表与形状。 */
class AskSseProtocolTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("结果表仍是 stage 帧：event:stage + stage=result")
    void resultIsAStageFrameNotItsOwnEvent() {
        RecordingEmitter emitter = new RecordingEmitter();
        AskSseWriter writer = new AskSseWriter(emitter, objectMapper, false);

        writer.result(response());
        String text = emitter.text();

        assertTrue(text.contains("event:stage"), "结果必须走 stage 事件，实际帧:\n" + text);
        assertTrue(text.contains("\"stage\":\"result\""), "缺少 stage=result，实际帧:\n" + text);
        assertFalse(text.contains("event:result"),
                "另发了一个名为 result 的事件：前端两套分支只会有其中一套生效");
        assertTrue(text.contains("\"rowCount\":1"), "结果帧必须带行数");
        assertTrue(text.contains("销售订单共 533 张"), "结果帧必须带答案文案");
        // 关掉 SQL 时结果帧里也不能有：只关 sql 阶段等于没关，前端从结果帧照样读得到
        assertFalse(text.contains("FROM sd_sales_order"), "结果帧把 SQL 带了出去，实际帧:\n" + text);
    }

    @Test
    @DisplayName("关掉明细时 SQL 不出网，但要留下\"这一步发生过\"的占位")
    void sqlIsHiddenWhenExposeSqlOff() {
        RecordingEmitter emitter = new RecordingEmitter();
        AskSseWriter writer = new AskSseWriter(emitter, objectMapper, false);

        writer.onStage(AskProgressVO.builder()
                .stage(AskStageEnumVO.SQL)
                .summary("已生成查询语句")
                .sql("select count(*) from sd_sales_order where order_date >= :p0")
                .params(java.util.Map.of("p0", "2026-01-01"))
                .build());
        String text = emitter.text();

        assertTrue(text.contains("\"stage\":\"sql\""), "阶段帧必须照发，否则前端以为这一步没发生");
        assertTrue(text.contains("\"sqlHidden\":true"),
                "要用 sqlHidden 占位而不是 hidden：hidden 的语义是\"整份明细不可用\"，"
                        + "前端见它就整帧跳过，连\"SQL 执行过\"一起丢掉，"
                        + "面板于是显示\"这次没有执行 SQL（在召回或校验阶段就停了）\"——"
                        + "而结果帧里明明有行数。实际帧:\n" + text);
        assertFalse(text.contains("\"hidden\":true"), "hidden 会让前端把这一帧整个丢掉，实际帧:\n" + text);
        assertFalse(text.contains("sd_sales_order"), "关掉明细却把表名推了出去，实际帧:\n" + text);
        assertFalse(text.contains("2026-01-01"),
                "SQL 关了但参数值漏了出去：参数值同样是业务数据，两处必须同进同退。实际帧:\n" + text);
        assertTrue(text.contains("已生成查询语句"), "summary 不含物理标识符，应当照常给");
    }

    @Test
    @DisplayName("打开明细时带 SQL 与参数：只给 :p0 占位等于半句话")
    void sqlIsSentWhenExposeSqlOn() {
        RecordingEmitter emitter = new RecordingEmitter();
        AskSseWriter writer = new AskSseWriter(emitter, objectMapper, true);

        writer.onStage(AskProgressVO.builder()
                .stage(AskStageEnumVO.SQL)
                .sql("select count(*) from sd_sales_order where order_date >= :p0")
                .params(java.util.Map.of("p0", "2026-01-01"))
                .build());

        String text = emitter.text();
        assertTrue(text.contains("sd_sales_order"), "调试档应当能看到 SQL");
        assertTrue(text.contains("\"params\":{\"named\""),
                "参数要按 named 包一层：前端 TracePanel.paramText 读 params.named，"
                        + "摊平之后这层契约就没了。实际帧:\n" + text);
        assertTrue(text.contains("\"p0\":\"2026-01-01\""),
                "光有 :p0 占位，看的人答不出\"按什么时间范围查的\"。实际帧:\n" + text);
    }

    @Test
    @DisplayName("失败事件叫 fail，不是 error")
    void failEventIsNotNamedError() {
        RecordingEmitter emitter = new RecordingEmitter();
        AskSseWriter writer = new AskSseWriter(emitter, objectMapper, false);

        writer.fail(AskFailureDTO.builder()
                .error("查询没能完成")
                .hint("换一种问法试试")
                .stage("EXEC")
                .build());
        String text = emitter.text();

        assertTrue(text.contains("event:fail"), "实际帧:\n" + text);
        assertFalse(text.contains("event:error"),
                "error 是 EventSource 的连接级事件名，同名会把业务失败和断线混成一种");
        assertTrue(text.contains("\"stage\":\"EXEC\""));
        assertTrue(text.contains("\"hint\":\"换一种问法试试\""));
    }

    @Test
    @DisplayName("澄清帧：问题、选项、允许自由输入")
    void clarifyCarriesQuestionsAndOptions() {
        RecordingEmitter emitter = new RecordingEmitter();
        AskSseWriter writer = new AskSseWriter(emitter, objectMapper, false);

        writer.clarify(AskResponseDTO.builder()
                .answer("还需要确认一点：你说的是哪个口径的销售额？")
                .clarify(List.of(ClarifyItemDTO.builder()
                        .id("metric")
                        .question("按订单头金额还是按明细行金额？")
                        .options(List.of("订单头", "明细行"))
                        .allowFreeText(true)
                        .build()))
                .build());
        String text = emitter.text();

        assertTrue(text.contains("event:clarify"), "实际帧:\n" + text);
        assertTrue(text.contains("按订单头金额还是按明细行金额"));
        assertTrue(text.contains("明细行"));
    }

    private AskResponseDTO response() {
        return AskResponseDTO.builder()
                .question("一共有多少张销售订单")
                .status("answered")
                .statusText("已作答")
                .channel("ir")
                .answer("销售订单共 533 张。")
                .columns(List.of("订单总数"))
                .labels(Map.of("cnt", "订单总数"))
                .rows(List.of(List.of(new BigDecimal("533"))))
                .rowCount(1)
                .sql("SELECT COUNT(*) FROM sd_sales_order")
                .elapsedMs(42L)
                .build();
    }

    /** 记录所有发出的帧。 */
    private static final class RecordingEmitter extends SseEmitter {

        private final StringBuilder text = new StringBuilder();

        RecordingEmitter() {
            super(5_000L);
        }

        @Override
        public void send(SseEventBuilder builder) {
            for (DataWithMediaType item : builder.build()) {
                text.append(item.getData());
            }
        }

        String text() {
            return text.toString();
        }
    }
}
