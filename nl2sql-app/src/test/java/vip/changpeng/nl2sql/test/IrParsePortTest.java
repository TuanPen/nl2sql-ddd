package vip.changpeng.nl2sql.test;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrParseResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;
import vip.changpeng.nl2sql.infrastructure.adapter.port.JacksonIrParsePort;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** IR 解析测试。 */
class IrParsePortTest {

    private final JacksonIrParsePort port = new JacksonIrParsePort(new ObjectMapper());

    @Test
    @DisplayName("标准 JSON 直接解析，指标与时间范围落到 IR")
    void parsesPlainJson() {
        IrParseResultVO result = port.parse("""
                {"metric":"order_amount","dimensions":[{"field":"t_order.status"}],
                 "filters":[],"timeRange":{"field":"t_order.created_at","from":"2026-02-01","to":"2026-02-28"},
                 "orderBy":"DESC","limit":10}
                """);

        assertTrue(result.hasIr(), result.getError());
        QueryIRVO ir = result.getIr();
        assertEquals("order_amount", ir.getMetrics().get(0).getCode());
        assertEquals("2026-02-01", ir.getTimeRange().getFrom());
        assertEquals(10, ir.getLimit());
    }

    @Test
    @DisplayName("剥掉 ```json 代码块与前后说明文字，这是最常见的两种脏输出")
    void stripsFenceAndProse() {
        IrParseResultVO fenced = port.parse("""
                好的，我来分析一下。
                ```json
                {"metric":"order_amount","limit":5}
                ```
                以上。
                """);

        assertTrue(fenced.hasIr(), fenced.getError());
        assertEquals(5, fenced.getIr().getLimit());
    }

    @Test
    @DisplayName("unsupported 判为拒答：这与解析失败是两件事，前者要原样转告用户")
    void unsupportedIsRefusal() {
        IrParseResultVO result = port.parse("{\"unsupported\":\"语义层里没有退款率这个指标\"}");

        assertTrue(result.refused());
        assertFalse(result.hasIr());
        assertFalse(result.failed());
        assertEquals("语义层里没有退款率这个指标", result.getUnsupported());
    }

    @Test
    @DisplayName("非 JSON 判为解析失败，并把原文带回去供自愈回灌")
    void nonJsonIsFailure() {
        IrParseResultVO result = port.parse("抱歉，我无法回答这个问题。");

        assertTrue(result.failed());
        assertNull(result.getIr());
        assertNotNull(result.getError());
        assertTrue(result.getRaw().contains("抱歉"), "原文必须带回去，否则自愈时模型不知道自己写了什么");
    }

    @Test
    @DisplayName("未知字段忽略：模型偶尔多写一个键，为它整条失败不值得")
    void unknownFieldsAreIgnored() {
        IrParseResultVO result = port.parse("{\"metric\":\"order_amount\",\"notes\":\"我加了注释\"}");

        assertTrue(result.hasIr(), result.getError());
    }

    @Test
    @DisplayName("post / ratioOf 这类派生结构要能完整落地，否则派生列静默丢失")
    void derivesPostAndRatio() {
        IrParseResultVO result = port.parse("""
                {"metrics":[
                  {"code":"order_amount"},
                  {"code":"order_amount_mom","post":{"op":"MOM","of":"order_amount"}},
                  {"code":"aov","ratioOf":["order_amount","order_count"]}],
                 "dimensions":[{"field":"t_order.created_at","grain":"MONTH"}]}
                """);

        assertTrue(result.hasIr(), result.getError());
        QueryIRVO ir = result.getIr();
        assertEquals(3, ir.getMetrics().size());
        assertEquals("MOM", ir.getMetrics().get(1).getPost().getOp());
        assertEquals("order_amount", ir.getMetrics().get(1).getPost().getOf());
        assertEquals(2, ir.getMetrics().get(2).getRatioOf().size());
        assertEquals("MONTH", ir.getDimensions().get(0).getGrain());
    }

    @Test
    @DisplayName("空输出判为解析失败，不抛异常")
    void blankInputFails() {
        assertTrue(port.parse("").failed());
        assertTrue(port.parse(null).failed());
    }
}
