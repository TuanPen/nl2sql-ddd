package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import org.apache.commons.lang3.StringUtils;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.WeekFields;
import java.util.Locale;

/** 把「时间维度的结果标签」还原成时间区间。 */
public final class TimeLabelResolver {

    private TimeLabelResolver() {
    }

    /** 区间结果。 */
    public static final class Range {

        private final LocalDate from;

        private final LocalDate to;

        Range(LocalDate from, LocalDate to) {
            this.from = from;
            this.to = to;
        }

        public LocalDate getFrom() {
            return from;
        }

        public LocalDate getTo() {
            return to;
        }

        @Override
        public String toString() {
            return from + " ~ " + to;
        }
    }

    /** 按粒度解析标签。 */
    public static Range resolve(String grainCode, String label) {
        TimeGrainEnumVO grain = TimeGrainEnumVO.getByCode(grainCode);
        if (grain == null || StringUtils.isBlank(label)) {
            return null;
        }
        String text = label.trim();
        try {
            switch (grain) {
                case YEAR:
                    return year(text);
                case QUARTER:
                    return quarter(text);
                case MONTH:
                    return month(text);
                case WEEK:
                    return week(text);
                case DAY:
                    return day(text);
                default:
                    return null;
            }
        } catch (DateTimeParseException | NumberFormatException e) {
            return null;
        }
    }

    private static Range year(String text) {
        // 只取前 4 位：兼容 "2026" 与 "2026年"
        if (text.length() < 4) {
            return null;
        }
        int y = Integer.parseInt(text.substring(0, 4));
        LocalDate from = LocalDate.of(y, 1, 1);
        return new Range(from, from.withMonth(12).withDayOfMonth(31));
    }

    private static Range quarter(String text) {
        // 兼容 2026-Q1 / 2026Q1 / 2026-q1
        String normalized = text.toUpperCase(Locale.ROOT).replace("-Q", "Q").replace(" ", "");
        int qIdx = normalized.indexOf('Q');
        if (qIdx < 4 || qIdx + 1 >= normalized.length()) {
            return null;
        }
        int y = Integer.parseInt(normalized.substring(0, 4));
        int q = Integer.parseInt(normalized.substring(qIdx + 1, qIdx + 2));
        if (q < 1 || q > 4) {
            return null;
        }
        int startMonth = (q - 1) * 3 + 1;
        LocalDate from = LocalDate.of(y, startMonth, 1);
        LocalDate to = YearMonth.of(y, startMonth + 2).atEndOfMonth();
        return new Range(from, to);
    }

    private static Range month(String text) {
        // 兼容 2026-01 / 2026-1 / 2026/01 不能假设月份补零：substring(5, 7) 在 "2026-3" 上会取到 "3" 之后越界。
        String normalized = text.replace('/', '-').trim();
        String[] parts = normalized.split("-");
        if (parts.length < 2) {
            return null;
        }
        int y = Integer.parseInt(parts[0].trim());
        int m = Integer.parseInt(parts[1].trim());
        if (m < 1 || m > 12) {
            return null;
        }
        YearMonth ym = YearMonth.of(y, m);
        return new Range(ym.atDay(1), ym.atEndOfMonth());
    }

    private static Range week(String text) {
        // 兼容 2026-W03 / 2026W03
        String normalized = text.toUpperCase(Locale.ROOT).replace("-W", "W").replace(" ", "");
        int wIdx = normalized.indexOf('W');
        if (wIdx < 4) {
            return null;
        }
        int y = Integer.parseInt(normalized.substring(0, 4));
        int w = Integer.parseInt(normalized.substring(wIdx + 1));
        // ISO 周：周一为一周之始
        WeekFields wf = WeekFields.ISO;
        LocalDate anyInWeek = LocalDate.of(y, 1, 4)
                .with(wf.weekOfWeekBasedYear(), w)
                .with(wf.dayOfWeek(), 1);
        return new Range(anyInWeek, anyInWeek.plusDays(6));
    }

    private static Range day(String text) {
        // 兼容 2026-01-15 / 2026-01-15 00:00:00
        String head = text.length() > 10 ? text.substring(0, 10) : text;
        LocalDate d = LocalDate.parse(head, DateTimeFormatter.ISO_LOCAL_DATE);
        return new Range(d, d);
    }
}
