package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import vip.changpeng.nl2sql.api.dto.ask.AskRequestDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResponseDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResultDTO;
import vip.changpeng.nl2sql.cases.ask.IAskCase;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskChannelEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskRequestVO;
import vip.changpeng.nl2sql.domain.ask.service.IAskProgressListener;
import vip.changpeng.nl2sql.domain.ask.service.IAskRouteService;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskObservationVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskStatusEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO;
import vip.changpeng.nl2sql.domain.ask.service.IAskRouteService;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmOriginEnumVO;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 自愈样本真的能进日志表 ——自愈与观测两个验证指标里，另一个（提示词命中率）有真实档数据， 而「自愈成功率」在真实档里一直是 healed_rows = 0：三次问答首轮都通过校验， 压根没触发自愈。 */
@SpringBootTest(properties = "nl2sql.llm.provider=scripted")
class QueryLogHealTest {

    private static final String DATASET = "t100_erp";

    private static final String QUESTION = "按客户统计销售总额，给出前五名";

    private static final String DIGEST = "digest-heal-sample";

    /** 替身要返回的产物；由 @BeforeEach 每次重设，避免测试间互相留值 */
    private static volatile AskOutcomeVO outcome;

    @Autowired
    private IAskCase askCase;

    @Autowired
    private DataSource dataSource;

    @BeforeEach
    void setUp() {
        outcome = AskOutcomeVO.builder()
                .status(AskStatusEnumVO.ANSWERED)
                .channel(AskChannelEnumVO.IR)
                .result(new QueryResultVO(List.of("销售总额"),
                        List.of(List.of(new BigDecimal("29095891.46"))), false, 12L, List.of()))
                .sql("SELECT SUM(amount) FROM sd_sales_order")
                // recall 留 null：命中过校验的计划才走到这里，作答层不该再拿一个不存在的分数否决它
                .observation(AskObservationVO.builder()
                        .modelMode("openai-compatible:deepseek-chat")
                        .origin(LlmOriginEnumVO.REAL)
                        .promptTokens(900)
                        .completionTokens(60)
                        .cachedTokens(700)
                        .healRounds(2)
                        .semanticDigest(DIGEST)
                        .vectorMode("vector")
                        .confidence(true)
                        .build())
                .notes(List.of("自愈 2 轮后通过"))
                .elapsedMillis(1234L)
                .build();
    }

    @Test
    @DisplayName("自愈 2 轮落库为 rounds=3，token 与语义层指纹逐列对得上")
    void healedSampleIsLoggedWithRoundsAndTokens() throws Exception {
        AskResultDTO result = askCase.ask(request());

        assertFalse(result.failed(), "本用例要求问答跑成，实际 " + result.getFailure());
        AskResponseDTO data = result.getData();
        assertEquals("answered", data.getStatus());
        assertNotNull(data.getQueryLogId(), "没拿到 queryLogId：自愈样本没落库，指标永远算不出来");

        Map<String, Object> row = loadLog(data.getQueryLogId());
        // rounds 是「自愈轮次 + 1」：1 = 首轮就成，>1 才是真的试过
        assertEquals(3, ((Number) row.get("rounds")).intValue(),
                "自愈 2 轮应记 3。写成 2 会让首轮成功的样本被误判成走过自愈，成功率虚高");
        assertEquals(900, ((Number) row.get("prompt_tokens")).intValue(),
                "自愈各轮的 token 要累加后再落库；只看首轮会把最贵的一段算丢");
        assertEquals(60, ((Number) row.get("completion_tokens")).intValue());
        assertEquals(700, ((Number) row.get("cached_tokens")).intValue());
        assertEquals(DIGEST, row.get("model_version"),
                "答错率要按语义层版本对比，指纹不能丢");
        assertEquals("OK", row.get("outcome"), "自愈救回来的样本必须算成功，否则自愈率恒为 0");
        assertEquals("ir", row.get("channel"));
        assertEquals(Boolean.TRUE, row.get("confidence"));

        assertEquals(2, data.getDebug().getHealRounds(), "响应里的轮次与库里的 rounds - 1 必须同源");
        assertEquals("real", data.getDebug().getOrigin());
        assertTrue(data.getDebug().getCachedRatio() > 0.7D);
    }

    @Test
    @DisplayName("指标脚本的自愈率分母不再为空")
    void healRateHasNonEmptyDenominator() throws Exception {
        Long id = askCase.ask(request()).getData().getQueryLogId();

        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "select count(*) from query_log where rounds > 1 and id <= ?")) {
            statement.setLong(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                assertTrue(rs.next());
                int healed = rs.getInt(1);
                assertTrue(healed >= 1, "写完自愈样本后 healed_rows 仍为 0：rounds 没写进库");
            }
        }
    }

    private AskRequestDTO request() {
        AskRequestDTO request = new AskRequestDTO();
        request.setDatasetCode(DATASET);
        request.setQuestion(QUESTION);
        request.setTenantId(100L);
        // 登录鉴权：用例要判数据集归属。
        request.setActorTenantId(100L);
        request.setActorSuperAdmin(false);
        return request;
    }

    private Map<String, Object> loadLog(Long id) throws Exception {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "select rounds, prompt_tokens, completion_tokens, cached_tokens, model_version,"
                             + " outcome, channel, confidence from query_log where id = ?")) {
            statement.setLong(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                assertTrue(rs.next(), "按 queryLogId " + id + " 查不到日志行");
                Map<String, Object> row = new java.util.HashMap<>();
                for (String column : new String[]{"rounds", "prompt_tokens", "completion_tokens",
                        "cached_tokens", "model_version", "outcome", "channel", "confidence"}) {
                    row.put(column, rs.getObject(column));
                }
                return row;
            }
        }
    }

    /** 只替换编排层，其余 bean 全是真实实现。 */
    @TestConfiguration
    static class FakeRoute {

        /** 替身编排。 */
        @Bean
        @Primary
        IAskRouteService fakeAskRouteService() {
            return new IAskRouteService() {
                @Override
                public AskOutcomeVO ask(AskRequestVO request, IAskProgressListener listener) {
                    return outcome;
                }

                @Override
                public vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO executeStored(
                        vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity datasource,
                        String sql, java.util.Map<String, Object> params, java.util.List<String> selectColumns,
                        AskRequestVO request,
                        vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate model) {
                    throw new UnsupportedOperationException(
                            "本测试不涉及按计划执行；走到这里说明用例路径错了");
                }
            };
        }
    }
}
