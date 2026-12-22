package vip.changpeng.nl2sql.test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISseTicketPort;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 问答面的鉴权矩阵（/api/ask 与 /api/ask/stream）。 */
@SpringBootTest(properties = "nl2sql.llm.provider=scripted")
@AutoConfigureMockMvc
class AskAuthTest {

    /** t100_erp 属于租户 100；t101_dataset 属于 101 */
    private static final String DATASET_100 = "t100_erp";

    private static final String DATASET_101 = "t101_dataset";

    private static final long OWNER = 100L;

    private static final long OTHER = 101L;

    private static final String QUESTION = "一共有多少张销售订单";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ISessionPort sessionPort;

    @Autowired
    private ISseTicketPort ticketPort;

    private String ownToken;

    @BeforeEach
    void login() {
        ownToken = AdminSessions.tenantUserAllPerms(sessionPort, OWNER);
    }

    @AfterEach
    void cleanup() {
        sessionPort.remove(ownToken);
    }

    // 401

    @Test
    void syncAskWithoutCredentialsIs401() throws Exception {
        MvcResult r = mockMvc.perform(post("/api/ask")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(DATASET_100))).andReturn();
        assertEquals(401, r.getResponse().getStatus(), "问答面也要登录");
        assertEquals("UNAUTHORIZED", json(r).path("stage").asText());
    }

    @Test
    void streamWithoutCredentialsIs401() throws Exception {
        MvcResult r = mockMvc.perform(get("/api/ask/stream")
                .param("datasetCode", DATASET_100)
                .param("question", QUESTION)).andReturn();
        assertEquals(401, r.getResponse().getStatus(), "流式接口同样要凭证（ticket 或 header）");
    }

    // 归属

    @Test
    void ownDatasetIsAnswerable() throws Exception {
        MvcResult r = ask(DATASET_100, ownToken);
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertFalse(json(r).path("data").path("answer").asText().isBlank());
    }

    @Test
    void foreignDatasetIs404NotForbidden() throws Exception {
        MvcResult r = ask(DATASET_101, ownToken);
        assertEquals(404, r.getResponse().getStatus(),
                "越权必须是 404：403 会确认这个编码存在，而编码是可猜的");
        JsonNode failure = json(r);
        assertEquals("DATASET", failure.path("stage").asText());
        // 文案也不能暴露"它存在但不归你"
        assertTrue(failure.path("error").asText().contains("不存在")
                        || failure.path("error").asText().contains("已停用"),
                "错误文案要与『真的不存在』一致：" + failure.path("error").asText());
    }

    @Test
    void superAdminCanAskAnyTenant() throws Exception {
        String adminToken = AdminSessions.superAdmin(sessionPort);
        try {
            // 超管可以问别人的数据集：跨租户运维是他的职责。
            MvcResult r = ask(DATASET_101, adminToken);
            int status = r.getResponse().getStatus();
            assertFalse(status == 404,
                    "超管不该被归属拦住（实际=" + status + "：" + r.getResponse().getContentAsString() + "）");
        } finally {
            sessionPort.remove(adminToken);
        }
    }

    @Test
    void unknownDatasetIs404() throws Exception {
        MvcResult r = ask("no_such_dataset_zz", ownToken);
        assertEquals(404, r.getResponse().getStatus());
    }

    // ticket

    @Test
    void ticketIsSingleUse() throws Exception {
        String ticket = ticketPort.issue(9_100L, OWNER);

        // 第一次用：能通过鉴权（问答本身可能因脚本档没录制而失败，但不会是 401）
        MvcResult first = mockMvc.perform(get("/api/ask/stream")
                .param("datasetCode", DATASET_100)
                .param("question", QUESTION)
                .param("ticket", ticket)).andReturn();
        assertFalse(first.getResponse().getStatus() == 401,
                "第一次用票据应当通过鉴权，实际=" + first.getResponse().getStatus());

        // 第二次用：同一张票必须失效
        MvcResult second = mockMvc.perform(get("/api/ask/stream")
                .param("datasetCode", DATASET_100)
                .param("question", QUESTION)
                .param("ticket", ticket)).andReturn();
        assertEquals(401, second.getResponse().getStatus(),
                "票据必须一次性：否则它就成了『不过期的 query 凭证』");
    }

    @Test
    void unknownTicketIs401() throws Exception {
        MvcResult r = mockMvc.perform(get("/api/ask/stream")
                .param("datasetCode", DATASET_100)
                .param("question", QUESTION)
                .param("ticket", "not-a-real-ticket")).andReturn();
        assertEquals(401, r.getResponse().getStatus());
    }

    @Test
    void ticketDoesNotWorkOnSyncEndpoint() throws Exception {
        String ticket = ticketPort.issue(9_100L, OWNER);
        MvcResult r = mockMvc.perform(post("/api/ask")
                .param("ticket", ticket)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(DATASET_100))).andReturn();
        assertEquals(401, r.getResponse().getStatus(),
                "同步接口能带 header，不该接受 ticket——否则票据的用途会被悄悄扩大");
    }

    // 辅助

    private MvcResult ask(String datasetCode, String token) throws Exception {
        return mockMvc.perform(post("/api/ask")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(datasetCode))).andReturn();
    }

    private String body(String datasetCode) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "datasetCode", datasetCode, "question", QUESTION));
    }

    private JsonNode json(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(
                java.nio.charset.StandardCharsets.UTF_8));
    }
}
