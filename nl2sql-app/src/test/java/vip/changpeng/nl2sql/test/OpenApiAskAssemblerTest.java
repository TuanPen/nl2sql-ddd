package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.api.dto.ask.AskDebugDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskRequestDTO;
import vip.changpeng.nl2sql.api.dto.ask.AskResponseDTO;
import vip.changpeng.nl2sql.api.dto.openapi.OpenApiAskRequestDTO;
import vip.changpeng.nl2sql.cases.openapi.impl.OpenApiAskCaseImpl;
import vip.changpeng.nl2sql.domain.openapi.OpenApiException;
import vip.changpeng.nl2sql.domain.openapi.model.valobj.OpenApiPrincipalVO;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 开放平台问答防腐层的纯单测。 */
class OpenApiAskAssemblerTest {

    private static final long APP_ID = 77L;

    private static final String BOUND = "t100_erp";

    private final OpenApiAskCaseImpl assembler = new OpenApiAskCaseImpl();

    // prepare

    @Test
    void prepareUsesTokenDomainAndInjectsIdentity() {
        AskRequestDTO request = assembler.prepare(dto("  一共有多少张销售订单  ", null), principal(), true);
        assertEquals(BOUND, request.getDatasetCode());
        assertEquals("一共有多少张销售订单", request.getQuestion());
        assertEquals(APP_ID, request.getAppId());
        assertEquals("user-42", request.getUserRef());
        assertTrue(request.canAskUser());
        assertNull(request.getTenantId(),
                "租户故意不设：填成令牌租户会与数据源归属不一致，语义层静默变空");
    }

    @Test
    void prepareRejectsForeignDomainWith400() {
        OpenApiException e = assertThrows(OpenApiException.class,
                () -> assembler.prepare(dto("问句", "zzz_other"), principal(), false));
        assertEquals(400, e.httpStatus());
        assertEquals("INVALID_REQUEST", e.stage());
        assertTrue(e.getHint().contains(BOUND),
                "hint 要告诉对接方当前绑定的是哪个域，否则他不知道该去掉什么");
    }

    @Test
    void prepareAcceptsSameDomainExplicitly() {
        assertEquals(BOUND, assembler.prepare(dto("问句", BOUND), principal(), false).getDatasetCode());
    }

    @Test
    void prepareRejectsBlankQuestion() {
        OpenApiException e = assertThrows(OpenApiException.class,
                () -> assembler.prepare(dto("   ", null), principal(), false));
        assertEquals(400, e.httpStatus());
    }

    @Test
    void prepareRejectsMissingPrincipal() {
        OpenApiException e = assertThrows(OpenApiException.class,
                () -> assembler.prepare(dto("问句", null), null, false));
        assertEquals(401, e.httpStatus());
    }

    @Test
    void prepareKeepsClarifyRoundTrip() {
        OpenApiAskRequestDTO dto = dto("问句", null);
        dto.setClarifyRound(1);
        dto.setConfirmed(List.of("华东区"));
        AskRequestDTO request = assembler.prepare(dto, principal(), false);
        assertEquals(1, request.clarifyRoundOrZero());
        assertEquals(List.of("华东区"), request.getConfirmed());
        assertFalse(request.canAskUser());
    }

    // sanitize

    @Test
    void sanitizeDropsInternalFieldsButKeepsAnswer() {
        AskResponseDTO src = AskResponseDTO.builder()
                .question("问句").status("answered").statusText("已回答").channel("ir")
                .answer("共 10 张").columns(List.of("数量"))
                .rows(List.of(List.of(10))).rowCount(1).truncated(false)
                .maskedColumns(List.of("手机号")).clarify(List.of()).clarifying(false)
                .cacheHit(true).elapsedMs(12L).queryLogId(99L)
                // 下面四个是内部审计信息，绝不能出去
                .sql("SELECT count(*) FROM t_order")
                .debug(AskDebugDTO.builder().modelMode("deepseek").build())
                .notes(List.of("计划缓存读取失败，已跳过"))
                .assumptions(List.of("按 t_order.status 过滤"))
                .build();

        AskResponseDTO view = assembler.sanitize(src, null);

        assertNull(view.getSql(), "物理表结构不能交给第三方");
        assertNull(view.getDebug(), "token / 语义指纹 / 向量模式是内部审计");
        assertNull(view.getNotes(), "内部过程说明可能带物理列名");
        assertNull(view.getAssumptions());
        assertEquals("共 10 张", view.getAnswer());
        assertEquals(List.of(List.of(10)), view.getRows());
        assertEquals(99L, view.getQueryLogId());
        assertTrue(view.isCacheHit());
        assertEquals(List.of("手机号"), view.getMaskedColumns());
    }

    @Test
    void sanitizeIsNullSafe() {
        assertNull(assembler.sanitize(null, null));
    }

    // 辅助

    private OpenApiPrincipalVO principal() {
        return OpenApiPrincipalVO.builder()
                .appId(APP_ID).tenantId(1L).datasetCode(BOUND)
                .scopes(Set.of("ask:query")).qps(5).userRef("user-42")
                .build();
    }

    private OpenApiAskRequestDTO dto(String question, String datasetCode) {
        OpenApiAskRequestDTO dto = new OpenApiAskRequestDTO();
        dto.setQuestion(question);
        dto.setDatasetCode(datasetCode);
        return dto;
    }
}
