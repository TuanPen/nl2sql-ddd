package vip.changpeng.nl2sql.cases.ask.impl;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.admin.MetaSnapshotDTO;
import vip.changpeng.nl2sql.cases.ask.IAskAuxCase;
import vip.changpeng.nl2sql.cases.meta.IMetaSnapshotCase;
import vip.changpeng.nl2sql.cases.support.DatasetGuard;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 问答页辅助数据。 */
@Service
public class AskAuxCaseImpl implements IAskAuxCase {

    /** 词表上限。 */
    private static final int MAX_TERMS = 400;

    private final DatasetGuard datasetGuard;

    private final IMetaSnapshotCase snapshotCase;

    private final DataSource dataSource;

    private final Environment environment;

    public AskAuxCaseImpl(DatasetGuard datasetGuard, IMetaSnapshotCase snapshotCase,
                          DataSource dataSource, Environment environment) {
        this.datasetGuard = datasetGuard;
        this.snapshotCase = snapshotCase;
        this.dataSource = dataSource;
        this.environment = environment;
    }

    @Override
    public Map<String, Object> meta(String datasetCode, Long actingTenantId) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        MetaSnapshotDTO snap = snapshotCase.load(dataset.getCode(), actingTenantId);
        int tableCount = snap.getTables() == null ? 0 : snap.getTables().size();
        int metricCount = snap.getMetrics() == null ? 0 : snap.getMetrics().size();
        int columnCount = 0;
        if (snap.getTables() != null) {
            for (MetaSnapshotDTO.Table table : snap.getTables()) {
                if (table.getColumns() != null) {
                    columnCount += table.getColumns().size();
                }
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("datasetCode", dataset.getCode());
        result.put("tableCount", tableCount);
        result.put("metricCount", metricCount);
        result.put("columnCount", columnCount);
        result.put("vectorChunks", countChunks(dataset));
        result.put("llmMode", prop("nl2sql.llm.provider"));
        result.put("llmModel", prop("nl2sql.llm.model"));
        result.put("embeddingMode", prop("nl2sql.embedding.provider"));
        result.put("embeddingModel", prop("nl2sql.embedding.model"));
        result.put("exposeSql", Boolean.parseBoolean(prop("nl2sql.ask.expose-sql")));
        // 不伪造这四个数：它们是旧工程两级缓存的计数器，本工程根本没有对应实现
        result.put("unsupportedFields", List.of(
                "semanticCacheSize", "semanticCacheHits", "semanticCacheMisses", "metadataCache"));
        result.put("note", "缓存与命中统计请看管理台「问答日志」页；本端点只回运行档位与语义层规模");
        return result;
    }

    @Override
    public List<Map<String, Object>> history(String datasetCode, Long actingTenantId,
                                             String sessionId, int limit) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        if (sessionId == null || sessionId.isBlank()) {
            return List.of();
        }
        int safeLimit = Math.max(1, Math.min(limit, 50));
        String sql = "SELECT id, question, outcome, created_at FROM query_log "
                + "WHERE dataset_id = ? AND tenant_id = ? AND session_id = ? "
                + "ORDER BY id DESC LIMIT ?";
        List<Map<String, Object>> rows = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, dataset.getCode());
            ps.setLong(2, dataset.getTenantId());
            ps.setString(3, sessionId);
            ps.setInt(4, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("question", rs.getString("question"));
                    row.put("outcome", rs.getString("outcome"));
                    row.put("createdAt", String.valueOf(rs.getObject("created_at")));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            // 辅助端点不该让页面报错；返回空数组由前端显示"本会话还没有提问记录"
            return List.of();
        }
        return rows;
    }

    @Override
    public Map<String, Object> lexicon(String datasetCode, Long actingTenantId) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        MetaSnapshotDTO snap = snapshotCase.load(dataset.getCode(), actingTenantId);
        // 词面 → 词条。
        Map<String, LexTerm> terms = new LinkedHashMap<>();

        // 业务词典优先：它是人写的"这个域里我们怎么称呼它"，正是用户会打进去的字
        for (String[] row : termRows(dataset.getCode())) {
            put(terms, row[0], "term", row[2], 100);
        }
        if (snap.getMetrics() != null) {
            for (MetaSnapshotDTO.Metric metric : snap.getMetrics()) {
                put(terms, metric.getBizName(), "metric", metric.getUnit(), 90);
                if (metric.getAliases() != null) {
                    for (String alias : metric.getAliases()) {
                        put(terms, alias, "metric", null, 85);
                    }
                }
            }
        }
        if (snap.getTables() != null) {
            for (MetaSnapshotDTO.Table table : snap.getTables()) {
                put(terms, table.getBizName(), "table", null, 70);
                if (table.getAliases() != null) {
                    for (String alias : table.getAliases()) {
                        put(terms, alias, "table", null, 65);
                    }
                }
                if (table.getColumns() == null) {
                    continue;
                }
                for (MetaSnapshotDTO.Column column : table.getColumns()) {
                    put(terms, column.getBizName(), "column", column.getUnit(), 50);
                    if (column.getAliases() != null) {
                        for (String alias : column.getAliases()) {
                            put(terms, alias, "column", null, 45);
                        }
                    }
                }
            }
        }
        // 示例问句整句下发：用户往往照着"上个月销售额是多少"这种句式改，前缀联想很有用
        for (String question : exampleQuestions(dataset.getCode())) {
            put(terms, question, "question", null, 30);
        }

        List<LexTerm> sorted = new ArrayList<>(terms.values());
        // 优先级高的在前；同优先级长的在前（打两个字时先给更具体的）
        sorted.sort((a, b) -> a.prio != b.prio ? b.prio - a.prio : b.w.length() - a.w.length());
        if (sorted.size() > MAX_TERMS) {
            sorted = sorted.subList(0, MAX_TERMS);
        }
        List<Map<String, Object>> list = new ArrayList<>(sorted.size());
        StringBuilder fingerprint = new StringBuilder();
        for (LexTerm term : sorted) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("w", term.w);
            item.put("k", term.k);
            if (term.d != null && !term.d.isBlank()) {
                item.put("d", term.d);
            }
            list.add(item);
            fingerprint.append(term.w).append('|').append(term.k).append('\n');
        }
        Map<String, Object> out = new LinkedHashMap<>();
        // v 是内容指纹：前端拿它当缓存键，内容没变就不用重建词表
        out.put("v", shortHash(fingerprint.toString()));
        out.put("terms", list);
        return out;
    }

    /** 词典里启用的词条：[term, kind, note] */
    private List<String[]> termRows(String datasetCode) {
        List<String[]> rows = new ArrayList<>();
        String sql = "SELECT term, kind, note FROM meta_term"
                + " WHERE dataset_id = ? AND enabled = TRUE";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, datasetCode);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new String[]{rs.getString("term"), rs.getString("kind"),
                            rs.getString("note")});
                }
            }
        } catch (SQLException e) {
            // 词典读不到就当没有：联想是增强项，不该挡住提问
            return List.of();
        }
        return rows;
    }

    /** 已启用的示例问句。 */
    private List<String> exampleQuestions(String datasetCode) {
        List<String> out = new ArrayList<>();
        String sql = "SELECT question FROM example WHERE dataset_id = ? AND enabled = TRUE"
                + " ORDER BY id DESC LIMIT 200";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, datasetCode);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
        } catch (SQLException e) {
            return List.of();
        }
        return out;
    }

    /** 收一个词条。 */
    private void put(Map<String, LexTerm> terms, String word, String kind, String desc, int prio) {
        if (word == null) {
            return;
        }
        String w = word.trim();
        if (w.length() < 2 || terms.containsKey(w)) {
            return;
        }
        terms.put(w, new LexTerm(w, kind, desc, prio));
    }

    /** 12 位十六进制摘要：够用来判"内容变没变"，又不至于把整段词表塞进缓存键 */
    private String shortHash(String content) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                hex.append(String.format("%02x", digest[i]));
            }
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            // SHA-256 是 JDK 必备算法，走不到这里；真走到了用长度兜底，至少"变了会变"
            return Integer.toHexString(content.length());
        }
    }

    /** 联想词条。 */
    private static final class LexTerm {

        private final String w;

        private final String k;

        private final String d;

        private final int prio;

        private LexTerm(String w, String k, String d, int prio) {
            this.w = w;
            this.k = k;
            this.d = d;
            this.prio = prio;
        }
    }

    private int countChunks(DatasetEntity dataset) {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT count(*) FROM schema_chunk WHERE dataset_id = ?")) {
            ps.setString(1, dataset.getCode());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            return 0;
        }
    }

    /** 读不到配置就明说，不猜一个听起来合理的默认值 */
    private String prop(String key) {
        return environment.getProperty(key, "未配置");
    }
}
