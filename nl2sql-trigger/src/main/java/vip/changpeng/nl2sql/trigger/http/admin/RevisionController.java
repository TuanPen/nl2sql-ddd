package vip.changpeng.nl2sql.trigger.http.admin;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.api.response.AjaxResult;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/** 控制面变更信号（GET /api/admin/revision）。 */
@RestController
@RequestMapping("/api/admin")
public class RevisionController {

    private final DataSource dataSource;

    public RevisionController(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @RequirePerm("nl2sql:dataset:list")
    @GetMapping("/revision")
    public AjaxResult<Map<String, Object>> revision() {
        String stamp = maxUpdated("datasource") + "|" + maxUpdated("dataset") + "|" + maxUpdated("meta");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("stamp", stamp);
        return AjaxResult.success(out);
    }

    /** 某个维度的最大更新时间（epoch 秒）。 */
    private long maxUpdated(String dimension) {
        String sql;
        switch (dimension) {
            case "datasource":
                sql = "SELECT coalesce(max(extract(epoch from updated_at))::bigint, 0) FROM datasource";
                break;
            case "dataset":
                sql = "SELECT coalesce(max(extract(epoch from updated_at))::bigint, 0) FROM dataset";
                break;
            default:
                sql = "SELECT coalesce(max(ts)::bigint, 0) FROM ("
                        + " SELECT extract(epoch from updated_at) AS ts FROM meta_table"
                        + " UNION ALL SELECT extract(epoch from updated_at) FROM meta_column"
                        + " UNION ALL SELECT extract(epoch from updated_at) FROM meta_metric"
                        + " UNION ALL SELECT extract(epoch from updated_at) FROM meta_term"
                        + ") t";
                break;
        }
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            // 信号读不到时回 0：前端显示 "revision 0|0|0"，比整页报错好
            return 0L;
        }
    }
}
