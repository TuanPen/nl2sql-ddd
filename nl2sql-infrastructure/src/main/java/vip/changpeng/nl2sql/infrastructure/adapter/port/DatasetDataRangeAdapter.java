package vip.changpeng.nl2sql.infrastructure.adapter.port;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import vip.changpeng.nl2sql.domain.datasource.adapter.port.IDatasetDataRangePort;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasetRepository;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.infrastructure.gateway.JdbcDataSourceRegistry;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 数据时间范围的实现：重建索引时按时间列求 MIN/MAX，写回 dataset 表并缓存。 */
@Component
public class DatasetDataRangeAdapter implements IDatasetDataRangePort {

    private static final Logger log = LoggerFactory.getLogger(DatasetDataRangeAdapter.class);

    /** 单条 MIN/MAX 查询的超时。 */
    private static final int PROBE_TIMEOUT_SECONDS = 8;

    private final DataSource platformDataSource;

    private final IDatasetRepository datasetRepository;

    private final IDatasourceRepository datasourceRepository;

    private final JdbcDataSourceRegistry poolRegistry;

    /** 进程内缓存：datasetCode → 范围。 */
    private final Map<String, Range> cache = new ConcurrentHashMap<>();

    /** 列名 → 所属表（同一域内）。 */
    private final Map<String, String> columnTableCache = new ConcurrentHashMap<>();

    public DatasetDataRangeAdapter(DataSource platformDataSource,
                                   IDatasetRepository datasetRepository,
                                   IDatasourceRepository datasourceRepository,
                                   JdbcDataSourceRegistry poolRegistry) {
        this.platformDataSource = platformDataSource;
        this.datasetRepository = datasetRepository;
        this.datasourceRepository = datasourceRepository;
        this.poolRegistry = poolRegistry;
    }

    @Override
    public Range cached(String datasetCode) {
        if (datasetCode == null || datasetCode.isBlank()) {
            return Range.unknown();
        }
        Range hit = cache.get(datasetCode);
        if (hit != null) {
            return hit;
        }
        Range loaded = loadFromDb(datasetCode);
        cache.put(datasetCode, loaded);
        return loaded;
    }

    @Override
    public Range refresh(String datasetCode, Long tenantId, List<String> timeColumns) {
        if (datasetCode == null || datasetCode.isBlank()) {
            return Range.unknown();
        }
        Range range = Range.unknown();
        if (timeColumns != null && !timeColumns.isEmpty()) {
            range = probe(datasetCode, timeColumns);
        } else {
            // 清单为空是常见情形（指标都没配 defaultTimeCol），要说清是哪一种空
            log.info("数据时间范围: dataset={} 没有可用的时间列（指标未配 defaultTimeCol），跳过探测",
                    datasetCode);
        }
        persist(datasetCode, range);
        cache.put(datasetCode, range);
        log.info("数据时间范围: dataset={} from={} to={}",
                datasetCode, range.getFrom(), range.getTo());
        return range;
    }

