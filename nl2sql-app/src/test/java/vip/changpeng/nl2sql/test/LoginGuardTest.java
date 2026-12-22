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
import org.springframework.data.redis.core.StringRedisTemplate;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ILoginFailGuard;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 单端登录与登录失败锁定。 */
@SpringBootTest(properties = "nl2sql.llm.provider=scripted")
@AutoConfigureMockMvc
class LoginGuardTest {

    private static final String ADMIN = "admin";

    private static final String PASSWORD = "admin123";

    private static final String LOGIN = "/api/admin/auth/login";

    private static final String APPS = "/api/admin/apps";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ISessionPort sessionPort;

    @Autowired
    private ILoginFailGuard failGuard;

    @Autowired
    private StringRedisTemplate redis;

    @BeforeEach
    void reset() {
        // 计数与锁定是 Redis 里的共享状态，不清会让测试之间互相污染
        failGuard.clear(ADMIN);
    }

    @AfterEach
    void cleanup() {
        failGuard.clear(ADMIN);
        // 把本次登录留下的会话清掉，避免影响其它测试（它们也用 admin）
        sessionPort.removeAllOf(1L);
        redis.delete("auth:fail:" + ADMIN);
    }

    // 单端登录

    @Test
    void secondLoginKicksFirstSession() throws Exception {
        String first = login(ADMIN, PASSWORD).path("token").asText();
        assertEquals(200, withToken(first).getResponse().getStatus(), "第一端应当可用");

        String second = login(ADMIN, PASSWORD).path("token").asText();
        assertFalse(first.equals(second), "两次登录必须得到不同令牌");

        assertEquals(401, withToken(first).getResponse().getStatus(),
                "同一账号第二次登录必须踢掉第一次的会话——否则共享账号无法追责");
        assertEquals(200, withToken(second).getResponse().getStatus(), "新会话必须可用");
    }

    @Test
    void threeLoginsLeaveOnlyTheLastOne() throws Exception {
        String a = login(ADMIN, PASSWORD).path("token").asText();
        String b = login(ADMIN, PASSWORD).path("token").asText();
        String c = login(ADMIN, PASSWORD).path("token").asText();

        assertEquals(401, withToken(a).getResponse().getStatus());
        assertEquals(401, withToken(b).getResponse().getStatus());
        assertEquals(200, withToken(c).getResponse().getStatus(),
                "只有最后一个会话活着（不是'只保留最早那个'）");
    }

    // 失败锁定

    @Test
    void lockoutAfterMaxFailures() throws Exception {
        // 前 4 次：401 且提示剩余次数
        for (int i = 0; i < ILoginFailGuard.MAX_FAILURES - 1; i++) {
            MvcResult r = attempt(ADMIN, "wrong-" + i);
            assertEquals(401, r.getResponse().getStatus(), "第 " + (i + 1) + " 次失败应 401");
            assertTrue(json(r).path("hint").asText().contains("再失败"),
                    "要告诉用户还剩几次：" + json(r).path("hint").asText());
        }
        // 第 5 次：变成 403 锁定
        MvcResult fifth = attempt(ADMIN, "wrong-last");
        assertEquals(403, fifth.getResponse().getStatus(),
                "达到上限应当是 403 锁定，而不是继续 401（401 会让人以为还能再试）");
        assertTrue(json(fifth).path("error").asText().contains("锁定"));
    }

    @Test
    void lockedAccountRejectsEvenCorrectPassword() throws Exception {
        for (int i = 0; i < ILoginFailGuard.MAX_FAILURES; i++) {
            attempt(ADMIN, "wrong-" + i);
        }
        MvcResult r = attempt(ADMIN, PASSWORD);
        assertEquals(403, r.getResponse().getStatus(),
                "锁定期间即使密码正确也必须拒绝——否则锁定只是干扰了攻击者，没挡住他");
        assertTrue(json(r).path("hint").asText().contains("分钟"), "要给出解锁时间");
    }

    @Test
    void successfulLoginClearsFailureCount() throws Exception {
        // 错 4 次（未达上限）
        for (int i = 0; i < ILoginFailGuard.MAX_FAILURES - 1; i++) {
            attempt(ADMIN, "wrong-" + i);
        }
        // 成功登录一次 → 清零
        login(ADMIN, PASSWORD);
        // 再错 4 次，仍然不该被锁（因为重新给了 5 次机会）
        for (int i = 0; i < ILoginFailGuard.MAX_FAILURES - 1; i++) {
            assertEquals(401, attempt(ADMIN, "wrong-again-" + i).getResponse().getStatus(),
                    "成功登录后计数必须清零，否则累加到第 5 次就锁了");
        }
    }

    @Test
    void unknownUserAlsoCountsTowardLockout() throws Exception {
        // 不存在的用户也必须计数：否则攻击者换个名字就能无限试，永不锁定
        String ghost = "no_such_user_zz_guard";
        failGuard.clear(ghost);
        try {
            for (int i = 0; i < ILoginFailGuard.MAX_FAILURES; i++) {
                attempt(ghost, "whatever");
            }
            MvcResult r = attempt(ghost, "whatever");
            assertEquals(403, r.getResponse().getStatus(),
                    "不存在的登录名也必须能被锁定");
        } finally {
            failGuard.clear(ghost);
        }
    }

    @Test
    void failureHintDoesNotRevealWhetherUserExists() throws Exception {
        // 存在与不存在，第一次失败的响应必须逐字一致
        MvcResult real = attempt(ADMIN, "wrong");
        failGuard.clear(ADMIN);
        MvcResult ghost = attempt("no_such_user_zz_probe", "wrong");
        failGuard.clear("no_such_user_zz_probe");

        assertEquals(json(real).path("error").asText(), json(ghost).path("error").asText());
        assertEquals(json(real).path("hint").asText(), json(ghost).path("hint").asText(),
                "提示里的剩余次数也要一致，否则能靠它区分账号是否存在");
        assertEquals(real.getResponse().getStatus(), ghost.getResponse().getStatus());
    }

    // 辅助

    private JsonNode login(String userName, String password) throws Exception {
        MvcResult r = attempt(userName, password);
        assertEquals(200, r.getResponse().getStatus(),
                userName + " 登录失败：" + r.getResponse().getContentAsString());
        return json(r).path("data");
    }

    private MvcResult attempt(String userName, String password) throws Exception {
        return mockMvc.perform(post(LOGIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        Map.of("userName", userName, "password", password)))).andReturn();
    }

    private MvcResult withToken(String token) throws Exception {
        return mockMvc.perform(get(APPS).header("Authorization", "Bearer " + token)).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(
                java.nio.charset.StandardCharsets.UTF_8));
    }
}
