package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.api.dto.ask.AskDebugDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskRequestDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResponseDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResultDTO;
import vip.changpeng.nl2sql.cases.ask.IAskCase;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogOutcomeEnumVO;
import vip.changpeng.nl2sql.domain.monitor.model.valobj.QueryLogVO;
import vip.changpeng.nl2sql.domain.monitor.service.IQueryLogService;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 问句日志真的被写进去了，而且写的是这一问的数据。 */
@SpringBootTest(properties = "nl2sql.llm.provider=scripted")
class QueryLogTest {

    private static final String DATASET = "t100_erp";

    private static final String QUESTION = "一共有多少张销售订单";

    private static final long TENANT = 100L;

    @Autowired
    private IAskCase askCase;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private IQueryLogService queryLogService;

    @Test
    @DisplayName("一次问答落一行日志，结局/通道/轮次/置信/档位都对得上")
    void oneAskWritesOneRowWithObservationColumns() throws Exception {
        AskResultDTO result = askCase.ask(request(QUESTION));

        assertFalse(result.failed(), "本用例要求问答本身跑成，实际 " + result.getFailure());
        AskResponseDTO data = result.getData();
        assertEquals("answered", data.getStatus());
        assertNotNull(data.getQueryLogId(), "没拿到 queryLogId：要么没写日志，要么 useGeneratedKeys 没回填");

        Map<String, Object> row = loadLog(data.getQueryLogId());
        assertEquals(DATASET, row.get("dataset_id"));
        assertEquals(TENANT, ((Number) row.get("tenant_id")).longValue());
        assertEquals(QUESTION, row.get("question"));
        // 词表与接口层不同：日志表沿用 OK/EMPTY/REFUSED/FAILED，接口层是 answered/empty/…
        assertEquals("OK", row.get("outcome"));
        assertEquals("ir", row.get("channel"), "这次走的是通道 A，日志里必须能看出来");
        assertEquals(1, ((Number) row.get("rounds")).intValue(),
                "首轮就成应记 1；脚本档不走自愈，>1 说明轮次算错了");
        assertEquals(Boolean.TRUE, row.get("confidence"), "召回置信要落库，否则低置信率算不出来");
        assertEquals(1, ((Number) row.get("row_count")).intValue());
        assertEquals("scripted", row.get("model_mode"), "模型档位要落库：桩档的 token 不能进命中率统计");
        assertNotNull(row.get("model_version"), "语义层指纹要落库，答错率才能按版本对比");
        assertEquals(Boolean.FALSE, row.get("cache_hit"));
    }

    @Test
    @DisplayName("接口层的 debug 字段与落库的观测值同源")
    void debugFieldsMatchTheLoggedValues() throws Exception {
        AskResponseDTO data = askCase.ask(request(QUESTION)).getData();

        AskDebugDTO debug = data.getDebug();
        assertNotNull(debug, "debug 不能为空：联调时靠它判断'为什么慢/为什么答得像猜的'");
        assertEquals("scripted", debug.getOrigin(), "origin 必须透出：Key 失效降级到桩时用户要能看见");
        assertEquals("scripted", debug.getModelMode());
        assertEquals(Boolean.TRUE, debug.getConfidence());
        assertEquals(0, debug.getHealRounds());

        Map<String, Object> row = loadLog(data.getQueryLogId());
        assertEquals(debug.getModelMode(), row.get("model_mode"),
                "响应里的档位与库里的档位必须一致，否则统计和现场排查会对不上");
    }

    @Test
    @DisplayName("拒答也落一行：这类样本正是补语义层的原料")
    void refusedQuestionIsLoggedAsRefused() throws Exception {
        // 这句不在预置脚本里，脚本档按约定返回 unsupported → 最终拒答
        AskResponseDTO data = askCase.ask(request("各个行业的客户数量分别是多少")).getData();
        assertEquals("refused", data.getStatus());

        Map<String, Object> row = loadLog(data.getQueryLogId());
        assertEquals("REFUSED", row.get("outcome"));
        assertEquals("UNSUPPORTED", row.get("stage"), "拒答要带阶段，否则分不清'没听懂'还是'跑不动'");
        assertNotNull(row.get("error"), "拒答原因要落库，否则复盘时不知道该补哪张表");
    }

    @Test
    @DisplayName("绑定参数与 sql_text 一起落库：只存语句复现不了「按什么范围查的」")
    void sqlParamsArePersistedAsJson() throws Exception {
        // 直接写一条日志而不是走问答：脚本档的问句是录制好的（COUNT + LIMIT，没有时间参数）， 拿它测参数会恒为 null，测不出"这列到底写没写"
        Long id = queryLogService.record(QueryLogVO.builder()
                .datasetCode(DATASET)
                .tenantId(TENANT)
                .question("2025年各月的采购总额分别是多少")
                .outcome(QueryLogOutcomeEnumVO.OK)
                .sqlText("select sum(total_amount) from pu_purchase_order where order_date >= :p0"
                        + " and order_date < :p1")
                .sqlParams(Map.of("p0", "2025-01-01", "p1", "2026-01-01"))
                .rounds(1)
                .rowCount(12)
                .elapsedMillis(18L)
                .cacheHit(false)
                .channel("ir")
                .build());
        assertNotNull(id, "日志没写进去：先看 sql_params 这列是否存在（DDL 是否已应用）");

        Map<String, Object> row = loadLog(id);
        String params = String.valueOf(row.get("sql_params"));
        assertTrue(params.contains("\"p0\""), "参数没落库，实际: " + params);
        assertTrue(params.contains("2025-01-01"), "参数值被丢掉，实际: " + params);
        assertTrue(params.contains("2026-01-01"), "第二个参数（开区间上界）不能漏，实际: " + params);
    }

    private AskRequestDTO request(String question) {
        AskRequestDTO request = new AskRequestDTO();
        request.setDatasetCode(DATASET);
        request.setQuestion(question);
        request.setTenantId(TENANT);
        // 登录鉴权：用例要判数据集归属，必须知道"是谁在问"。
        request.setActorTenantId(TENANT);
        request.setActorSuperAdmin(false);
        return request;
    }

    /** 按 id 读回一行；列名用 map 取，避免为了一个测试再写一套 DAO */
    private Map<String, Object> loadLog(Long id) throws Exception {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "select dataset_id, tenant_id, question, outcome, stage, error, channel, rounds,"
                             + " row_count, cache_hit, confidence, model_mode, model_version,"
                             + " sql_params::text as sql_params"
                             + " from query_log where id = ?")) {
            statement.setLong(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                assertTrue(rs.next(), "按 queryLogId " + id + " 查不到日志行");
                Map<String, Object> row = new java.util.HashMap<>();
                for (String column : new String[]{"dataset_id", "tenant_id", "question", "outcome",
                        "stage", "error", "channel", "rounds", "row_count", "cache_hit", "confidence",
                        "model_mode", "model_version", "sql_params"}) {
                    row.put(column, rs.getObject(column));
                }
                return row;
            }
        }
    }
}
