package vip.changpeng.nl2sql.domain.datasource.adapter.port;

import java.time.LocalDate;

/** 数据集的数据时间范围（业务库真实覆盖哪一段）。 */
public interface IDatasetDataRangePort {

    /** 读缓存的范围（不查业务库）。 */
    Range cached(String datasetCode);

    /** 重新计算并写回。 */
    Range refresh(String datasetCode, Long tenantId, java.util.List<String> timeColumns);

    /** 一段日期范围。 */
    final class Range {

        private static final Range UNKNOWN = new Range(null, null);

        private final LocalDate from;

        private final LocalDate to;

        public Range(LocalDate from, LocalDate to) {
            this.from = from;
            this.to = to;
        }

        public static Range unknown() {
            return UNKNOWN;
        }

        public static Range of(LocalDate from, LocalDate to) {
            return from == null || to == null ? UNKNOWN : new Range(from, to);
        }

        public LocalDate getFrom() {
            return from;
        }

        public LocalDate getTo() {
            return to;
        }

        public boolean known() {
            return from != null && to != null;
        }
    }
}
