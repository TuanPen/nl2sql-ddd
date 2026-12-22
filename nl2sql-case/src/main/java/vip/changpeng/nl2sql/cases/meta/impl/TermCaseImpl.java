package vip.changpeng.nl2sql.cases.meta.impl;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.admin.MetaSnapshotDTO;
import vip.changpeng.nl2sql.api.dto.admin.TermBatchAckDTO;
import vip.changpeng.nl2sql.api.dto.admin.TermBatchRequestDTO;
import vip.changpeng.nl2sql.api.dto.admin.TermRequestDTO;
import vip.changpeng.nl2sql.api.dto.admin.TermViewDTO;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.meta.IMetaSnapshotCase;
import vip.changpeng.nl2sql.cases.meta.ITermCase;
import vip.changpeng.nl2sql.cases.support.DatasetGuard;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.types.common.Identifiers;
import vip.changpeng.nl2sql.types.exception.AppException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 业务词典的读写。 */
@Slf4j
@Service
public class TermCaseImpl implements ITermCase {

    /** 与旧工程一致：单批上限 500，防止一次粘贴把连接占满 */
    private static final int MAX_BATCH = 500;

    private static final Set<String> TARGET_TYPES = Set.of("TABLE", "COLUMN", "METRIC");

    private static final Set<String> KINDS = Set.of("SYNONYM", "ABBR", "DIALECT", "MISTAKE");

    private static final String SELECT_COLUMNS =
            "id, term, target_type, target_ref, kind, note, enabled";

    private static final String UPSERT =
            "INSERT INTO meta_term (dataset_id, tenant_id, term, target_type, target_ref, "
                    + "kind, note, enabled, updated_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, now()) "
                    + "ON CONFLICT (dataset_id, target_type, target_ref, term) DO UPDATE SET "
                    + "kind = EXCLUDED.kind, note = EXCLUDED.note, enabled = EXCLUDED.enabled, "
                    + "tenant_id = EXCLUDED.tenant_id, updated_at = now()";

    private final DataSource dataSource;

    private final DatasetGuard datasetGuard;

    private final IMetaSnapshotCase snapshotCase;

    public TermCaseImpl(DataSource dataSource, DatasetGuard datasetGuard,
                        IMetaSnapshotCase snapshotCase) {
        this.dataSource = dataSource;
        this.datasetGuard = datasetGuard;
        this.snapshotCase = snapshotCase;
    }

    // 读

