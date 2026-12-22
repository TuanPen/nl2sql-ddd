package vip.changpeng.nl2sql.test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** POST /api/ask 的接口契约：成功是信封、失败是裸三段式。 */
@SpringBootTest(properties = "nl2sql.llm.provider=scripted")
@AutoConfigureMockMvc
class AskApiTest {

    private static final String DATASET = "t100_erp";

    @Autowired
    private MockMvc rawMvc;

    /** 接入登录鉴权之后问答面要登录。 */
    private AskMockMvc mockMvc;

    @Autowired
    private vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort sessionPort;

    @Autowired
    private vip.changpeng.nl2sql.domain.identity.adapter.port.ISseTicketPort ticketPort;

    @org.junit.jupiter.api.BeforeEach
    void loginAsTenant() {
        // t100_erp 属于租户 100，用它自己的用户提问
        String token = AdminSessions.tenantUserAllPerms(sessionPort, 100L);
        mockMvc = new AskMockMvc(rawMvc, ticketPort).actAs(token, 9000L + 100L, 100L);
    }

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("有数的问题：信封 + 具体数值 + 可解释的 SQL")
    void answeredQuestionReturnsEnvelopeWithRealRows() throws Exception {
        String body = mockMvc.perform(post("/api/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetCode\":\"" + DATASET + "\",\"question\":\"一共有多少张销售订单\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        JsonNode root = objectMapper.readTree(body);
        assertEquals(200, root.get("code").asInt(), "成功必须是 code=200 的信封");
        JsonNode data = root.get("data");
        assertEquals("answered", data.get("status").asText(), "应当有数据，实际 " + data.get("notes"));
        assertEquals("ir", data.get("channel").asText(), "语义层覆盖得到的问题必须走通道 A");
        assertFalse(data.get("columns").isEmpty(), "没有列名，前端无法渲染表头");
        assertFalse(data.get("sql").asText().isBlank(), "没有 SQL，用户问『你怎么算的』时无从回答");
        assertFalse(data.get("answer").asText().isBlank(), "没有一句话答案，只剩一张表");

        JsonNode firstCell = data.get("rows").get(0).get(0);
        assertEquals(0, firstCell.decimalValue().compareTo(new BigDecimal("533")),
                "订单总数应为 533，实际 " + firstCell + "（口径见 nl2sql/docs/37）");
        // 有答案就不是澄清。
        assertFalse(data.get("clarifying").asBoolean(), "answered 却被标成澄清，实际文案：" + data.get("answer"));

        // 观测：日志 id 与 debug 都要出。
        assertFalse(data.get("queryLogId").isNull(), "没有 queryLogId：问句日志没写进去");
        JsonNode debug = data.get("debug");
        assertFalse(debug.isNull(), "没有 debug：档位 / origin / 置信都看不到");
        assertEquals("scripted", debug.get("origin").asText(), "origin 必须透出，桩档与真实档要能区分");
        assertTrue(debug.has("cachedRatio"), "debug 要带缓存命中比例：提示词分层有没有生效全看它");
    }

    @Test
    @DisplayName("语义层覆盖不了：拒答是 200，不是 5xx")
    void refusedQuestionStillReturns200() throws Exception {
        // 这句不在预置脚本里，脚本档按"不编答案"的约定返回 unsupported； 通道 B 需要真实模型，mock 档不启用，于是最终结论是"拒答"
        String body = mockMvc.perform(post("/api/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetCode\":\"" + DATASET + "\",\"question\":\"各个行业的客户数量分别是多少\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        JsonNode data = objectMapper.readTree(body).get("data");
        assertEquals("refused", data.get("status").asText(),
                "答不了要如实说，实际 " + data.get("status") + " / " + data.get("notes"));
        assertFalse(data.get("answer").asText().isBlank(), "拒答也要给一句话，不能只剩一个状态码");
        assertTrue(data.get("rows").isEmpty(), "拒答不该带数据行");
    }

    @Test
    @DisplayName("缺数据集编码：400 + stage=INPUT")
    void missingDatasetReturns400WithStage() throws Exception {
        String body = mockMvc.perform(post("/api/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"销售总额是多少\"}"))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        JsonNode root = objectMapper.readTree(body);
        assertEquals("INPUT", root.get("stage").asText());
        assertTrue(root.get("error").asText().contains("数据集编码"),
                "错误文案要说清缺什么，实际 " + root.get("error"));
        assertTrue(root.has("hint"), "缺参数是用户能自己修的，必须给 hint");
    }

    @Test
    @DisplayName("数据集不存在：404 + stage=DATASET，且不套信封")
    void unknownDatasetReturns404WithStage() throws Exception {
        String body = mockMvc.perform(post("/api/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetCode\":\"no_such_dataset\",\"question\":\"销售总额是多少\"}"))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        JsonNode root = objectMapper.readTree(body);
        assertEquals("DATASET", root.get("stage").asText());
        assertFalse(root.has("code"), "失败不套信封：两套判据（HTTP 码与 body.code）迟早分叉");
    }

    @Test
    @DisplayName("请求体不是 JSON：400 + stage=INPUT，而不是 500")
    void brokenJsonReturns400() throws Exception {
        String body = mockMvc.perform(post("/api/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertEquals("INPUT", objectMapper.readTree(body).get("stage").asText());
    }

    @Test
    @DisplayName("流式接口缺 question：400 + stage=INPUT")
    void streamWithoutQuestionReturns400() throws Exception {
        String body = mockMvc.perform(get("/api/ask/stream").param("datasetCode", DATASET))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        JsonNode root = objectMapper.readTree(body);
        assertEquals("INPUT", root.get("stage").asText());
        assertTrue(root.get("error").asText().contains("question"), "要指出缺的是哪个参数");
    }
}
