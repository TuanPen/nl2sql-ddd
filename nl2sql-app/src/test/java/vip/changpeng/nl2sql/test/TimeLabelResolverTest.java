package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeLabelResolver;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 时间标签 → 时间区间 的解析。 */
class TimeLabelResolverTest {

    @Test
    @DisplayName("月：2026-01 → 整月闭区间")
    void month() {
        TimeLabelResolver.Range r = TimeLabelResolver.resolve("MONTH", "2026-01");
        assertNotNull(r);
        assertEquals(LocalDate.of(2026, 1, 1), r.getFrom());
        // 1 月 31 天，2 月 28 天（2026 非闰年）—— 边界必须按真实日历算，不能固定加 30 天
        assertEquals(LocalDate.of(2026, 1, 31), r.getTo());
    }

    @Test
    @DisplayName("月：2 月按真实天数（闰年 29、平年 28）")
    void monthFebruary() {
        assertEquals(LocalDate.of(2026, 2, 28),
                TimeLabelResolver.resolve("MONTH", "2026-02").getTo());
        assertEquals(LocalDate.of(2028, 2, 29),
                TimeLabelResolver.resolve("MONTH", "2028-02").getTo());
    }

    @Test
    @DisplayName("月：兼容不补零与斜杠写法")
    void monthVariants() {
        assertEquals(LocalDate.of(2026, 3, 31),
                TimeLabelResolver.resolve("MONTH", "2026-3").getTo());
        assertEquals(LocalDate.of(2026, 3, 31),
                TimeLabelResolver.resolve("MONTH", "2026/03").getTo());
    }

    @Test
    @DisplayName("年：2026 → 全年")
    void year() {
        TimeLabelResolver.Range r = TimeLabelResolver.resolve("YEAR", "2026");
        assertEquals(LocalDate.of(2026, 1, 1), r.getFrom());
        assertEquals(LocalDate.of(2026, 12, 31), r.getTo());
    }

    @Test
    @DisplayName("季：Q1~Q4 各自覆盖三个月")
    void quarter() {
        assertEquals(LocalDate.of(2026, 1, 1), TimeLabelResolver.resolve("QUARTER", "2026-Q1").getFrom());
        assertEquals(LocalDate.of(2026, 3, 31), TimeLabelResolver.resolve("QUARTER", "2026-Q1").getTo());
        assertEquals(LocalDate.of(2026, 4, 1), TimeLabelResolver.resolve("QUARTER", "2026-Q2").getFrom());
        assertEquals(LocalDate.of(2026, 6, 30), TimeLabelResolver.resolve("QUARTER", "2026-Q2").getTo());
        assertEquals(LocalDate.of(2026, 12, 31), TimeLabelResolver.resolve("QUARTER", "2026-Q4").getTo());
    }

    @Test
    @DisplayName("季：兼容 2026Q1 无横线写法")
    void quarterNoDash() {
        assertEquals(LocalDate.of(2026, 3, 31),
                TimeLabelResolver.resolve("QUARTER", "2026Q1").getTo());
    }

    @Test
    @DisplayName("日：单日区间，兼容带时分秒")
    void day() {
        TimeLabelResolver.Range r = TimeLabelResolver.resolve("DAY", "2026-01-15");
        assertEquals(LocalDate.of(2026, 1, 15), r.getFrom());
        assertEquals(LocalDate.of(2026, 1, 15), r.getTo());

        // 有些驱动会把 date 列读成 "2026-01-15 00:00:00"
        TimeLabelResolver.Range withTime =
                TimeLabelResolver.resolve("DAY", "2026-01-15 00:00:00");
        assertNotNull(withTime);
        assertEquals(LocalDate.of(2026, 1, 15), withTime.getFrom());
    }

    @Test
    @DisplayName("周：2026-W01 是周一到周日（ISO 周）")
    void week() {
        TimeLabelResolver.Range r = TimeLabelResolver.resolve("WEEK", "2026-W01");
        assertNotNull(r);
        // ISO 周：周一为一周之始，2026-01-01 是周四 → 该周从 2025-12-29 起
        assertEquals(LocalDate.of(2025, 12, 29), r.getFrom());
        assertEquals(LocalDate.of(2026, 1, 4), r.getTo());
        assertEquals(7, r.getTo().toEpochDay() - r.getFrom().toEpochDay() + 1, "一周必须是 7 天");
    }

    @Test
    @DisplayName("解析不了就返回 null，不能猜")
    void unresolvable() {
        // 粒度不认识
        assertNull(TimeLabelResolver.resolve("FORTNIGHT", "2026-01"));
        // 标签是空/形态不对
        assertNull(TimeLabelResolver.resolve("MONTH", ""));
        assertNull(TimeLabelResolver.resolve("MONTH", "2026"));
        assertNull(TimeLabelResolver.resolve("MONTH", "abc"));
        // 非法月份
        assertNull(TimeLabelResolver.resolve("MONTH", "2026-13"));
        // 非法季度
        assertNull(TimeLabelResolver.resolve("QUARTER", "2026-Q5"));
        // 粒度为空
        assertNull(TimeLabelResolver.resolve(null, "2026-01"));
    }

    @Test
    @DisplayName("区间闭口且首尾相接：相邻两个月不重叠、不断档")
    void adjacentMonthsAreContiguous() {
        TimeLabelResolver.Range jan = TimeLabelResolver.resolve("MONTH", "2026-01");
        TimeLabelResolver.Range feb = TimeLabelResolver.resolve("MONTH", "2026-02");
        // 1 月最后一天 + 1 天 == 2 月第一天。
        assertEquals(jan.getTo().plusDays(1), feb.getFrom());
    }
}