    @Override
    public List<TermViewDTO> list(String datasetCode, Long actingTenantId) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        MetaSnapshotDTO snap = snapshotCase.load(dataset.getCode(), actingTenantId);
        List<TermViewDTO> rows = new ArrayList<>();
        String sql = "SELECT " + SELECT_COLUMNS + " FROM meta_term "
                + "WHERE dataset_id = ? AND tenant_id = ? "
                + "ORDER BY length(term) DESC, term, target_type, target_ref";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            bindOwner(ps, 1, dataset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String ref = rs.getString("target_ref");
                    String type = rs.getString("target_type");
                    rows.add(TermViewDTO.builder()
                            .id(rs.getLong("id"))
                            .term(rs.getString("term"))
                            .targetType(type)
                            .targetRef(ref)
                            .targetLabel(labelOf(type, ref, snap))
                            .kind(rs.getString("kind"))
                            .note(rs.getString("note"))
                            .enabled(rs.getBoolean("enabled"))
                            .build());
                }
            }
        } catch (SQLException e) {
            throw failure("读取业务词典失败", e);
        }
        return rows;
    }

    // 写

    @Override
    public TermViewDTO save(String datasetCode, Long actingTenantId, TermRequestDTO request) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        MetaSnapshotDTO snap = snapshotCase.load(dataset.getCode(), actingTenantId);
        TermRequestDTO normalized = prepare(request, snap, 0, null);
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(UPSERT)) {
            bindUpsert(ps, dataset, normalized);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw failure("保存业务词典失败", e);
        }
        return TermViewDTO.builder()
                .term(normalized.getTerm())
                .targetType(normalized.getTargetType())
                .targetRef(normalized.getTargetRef())
                .targetLabel(labelOf(normalized.getTargetType(), normalized.getTargetRef(), snap))
                .kind(normalized.getKind())
                .note(normalized.getNote())
                .enabled(normalized.getEnabled())
                .build();
    }

    @Override
    public TermBatchAckDTO saveBatch(String datasetCode, Long actingTenantId,
                                     TermBatchRequestDTO batch) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        List<TermRequestDTO> items = batch == null ? null : batch.getItems();
        if (items == null || items.isEmpty()) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "批量导入没有内容", "至少提交一条词条");
        }
        if (items.size() > MAX_BATCH) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "单批最多 " + MAX_BATCH + " 条，当前 " + items.size() + " 条",
                    "拆成几批分别导入");
        }

        MetaSnapshotDTO snap = snapshotCase.load(dataset.getCode(), actingTenantId);
        List<TermRequestDTO> accepted = new ArrayList<>();
        List<TermBatchAckDTO.Error> errors = new ArrayList<>();
        // 批内自然键去重：同一批里重复的行不该静默覆盖两次，overwritten 会被算虚
        Map<String, Integer> inBatch = new LinkedHashMap<>();
        for (int i = 0; i < items.size(); i++) {
            TermRequestDTO req = items.get(i);
            String rawTerm = req == null ? null : req.getTerm();
            try {
                TermRequestDTO normalized = prepare(req, snap, i, inBatch);
                inBatch.put(naturalKey(normalized), i);
                accepted.add(normalized);
            } catch (AppException e) {
                errors.add(TermBatchAckDTO.Error.builder()
                        .index(i).term(rawTerm).message(e.getMessage()).build());
            }
        }
        if (!errors.isEmpty()) {
            // 一行都不写：前端据此提示「整批未写入」，不会误以为其它行成功了
            return TermBatchAckDTO.builder().ok(false).dataset(dataset.getCode())
                    .saved(0).overwritten(0).errors(errors).build();
        }

        int overwritten = 0;
        Connection connection = null;
        try {
            connection = dataSource.getConnection();
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try (PreparedStatement exists = connection.prepareStatement(
                    "SELECT 1 FROM meta_term WHERE dataset_id = ? AND tenant_id = ? "
                            + "AND target_type = ? AND target_ref = ? AND term = ?");
                 PreparedStatement upsert = connection.prepareStatement(UPSERT)) {
                for (TermRequestDTO item : accepted) {
                    bindNatural(exists, dataset, item);
                    try (ResultSet rs = exists.executeQuery()) {
                        if (rs.next()) {
                            overwritten++;
                        }
                    }
                    bindUpsert(upsert, dataset, item);
                    upsert.executeUpdate();
                }
            }
            connection.commit();
            connection.setAutoCommit(autoCommit);
            log.info("业务词典批量导入: dataset={} saved={} overwritten={}",
                    dataset.getCode(), accepted.size(), overwritten);
            return TermBatchAckDTO.builder().ok(true).dataset(dataset.getCode())
                    .saved(accepted.size()).overwritten(overwritten).errors(List.of()).build();
        } catch (SQLException e) {
            rollbackQuietly(connection);
            throw failure("批量导入业务词典失败，已整批回滚", e);
        } finally {
            closeQuietly(connection);
        }
    }

    @Override
    public int delete(String datasetCode, Long actingTenantId, long id) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        String sql = "DELETE FROM meta_term WHERE id = ? AND dataset_id = ? AND tenant_id = ?";
        int n;
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, id);
            ps.setString(2, dataset.getCode());
            ps.setLong(3, dataset.getTenantId());
            n = ps.executeUpdate();
        } catch (SQLException e) {
            throw failure("删除词条失败", e);
        }
        if (n == 0) {
            throw new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(),
                    "词条不存在：" + id, "刷新页面后重试");
        }
        return n;
    }

    // 校验

    /** 规范化并校验一条。 */
    private TermRequestDTO prepare(TermRequestDTO req, MetaSnapshotDTO snap,
                                   int index, Map<String, Integer> inBatch) {
        if (req == null) {
            throw invalid("第 " + (index + 1) + " 行为空");
        }
        String term = StringUtils.trimToNull(req.getTerm());
        if (term == null || term.length() < 2 || term.length() > 32) {
            throw invalid("词长度须为 2~32 个字符：" + req.getTerm());
        }
        String type = StringUtils.trimToEmpty(req.getTargetType()).toUpperCase(Locale.ROOT);
        if (!TARGET_TYPES.contains(type)) {
            throw invalid("targetType 只能是 TABLE / COLUMN / METRIC：" + req.getTargetType());
        }
        String ref = StringUtils.trimToNull(req.getTargetRef());
        if (ref == null) {
            throw invalid("targetRef 不能为空");
        }
        String kind = StringUtils.trimToEmpty(req.getKind()).toUpperCase(Locale.ROOT);
        if (StringUtils.isBlank(kind)) {
            kind = "SYNONYM";
        }
        if (!KINDS.contains(kind)) {
            throw invalid("kind 只能是 SYNONYM / ABBR / DIALECT / MISTAKE：" + req.getKind());
        }

        String label = labelOf(type, ref, snap);
        if (label == null) {
            // 词指向的对象必须真实存在：写一条指向已删列的词，召回时会把检索文本 扩成一个不存在业务名，症状是"加了这个词反而查不准"，极难回溯
            throw invalid(type + " 目标不存在：" + ref);
        }

        TermRequestDTO normalized = new TermRequestDTO();
        normalized.setTerm(term);
        normalized.setTargetType(type);
        normalized.setTargetRef(ref);
        normalized.setKind(kind);
        normalized.setNote(StringUtils.trimToNull(req.getNote()));
        normalized.setEnabled(req.getEnabled() == null || req.getEnabled());

        if (inBatch != null) {
            String key = naturalKey(normalized);
            Integer first = inBatch.get(key);
            if (first != null) {
                throw invalid("与本批第 " + (first + 1) + " 条重复：" + term + " → " + ref);
            }
        }
        return normalized;
    }

    /** 目标对象的业务名；返回 null 表示目标不存在（校验据此拒绝）。 */
    private String labelOf(String type, String ref, MetaSnapshotDTO snap) {
        if (snap == null || type == null || ref == null) {
            return null;
        }
        if ("TABLE".equals(type)) {
            for (MetaSnapshotDTO.Table t : snap.getTables()) {
                // 大小写不敏感：前端批量导入的 resolveType 也是这么判的， 从 Excel 粘进来的 T_ORDER 不该在服务端变成"表不存在"
                if (ref.equalsIgnoreCase(t.getName())) {
                    return StringUtils.defaultIfBlank(t.getBizName(), t.getName());
                }
            }
            return null;
        }
        if ("METRIC".equals(type)) {
            for (MetaSnapshotDTO.Metric m : snap.getMetrics()) {
                if (ref.equalsIgnoreCase(m.getCode())) {
                    return StringUtils.defaultIfBlank(m.getBizName(), m.getCode());
                }
            }
            return null;
        }
        if (!"COLUMN".equals(type)) {
            return null;
        }
        String tablePart = Identifiers.tablePart(ref);
        String columnPart = Identifiers.columnPart(ref);
        if (StringUtils.isBlank(tablePart) || StringUtils.isBlank(columnPart)) {
            return null;
        }
        for (MetaSnapshotDTO.Table t : snap.getTables()) {
            String tableName = StringUtils.defaultIfBlank(t.getName(), "");
            boolean sameTable = tablePart.equalsIgnoreCase(tableName)
                    || tablePart.equalsIgnoreCase(Identifiers.columnPart(tableName));
            if (!sameTable) {
                continue;
            }
            for (MetaSnapshotDTO.Column col : t.getColumns()) {
                if (columnPart.equalsIgnoreCase(col.getName())) {
                    return StringUtils.defaultIfBlank(col.getBizName(), columnPart);
                }
            }
        }
        return null;
    }

    // JDBC 辅助

    private void bindOwner(PreparedStatement ps, int offset, DatasetEntity dataset)
            throws SQLException {
        ps.setString(offset, dataset.getCode());
        ps.setLong(offset + 1, dataset.getTenantId());
    }

    private void bindNatural(PreparedStatement ps, DatasetEntity dataset,
                             TermRequestDTO item) throws SQLException {
        ps.setString(1, dataset.getCode());
        ps.setLong(2, dataset.getTenantId());
        ps.setString(3, item.getTargetType());
        ps.setString(4, item.getTargetRef());
        ps.setString(5, item.getTerm());
    }

    private void bindUpsert(PreparedStatement ps, DatasetEntity dataset,
                            TermRequestDTO item) throws SQLException {
        ps.setString(1, dataset.getCode());
        ps.setLong(2, dataset.getTenantId());
        ps.setString(3, item.getTerm());
        ps.setString(4, item.getTargetType());
        ps.setString(5, item.getTargetRef());
        ps.setString(6, item.getKind());
        ps.setString(7, item.getNote());
        ps.setBoolean(8, Boolean.TRUE.equals(item.getEnabled()));
    }

    private String naturalKey(TermRequestDTO item) {
        return item.getTargetType() + "|" + item.getTargetRef() + "|" + item.getTerm();
    }

    private AppException invalid(String message) {
        return new AppException(MetaErrorStageEnumVO.INPUT.getCode(), message,
                "请修正该行后重新提交；本次整批不写入");
    }

    private AppException failure(String message, SQLException cause) {
        log.error("{}: {}", message, cause.getMessage());
        return new AppException(MetaErrorStageEnumVO.INTERNAL.getCode(), message,
                "数据库操作失败，请稍后重试或查看服务日志");
    }

    private void rollbackQuietly(Connection connection) {
        if (connection == null) {
            return;
        }
        try {
            connection.rollback();
        } catch (SQLException e) {
            log.warn("批量导入回滚失败: {}", e.getMessage());
        }
    }

    private void closeQuietly(Connection connection) {
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException e) {
            log.warn("归还连接失败: {}", e.getMessage());
        }
    }
}