    /** 从平台库读回（重启后第一次问答会走这里） */
    private Range loadFromDb(String datasetCode) {
        try (Connection c = platformDataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT data_from, data_to FROM dataset WHERE code = ?")) {
            ps.setString(1, datasetCode);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Range.unknown();
                }
                java.sql.Date from = rs.getDate(1);
                java.sql.Date to = rs.getDate(2);
                return Range.of(from == null ? null : from.toLocalDate(),
                        to == null ? null : to.toLocalDate());
            }
        } catch (SQLException e) {
            // 读不到不算错误：退化成"未知"，上层就不下发这一行
            log.debug("读取数据时间范围失败: dataset={} err={}", datasetCode, e.getMessage());
            return Range.unknown();
        }
    }

    /** 连业务库，对每个时间列求 MIN/MAX，取全局最小/最大。 */
    private Range probe(String datasetCode, List<String> timeColumns) {
        DatasetEntity dataset = datasetRepository.findByCode(datasetCode);
        if (dataset == null) {
            return Range.unknown();
        }
        DatasourceEntity datasource = datasourceRepository.findById(dataset.getDatasourceId());
        if (datasource == null) {
            log.warn("探测时间范围: 数据源不存在 dataset={} dsId={}",
                    datasetCode, dataset.getDatasourceId());
            return Range.unknown();
        }
        LocalDate min = null;
        LocalDate max = null;
        try (Connection c = poolRegistry.dataSourceOf(datasource).getConnection()) {
            for (String qualified : timeColumns) {
                // 传进来的可能是「表.列」，也可能只是「列」（指标的 defaultTimeCol 通常只写列名）。
                String table = tableOf(qualified);
                String column = columnOf(qualified);
                if (table.equals(column)) {
                    // 没有表名部分：从语义层的时间列所属表推断
                    table = tableOfTimeColumn(datasetCode, column);
                }
                if (table == null) {
                    log.warn("探测时间范围: 无法确定列 {}.{} 所属表，跳过", datasetCode, column);
                    continue;
                }
                String sql = "SELECT MIN(" + column + "), MAX(" + column + ") FROM " + table;
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setQueryTimeout(PROBE_TIMEOUT_SECONDS);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            continue;
                        }
                        LocalDate lo = toLocalDate(rs.getObject(1));
                        LocalDate hi = toLocalDate(rs.getObject(2));
                        if (lo != null && (min == null || lo.isBefore(min))) {
                            min = lo;
                        }
                        if (hi != null && (max == null || hi.isAfter(max))) {
                            max = hi;
                        }
                    }
                } catch (SQLException e) {
                    // 单列失败（列不存在/类型不能比较）跳过，不让整次探测失败
                    log.debug("探测时间列失败: {} err={}", qualified, e.getMessage());
                }
            }
        } catch (SQLException e) {
            log.warn("连接业务库探测时间范围失败: dataset={} err={}", datasetCode, e.getMessage());
            return Range.unknown();
        }
        return Range.of(min, max);
    }

    /** 「schema.table.column」或「table.column」→ 表部分；没有点时返回原串 */
    private static String tableOf(String qualified) {
        int mark = qualified == null ? -1 : qualified.lastIndexOf('.');
        return mark <= 0 ? qualified : qualified.substring(0, mark);
    }

    /** 「表.列」→ 列部分 */
    private static String columnOf(String qualified) {
        int mark = qualified == null ? -1 : qualified.lastIndexOf('.');
        return mark < 0 ? qualified : qualified.substring(mark + 1);
    }

    /** 按列名反查它属于哪张表（只在 catalog 里找一次，缓存）。 */
    private String tableOfTimeColumn(String datasetCode, String column) {
        String key = datasetCode + "#" + column;
        String cached = columnTableCache.get(key);
        if (cached != null) {
            return cached.isEmpty() ? null : cached;
        }
        String found = "";
        try (Connection c = platformDataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT table_name FROM meta_column WHERE dataset_id = ? AND name = ? "
                             + "AND (role = 'TIME' OR role IS NULL) LIMIT 1")) {
            ps.setString(1, datasetCode);
            ps.setString(2, column);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    found = rs.getString(1);
                }
            }
        } catch (SQLException e) {
            log.debug("反查时间列所属表失败: {} err={}", key, e.getMessage());
        }
        columnTableCache.put(key, found);
        return found.isEmpty() ? null : found;
    }

    private void persist(String datasetCode, Range range) {
        try (Connection c = platformDataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE dataset SET data_from = ?, data_to = ?, updated_at = now() "
                             + "WHERE code = ?")) {
            if (range.known()) {
                ps.setDate(1, java.sql.Date.valueOf(range.getFrom()));
                ps.setDate(2, java.sql.Date.valueOf(range.getTo()));
            } else {
                ps.setNull(1, java.sql.Types.DATE);
                ps.setNull(2, java.sql.Types.DATE);
            }
            ps.setString(3, datasetCode);
            ps.executeUpdate();
        } catch (SQLException e) {
            log.warn("写入数据时间范围失败: dataset={} err={}", datasetCode, e.getMessage());
        }
    }

    private static LocalDate toLocalDate(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof java.sql.Date d) {
            return d.toLocalDate();
        }
        if (v instanceof java.sql.Timestamp t) {
            return t.toLocalDateTime().toLocalDate();
        }
        if (v instanceof LocalDate d) {
            return d;
        }
        // 时间列存成字符串的库：只取前 10 位当日期，解析不了就当没有
        String s = String.valueOf(v).trim();
        if (s.length() >= 10) {
            try {
                return LocalDate.parse(s.substring(0, 10));
            } catch (RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }
}
