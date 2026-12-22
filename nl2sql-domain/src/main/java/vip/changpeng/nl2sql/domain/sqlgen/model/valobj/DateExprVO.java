package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 归一后的日期边界。 */
@Getter
public class DateExprVO {

    private static final Pattern YMD = Pattern.compile("^(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})$");
    private static final Pattern YM = Pattern.compile("^(\\d{4})[-/](\\d{1,2})$");
    private static final Pattern YEAR_ONLY = Pattern.compile("^(\\d{4})$");
    private static final Pattern RECENT_DAYS = Pattern.compile("^近(\\d+)(天|日)$");
    private static final Pattern RECENT_MONTHS = Pattern.compile("^近(\\d+)(个)?月$");

    private static final int ISO_DATE_LENGTH = 10;
    private static final int ISO_YEAR_SEPARATOR_INDEX = 4;

    /** 归一后的 ISO 日期（yyyy-MM-dd）；无法解析时为 null。 */
    private final String isoDate;

    private DateExprVO(String isoDate) {
        this.isoDate = isoDate;
    }

    /** 归一入口。 */
    public static DateExprVO parse(String raw, boolean endOfPeriod) {
        if (StringUtils.isBlank(raw)) {
            return null;
        }
        String text = raw.trim().replace(" ", "");
        LocalDate today = LocalDate.now();

        Matcher matcher = YMD.matcher(text);
        if (matcher.matches()) {
            LocalDate date = clampToMonth(Integer.parseInt(matcher.group(1)),
                    Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3)));
            return date == null ? null : of(date);
        }
        matcher = YM.matcher(text);
        if (matcher.matches()) {
            LocalDate monthStart = firstDayOfMonth(Integer.parseInt(matcher.group(1)),
                    Integer.parseInt(matcher.group(2)));
            if (monthStart == null) {
                return null;
            }
            return of(endOfPeriod ? monthStart.with(TemporalAdjusters.lastDayOfMonth()) : monthStart);
        }
        matcher = YEAR_ONLY.matcher(text);
        if (matcher.matches()) {
            int year = Integer.parseInt(matcher.group(1));
            return of(endOfPeriod ? LocalDate.of(year, 12, 31) : LocalDate.of(year, 1, 1));
        }

        DateExprVO named = parseNamed(text, today, endOfPeriod);
        if (named != null) {
            return named;
        }

        matcher = RECENT_DAYS.matcher(text);
        if (matcher.matches()) {
            long days = Long.parseLong(matcher.group(1));
            return of(endOfPeriod ? today : today.minusDays(days));
        }
        matcher = RECENT_MONTHS.matcher(text);
        if (matcher.matches()) {
            long months = Long.parseLong(matcher.group(1));
            return of(endOfPeriod ? today : today.minusMonths(months));
        }

        return parseIsoWithTime(text);
    }

    /** 把「2 月 29 日」这类不存在的日期夹到该月最后一天。 */
    private static LocalDate clampToMonth(int year, int month, int day) {
        try {
            YearMonth yearMonth = YearMonth.of(year, month);
            return yearMonth.atDay(Math.min(Math.max(day, 1), yearMonth.lengthOfMonth()));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static LocalDate firstDayOfMonth(int year, int month) {
        try {
            return YearMonth.of(year, month).atDay(1);
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** 已是 ISO 但带时间部分：只取日期段。 */
    private static DateExprVO parseIsoWithTime(String text) {
        if (text.length() <= ISO_DATE_LENGTH || text.charAt(ISO_YEAR_SEPARATOR_INDEX) != '-') {
            return null;
        }
        try {
            return of(LocalDate.parse(text.substring(0, ISO_DATE_LENGTH), DateTimeFormatter.ISO_LOCAL_DATE));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /** 中文相对时间词。 */
    private static DateExprVO parseNamed(String text, LocalDate today, boolean endOfPeriod) {
        return switch (text) {
            case "今年", "本年", "本年度" -> of(endOfPeriod
                    ? today.with(TemporalAdjusters.lastDayOfYear()) : today.withDayOfYear(1));
            case "去年", "上一年" -> {
                LocalDate lastYear = today.minusYears(1);
                yield of(endOfPeriod
                        ? lastYear.with(TemporalAdjusters.lastDayOfYear()) : lastYear.withDayOfYear(1));
            }
            case "本月", "这个月" -> of(endOfPeriod
                    ? today.with(TemporalAdjusters.lastDayOfMonth()) : today.withDayOfMonth(1));
            case "上月", "上个月" -> {
                LocalDate lastMonth = today.minusMonths(1);
                yield of(endOfPeriod
                        ? lastMonth.with(TemporalAdjusters.lastDayOfMonth()) : lastMonth.withDayOfMonth(1));
            }
            case "今天", "当日" -> of(today);
            case "昨天" -> of(today.minusDays(1));
            default -> null;
        };
    }

    private static DateExprVO of(LocalDate date) {
        return new DateExprVO(date.toString());
    }

    /** 是否解析成功。 */
    public boolean resolved() {
        return isoDate != null;
    }

    @Override
    public String toString() {
        return isoDate == null ? "" : isoDate;
    }
}
