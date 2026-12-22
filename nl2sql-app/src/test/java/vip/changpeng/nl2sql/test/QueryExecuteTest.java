package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IQueryExecutePort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryErrorEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryOptionsVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 执行网关：对真实 erp 库跑 SQL。 */
@SpringBootTest
class QueryExecuteTest {

    /** docs/37 Q01：2026 年销售总额 */
    private static final String EXPECTED_YEAR_SALES = "29095891.46";

    @Autowired
    private IQueryExecutePort queryExecutePort;

    @Autowired
    private IDatasourceRepository datasourceRepository;

    private DatasourceEntity erp() {
        DatasourceEntity datasource = datasourceRepository.findByCode("erp");
        assertNotNull(datasource, "erp 数据源不存在");
        return datasource;
    }

    @Test
    @DisplayName("聚合查询：数值与标准答案逐位一致，BigDecimal 不转 double")
    void aggregateMatchesGoldenValue() {
        QueryResultVO result = queryExecutePort.execute(erp(),
                "select round(sum(total_amount), 2) as v from sd_sales_order where year(order_date) = :p0",
                Map.of("p0", 2026), QueryOptionsVO.defaults());

        assertEquals(1, result.rowCount());
        assertEquals("v", result.getColumns().get(0), "应取列别名，而不是 sum(...) 原表达式");
        Object value = result.value(0, "v");
        // 必须是 BigDecimal：转成 double 再格式化的末位可能漂一个数
        BigDecimal amount = assertInstanceOf(BigDecimal.class, value, "金额必须保持 BigDecimal");
        assertEquals(0, new BigDecimal(EXPECTED_YEAR_SALES).compareTo(amount),
                "实际值 " + amount.toPlainString() + " 与 docs/37 标准答案不一致");
        assertFalse(result.isTruncated());
    }

    @Test
    @DisplayName("命名参数按出现顺序绑定，值不参与字符串拼接")
    void bindsNamedParameters() {
        // docs/37 Q03：已发货（order_status=4）280 张
        QueryResultVO result = queryExecutePort.execute(erp(),
                "select count(*) as c from sd_sales_order where order_status = :p0",
                Map.of("p0", "4"), QueryOptionsVO.defaults());

        assertEquals(1, result.rowCount());
        assertEquals(280L, ((Number) result.value(0, "c")).longValue());
    }

    @Test
    @DisplayName("同一参数出现两次也能正确绑定")
    void bindsRepeatedParameter() {
        // 同一个 :p0 出现两次：按名称排序绑定会错位，按出现顺序才对
        QueryResultVO result = queryExecutePort.execute(erp(),
                "select count(*) as c from sd_sales_order "
                        + "where order_status = :p0 or order_status = :p0",
                Map.of("p0", "4"), QueryOptionsVO.defaults());

        assertEquals(1, result.rowCount());
        assertEquals(280L, ((Number) result.value(0, "c")).longValue());
    }

    @Test
    @DisplayName("超过行数上限即截断并标记，不能把截断结果当全集")
    void marksTruncatedWhenExceedingMaxRows() {
        QueryResultVO result = queryExecutePort.execute(erp(),
                "select order_no from sd_sales_order",
                null, QueryOptionsVO.builder().maxRows(2).build());

        assertEquals(2, result.rowCount());
        assertTrue(result.isTruncated(), "取了三行才发现超限，必须标记截断");
    }

    @Test
    @DisplayName("正好等于上限时不算截断：否则用户会以为数据不全")
    void notTruncatedWhenExactlyAtLimit() {
        QueryResultVO result = queryExecutePort.execute(erp(),
                "select order_no from sd_sales_order limit 2",
                null, QueryOptionsVO.builder().maxRows(2).build());

        assertEquals(2, result.rowCount());
        assertFalse(result.isTruncated());
    }

    @Test
    @DisplayName("表不存在归类为 syntax，并给出可执行的修复建议")
    void classifiesUnknownTableAsSyntax() {
        AppException error = assertThrows(AppException.class, () -> queryExecutePort.execute(erp(),
                "select * from not_exists_table_xyz", null, QueryOptionsVO.defaults()));

        assertEquals(QueryErrorEnumVO.SYNTAX.getCode(), error.getCode());
        assertTrue(error.getHint().contains("可用字段"), "自愈要靠 hint 知道往哪改");
        assertTrue(QueryErrorEnumVO.of(error.getCode()).isRepairable(),
                "语法类错误值得回灌模型再修一次");
    }

    @Test
    @DisplayName("非查询语句执行不出去：驱动层就拒绝，归类为可修的 syntax")
    void rejectsNonQueryStatement() {
        AppException error = assertThrows(AppException.class, () -> queryExecutePort.execute(erp(),
                "update sd_sales_order set remark = 'x' where 1 = 0", null, QueryOptionsVO.defaults()));

        // 实测 SQLState=S1009：executeQuery 不接受 DML，请求没到服务器更没到只读检查。
        assertEquals(QueryErrorEnumVO.SYNTAX.getCode(), error.getCode());
        assertTrue(error.getHint().contains("只能执行 SELECT"), "要告诉模型该往哪改");
    }

    @Test
    @DisplayName("慢查询超时归类为 timeout，而不是通用失败")
    void classifiesTimeout() {
        AppException error = assertThrows(AppException.class, () -> queryExecutePort.execute(erp(),
                "select sleep(3)", null, QueryOptionsVO.builder().queryTimeoutSeconds(1).build()));

        assertEquals(QueryErrorEnumVO.TIMEOUT.getCode(), error.getCode(),
                "超时必须单独归类：它和语法错误的处理方式完全不同");
    }
}
