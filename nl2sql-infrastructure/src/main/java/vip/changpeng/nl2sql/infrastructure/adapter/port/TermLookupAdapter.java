package vip.changpeng.nl2sql.infrastructure.adapter.port;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.retrieval.adapter.port.ITermLookupPort;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;

/** 从 meta_term 读启用词条。 */
@Repository
public class TermLookupAdapter implements ITermLookupPort {

    private static final Logger log = LoggerFactory.getLogger(TermLookupAdapter.class);

    private static final String SQL =
            "SELECT term, target_type, target_ref FROM meta_term "
                    + "WHERE dataset_id = ? AND enabled = TRUE "
                    + "ORDER BY length(term) DESC, term, target_type, target_ref";

    private final JdbcTemplate jdbc;

    public TermLookupAdapter(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    @Override
    public List<TermHit> enabled(String datasetCode) {
        if (StringUtils.isBlank(datasetCode)) {
            return List.of();
        }
        try {
            List<TermHit> rows = new ArrayList<>();
            jdbc.query(SQL, rs -> {
                rows.add(TermHit.builder()
                        .term(rs.getString("term"))
                        .targetType(rs.getString("target_type"))
                        .targetRef(rs.getString("target_ref"))
                        .build());
            }, datasetCode);
            return rows;
        } catch (RuntimeException e) {
            log.debug("业务词典读取失败，本次召回跳过词扩展: {}", e.getMessage());
            return List.of();
        }
    }
}
