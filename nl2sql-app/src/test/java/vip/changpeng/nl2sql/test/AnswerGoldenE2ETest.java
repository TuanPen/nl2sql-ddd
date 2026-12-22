package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AnswerRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AnswerVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskChannelEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskStatusEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO;
import vip.changpeng.nl2sql.domain.ask.service.IAnswerComposer;
import vip.changpeng.nl2sql.domain.ask.service.IAskRouteService;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DimensionVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.FilterVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 作答合成 的退出条件： 文案里出现的每个数字，都能在结果表里找到 。 */
@SpringBootTest(properties = "nl2sql.llm.provider=scripted")
class AnswerGoldenE2ETest {

    private static final String DATASET = "t100_erp";

    private static final long TENANT = 100L;

    @Autowired
    private IMetaRepository metaRepository;

    @Autowired
    private IDatasourceRepository datasourceRepository;

    @Autowired
    private IAskRouteService askRouteService;

    @Autowired
    private IAnswerComposer answerComposer;

    @Test
    @DisplayName("18 条问句的答案文本中，数字全部可回溯到结果表")
    void everyNumberInAnswerComesFromTheResult() {
        SemanticModelAggregate model = metaRepository.load(DATASET, TENANT);
        assertNotNull(model);
        DatasourceEntity datasource = datasourceRepository.findByCode("erp");
        assertNotNull(datasource);

        int verified = 0;
        List<String> failures = new ArrayList<>();
        for (String question : EvalQuestions.A_BATCH) {
            AskOutcomeVO outcome = askRouteService.ask(AskRequestVO.builder()
                    .question(question).model(model).datasource(datasource)
                    .tenantId(TENANT).userAvailable(false).build());
            AnswerVO answer = answerComposer.compose(AnswerRequestVO.builder()
                    .question(question).model(model).outcome(outcome).build());

            if (!outcome.answered() || answer.getText() == null) {
                continue;
            }
            verified++;
            List<String> unknown = unknownNumbers(answer.getText(), outcome);
            if (!unknown.isEmpty()) {
                failures.add(question + " -> 凭空出现的数字 " + unknown + " | 文案: " + answer.getText());
            }
        }

        System.out.printf("%n[文案核对] 已核对 %d 条答案%n", verified);
        failures.forEach(f -> System.out.println("   失败: " + f));

        assertTrue(verified >= 12, "能核对的答案太少（" + verified + "），断言等于没跑");
        assertTrue(failures.isEmpty(), "答案里出现了结果表中不存在的数字，见输出明细");
    }

    @Test
    @DisplayName("核对器自身有效：编造的数字必须被抓到")
    void checkerRejectsFabricatedNumber() {
        AskOutcomeVO outcome = AskOutcomeVO.builder()
                .status(AskStatusEnumVO.ANSWERED)
                .channel(AskChannelEnumVO.IR)
                .result(new QueryResultVO(List.of("amount"), List.of(List.of(new BigDecimal("1234.5"))),
                        false, 1L, List.of()))
                .build();

        List<String> ok = unknownNumbers("金额为 1,234.5 元。", outcome);
        assertTrue(ok.isEmpty(), "真实数字不该被判为编造: " + ok);

        List<String> bad = unknownNumbers("金额约为 2,000 元。", outcome);
        assertTrue(bad.contains("2,000"), "编造的数字必须被抓到，否则这条断言等于没跑: " + bad);
    }

    /** 找出无法回溯的数字。 */
    private List<String> unknownNumbers(String text, AskOutcomeVO outcome) {
        Set<BigDecimal> allowed = new LinkedHashSet<>();
        allowed.add(BigDecimal.valueOf(outcome.getResult().rowCount()));
        for (List<Object> row : outcome.getResult().getRows()) {
            for (Object cell : row) {
                collectNumbers(cell, allowed);
            }
        }
        collectConditions(outcome.getIr(), allowed);

        List<String> unknown = new ArrayList<>();
        for (String token : tokens(text)) {
            BigDecimal value = parse(token);
            if (value == null) {
                continue;
            }
            if (!matchesAny(allowed, value)) {
                unknown.add(token);
            }
        }
        return unknown;
    }

    /** 条件里的数字也是合法来源。 */
    private void collectConditions(QueryIRVO ir, Set<BigDecimal> allowed) {
        if (ir == null) {
            return;
        }
        if (ir.getTimeRange() != null) {
            addStringNumbers(ir.getTimeRange().getFrom(), allowed);
            addStringNumbers(ir.getTimeRange().getTo(), allowed);
        }
        for (FilterVO filter : ir.getFilters() == null ? List.<FilterVO>of() : ir.getFilters()) {
            for (String value : filter.getValues() == null ? List.<String>of() : filter.getValues()) {
                addStringNumbers(value, allowed);
            }
        }
        for (DimensionVO dim : ir.getDimensions() == null ? List.<DimensionVO>of() : ir.getDimensions()) {
            if (dim.getBucket() == null) {
                continue;
            }
            for (BigDecimal bound : dim.getBucket()) {
                allowed.add(bound);
            }
        }
    }

    private void addStringNumbers(String text, Set<BigDecimal> allowed) {
        for (String token : tokens(text)) {
            BigDecimal value = parse(token);
            if (value != null) {
                allowed.add(value);
            }
        }
    }

    private void collectNumbers(Object cell, Set<BigDecimal> allowed) {
        if (cell instanceof Number number) {
            allowed.add(new BigDecimal(number.toString()));
            return;
        }
        if (cell != null) {
            // 时间维度是 "2026-01" 这样的字符串，按数字片段收集
            for (String token : tokens(String.valueOf(cell))) {
                BigDecimal value = parse(token);
                if (value != null) {
                    allowed.add(value);
                }
            }
        }
    }

    /** 按 token 的小数位比对，允许四舍五入。 */
    private boolean matchesAny(Set<BigDecimal> allowed, BigDecimal token) {
        for (BigDecimal candidate : allowed) {
            if (matches(candidate, token)
                    || matches(candidate.movePointRight(2), token)
                    || matches(candidate.movePointLeft(2), token)) {
                return true;
            }
        }
        return false;
    }

    private boolean matches(BigDecimal candidate, BigDecimal token) {
        return candidate.setScale(token.scale(), RoundingMode.HALF_UP).compareTo(token) == 0;
    }

    /** 抽出文本里的数字片段（不含符号）；百分号由调用方按 token 判断 */
    private List<String> tokens(String text) {
        List<String> tokens = new ArrayList<>();
        if (text == null) {
            return tokens;
        }
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean numeric = Character.isDigit(c) || (c == '.' && current.length() > 0)
                    || (c == ',' && current.length() > 0);
            if (numeric) {
                current.append(c);
                continue;
            }
            if (current.length() > 0) {
                boolean percent = c == '%';
                tokens.add(percent ? current + "%" : current.toString());
                current.setLength(0);
            }
        }
        if (current.length() > 0) {
            tokens.add(current.toString());
        }
        return tokens;
    }

    private BigDecimal parse(String token) {
        if (token == null || token.isBlank() || token.chars().filter(ch -> ch == '.').count() > 1) {
            return null;
        }
        String normalized = token.replace(",", "").replace("%", "");
        try {
            return new BigDecimal(normalized);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
