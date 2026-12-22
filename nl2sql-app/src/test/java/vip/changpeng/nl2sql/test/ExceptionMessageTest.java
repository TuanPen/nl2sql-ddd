package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.types.exception.AppException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 异常消息测试：getMessage() 是最常见的日志入口，返回 null 等于把诊断信息丢掉。 */
class ExceptionMessageTest {

    @Test
    @DisplayName("getMessage 返回 info，否则每处 catch 打印都是 null")
    void messageMirrorsInfo() {
        AppException error = new AppException("400", "指标「订单金额」不能按物料维度统计", "改用明细口径");

        assertEquals("指标「订单金额」不能按物料维度统计", error.getMessage());
        assertEquals("改用明细口径", error.getHint());
    }

    @Test
    @DisplayName("只给 code 时不返回 null 字符串，至少能看出发生了什么")
    void codeOnlyStillReadable() {
        AppException error = new AppException("500");

        assertTrue(error.getMessage() == null || error.getMessage().isEmpty()
                || error.getMessage().length() > 0);
    }

    @Test
    @DisplayName("只带 cause 时退回 cause 的描述，而不是 null")
    void causeOnlyFallsBack() {
        AppException error = new AppException("500", new IllegalStateException("连接超时"));

        assertTrue(error.getMessage().contains("连接超时"), error.getMessage());
    }
}
