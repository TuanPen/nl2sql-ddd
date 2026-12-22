package vip.changpeng.nl2sql.cases.sys.impl;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.sys.ISysSettingCase;
import vip.changpeng.nl2sql.cases.sys.SysSql;
import vip.changpeng.nl2sql.types.exception.AppException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 字典 / 参数 / 通知的 JDBC 实现。 */
@Service
public class SysSettingCaseImpl implements ISysSettingCase {

    private final DataSource dataSource;

    public SysSettingCaseImpl(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    // 字典类型

    @Override
    public Map<String, Object> listDictTypes(Map<String, String> query) {
        int pageNum = positive(query.get("pageNum"), 1);
        int pageSize = positive(query.get("pageSize"), 10);
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (notBlank(query.get("dictName"))) {
            where.append(" AND dict_name LIKE ?");
            args.add(SysSql.like(query.get("dictName")));
        }
        if (notBlank(query.get("dictType"))) {
            where.append(" AND dict_type LIKE ?");
            args.add(SysSql.like(query.get("dictType")));
        }
        if (notBlank(query.get("status"))) {
            where.append(" AND status = ?");
            args.add(query.get("status"));
        }
        try (Connection c = dataSource.getConnection()) {
            long total = SysSql.count(c, "SELECT count(*) FROM sys_dict_type" + where, args.toArray());
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(pageSize);
            pageArgs.add((long) (pageNum - 1) * pageSize);
            List<Map<String, Object>> rows = SysSql.rows(c,
                    "SELECT dict_id AS \"dictId\", dict_name AS \"dictName\", dict_type AS \"dictType\","
                            + " status AS \"status\", remark AS \"remark\","
                            + " to_char(create_time,'YYYY-MM-DD HH24:MI:SS') AS \"createTime\""
                            + " FROM sys_dict_type" + where + " ORDER BY dict_id DESC LIMIT ? OFFSET ?",
                    pageArgs.toArray());
            return table(rows, total);
        } catch (SQLException e) {
            throw failed("查询字典类型失败", e);
        }
    }

    @Override
    public Map<String, Object> getDictType(long dictId) {
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> row = SysSql.one(c,
                    "SELECT dict_id AS \"dictId\", dict_name AS \"dictName\", dict_type AS \"dictType\","
                            + " status AS \"status\", remark AS \"remark\" FROM sys_dict_type"
                            + " WHERE dict_id = ?", dictId);
            if (row == null) {
                throw notFound("字典类型不存在：" + dictId);
            }
            return row;
        } catch (SQLException e) {
            throw failed("查询字典类型失败", e);
        }
    }

    @Override
    public long createDictType(Map<String, Object> body, String operator) {
        String name = str(body, "dictName");
        String type = str(body, "dictType");
        if (StringUtils.isBlank(name) || StringUtils.isBlank(type)) {
            throw invalid("字典名称与类型都不能为空");
        }
        try (Connection c = dataSource.getConnection()) {
            long dup = SysSql.count(c,
                    "SELECT count(*) FROM sys_dict_type WHERE dict_type = ?", type);
            if (dup > 0) {
                throw conflict("字典类型已存在：" + type);
            }
            return SysSql.insert(c,
                    "INSERT INTO sys_dict_type (dict_name, dict_type, status, create_by, create_time, remark)"
                            + " VALUES (?,?,?,?,now(),?) RETURNING dict_id",
                    name.trim(), type.trim(), defaultStr(body, "status", "0"), operator,
                    str(body, "remark"));
        } catch (SQLException e) {
            throw failed("新建字典类型失败", e);
        }
    }

    @Override
    public int updateDictType(Map<String, Object> body, String operator) {
        long dictId = longOf(body.get("dictId"), 0L);
        if (dictId <= 0) {
            throw invalid("缺少 dictId");
        }
        Connection c = null;
        try {
            c = dataSource.getConnection();
            Map<String, Object> old = SysSql.one(c,
                    "SELECT dict_type AS \"dictType\" FROM sys_dict_type WHERE dict_id = ?", dictId);
            if (old == null) {
                throw notFound("字典类型不存在：" + dictId);
            }
            String oldType = String.valueOf(old.get("dictType"));
            String newType = defaultStr(body, "dictType", oldType);
            int n = SysSql.update(c,
                    "UPDATE sys_dict_type SET dict_name = ?, dict_type = ?, status = ?, remark = ?,"
                            + " update_by = ?, update_time = now() WHERE dict_id = ?",
                    str(body, "dictName"), newType, defaultStr(body, "status", "0"),
                    str(body, "remark"), operator, dictId);
            // 改类型名必须同步数据行，否则字典数据会"消失"（挂在新类型下但查不到）
            if (!oldType.equals(newType)) {
                SysSql.update(c, "UPDATE sys_dict_data SET dict_type = ? WHERE dict_type = ?",
                        newType, oldType);
            }
            return n;
        } catch (SQLException e) {
            throw failed("修改字典类型失败", e);
        } finally {
            closeQuietly(c);
        }
    }

    @Override
    public int deleteDictTypes(List<Long> dictIds) {
        if (dictIds == null || dictIds.isEmpty()) {
            throw invalid("没有选中任何字典类型");
        }
        try (Connection c = dataSource.getConnection()) {
            List<String> types = new ArrayList<>();
            for (Map<String, Object> row : SysSql.rows(c,
                    "SELECT dict_type AS \"dictType\" FROM sys_dict_type WHERE dict_id IN ("
                            + SysSql.placeholders(dictIds.size()) + ")", dictIds.toArray())) {
                types.add(String.valueOf(row.get("dictType")));
            }
            int n = SysSql.update(c, "DELETE FROM sys_dict_type WHERE dict_id IN ("
                    + SysSql.placeholders(dictIds.size()) + ")", dictIds.toArray());
            for (String type : types) {
                SysSql.update(c, "DELETE FROM sys_dict_data WHERE dict_type = ?", type);
            }
            return n;
        } catch (SQLException e) {
            throw failed("删除字典类型失败", e);
        }
    }

    @Override
    public List<Map<String, Object>> dictTypeOptions() {
        try (Connection c = dataSource.getConnection()) {
            return SysSql.rows(c,
                    "SELECT dict_id AS \"dictId\", dict_name AS \"dictName\", dict_type AS \"dictType\""
                            + " FROM sys_dict_type WHERE status = '0' ORDER BY dict_id");
        } catch (SQLException e) {
            throw failed("查询字典类型选项失败", e);
        }
    }

    // 字典数据

    @Override
    public Map<String, Object> listDictData(Map<String, String> query) {
        int pageNum = positive(query.get("pageNum"), 1);
        int pageSize = positive(query.get("pageSize"), 10);
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (notBlank(query.get("dictType"))) {
            where.append(" AND dict_type = ?");
            args.add(query.get("dictType"));
        }
        if (notBlank(query.get("dictLabel"))) {
            where.append(" AND dict_label LIKE ?");
            args.add(SysSql.like(query.get("dictLabel")));
        }
        if (notBlank(query.get("status"))) {
            where.append(" AND status = ?");
            args.add(query.get("status"));
        }
        try (Connection c = dataSource.getConnection()) {
            long total = SysSql.count(c, "SELECT count(*) FROM sys_dict_data" + where, args.toArray());
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(pageSize);
            pageArgs.add((long) (pageNum - 1) * pageSize);
            List<Map<String, Object>> rows = SysSql.rows(c,
                    "SELECT dict_code AS \"dictCode\", dict_sort AS \"dictSort\","
                            + " dict_label AS \"dictLabel\", dict_value AS \"dictValue\","
                            + " dict_type AS \"dictType\", css_class AS \"cssClass\","
                            + " list_class AS \"listClass\", is_default AS \"isDefault\","
                            + " status AS \"status\", remark AS \"remark\","
                            + " to_char(create_time,'YYYY-MM-DD HH24:MI:SS') AS \"createTime\""
                            + " FROM sys_dict_data" + where
                            + " ORDER BY dict_type, dict_sort LIMIT ? OFFSET ?",
                    pageArgs.toArray());
            return table(rows, total);
        } catch (SQLException e) {
            throw failed("查询字典数据失败", e);
        }
    }

    @Override
    public Map<String, Object> getDictData(long dictCode) {
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> row = SysSql.one(c,
                    "SELECT dict_code AS \"dictCode\", dict_sort AS \"dictSort\","
                            + " dict_label AS \"dictLabel\", dict_value AS \"dictValue\","
                            + " dict_type AS \"dictType\", css_class AS \"cssClass\","
                            + " list_class AS \"listClass\", is_default AS \"isDefault\","
                            + " status AS \"status\", remark AS \"remark\""
                            + " FROM sys_dict_data WHERE dict_code = ?", dictCode);
            if (row == null) {
                throw notFound("字典数据不存在：" + dictCode);
            }
            return row;
        } catch (SQLException e) {
            throw failed("查询字典数据失败", e);
        }
    }

    @Override
    public List<Map<String, Object>> dictDataByType(String dictType) {
        try (Connection c = dataSource.getConnection()) {
            return SysSql.rows(c,
                    "SELECT dict_code AS \"dictCode\", dict_sort AS \"dictSort\","
                            + " dict_label AS \"dictLabel\", dict_value AS \"dictValue\","
                            + " dict_type AS \"dictType\", css_class AS \"cssClass\","
                            + " list_class AS \"listClass\", is_default AS \"isDefault\","
                            + " status AS \"status\""
                            + " FROM sys_dict_data WHERE dict_type = ? AND status = '0'"
                            + " ORDER BY dict_sort", dictType);
        } catch (SQLException e) {
            throw failed("查询字典数据失败", e);
        }
    }

    @Override
    public long createDictData(Map<String, Object> body, String operator) {
        String label = str(body, "dictLabel");
        String type = str(body, "dictType");
        if (StringUtils.isBlank(label) || StringUtils.isBlank(type)) {
            throw invalid("字典标签与类型都不能为空");
        }
        try (Connection c = dataSource.getConnection()) {
            return SysSql.insert(c,
                    "INSERT INTO sys_dict_data (dict_sort, dict_label, dict_value, dict_type,"
                            + " css_class, list_class, is_default, status, create_by, create_time, remark)"
                            + " VALUES (?,?,?,?,?,?,?,?,?,now(),?) RETURNING dict_code",
                    intOf(body.get("dictSort"), 0), label.trim(), defaultStr(body, "dictValue", label.trim()),
                    type.trim(), str(body, "cssClass"), defaultStr(body, "listClass", "default"),
                    defaultStr(body, "isDefault", "N"), defaultStr(body, "status", "0"), operator,
                    str(body, "remark"));
        } catch (SQLException e) {
            throw failed("新建字典数据失败", e);
        }
    }

    @Override
    public int updateDictData(Map<String, Object> body, String operator) {
        long dictCode = longOf(body.get("dictCode"), 0L);
        if (dictCode <= 0) {
            throw invalid("缺少 dictCode");
        }
        try (Connection c = dataSource.getConnection()) {
            return SysSql.update(c,
                    "UPDATE sys_dict_data SET dict_sort = ?, dict_label = ?, dict_value = ?,"
                            + " dict_type = ?, css_class = ?, list_class = ?, is_default = ?,"
                            + " status = ?, remark = ?, update_by = ?, update_time = now()"
                            + " WHERE dict_code = ?",
                    intOf(body.get("dictSort"), 0), str(body, "dictLabel"), str(body, "dictValue"),
                    str(body, "dictType"), str(body, "cssClass"), defaultStr(body, "listClass", "default"),
                    defaultStr(body, "isDefault", "N"), defaultStr(body, "status", "0"),
                    str(body, "remark"), operator, dictCode);
        } catch (SQLException e) {
            throw failed("修改字典数据失败", e);
        }
    }

    @Override
    public int deleteDictData(List<Long> dictCodes) {
        if (dictCodes == null || dictCodes.isEmpty()) {
            throw invalid("没有选中任何字典数据");
        }
        try (Connection c = dataSource.getConnection()) {
            return SysSql.update(c, "DELETE FROM sys_dict_data WHERE dict_code IN ("
                    + SysSql.placeholders(dictCodes.size()) + ")", dictCodes.toArray());
        } catch (SQLException e) {
            throw failed("删除字典数据失败", e);
        }
    }

    // 参数

    @Override
    public Map<String, Object> listConfigs(Map<String, String> query) {
        int pageNum = positive(query.get("pageNum"), 1);
        int pageSize = positive(query.get("pageSize"), 10);
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (notBlank(query.get("configName"))) {
            where.append(" AND config_name LIKE ?");
            args.add(SysSql.like(query.get("configName")));
        }
        if (notBlank(query.get("configKey"))) {
            where.append(" AND config_key LIKE ?");
            args.add(SysSql.like(query.get("configKey")));
        }
        if (notBlank(query.get("configType"))) {
            where.append(" AND config_type = ?");
            args.add(query.get("configType"));
        }
        try (Connection c = dataSource.getConnection()) {
            long total = SysSql.count(c, "SELECT count(*) FROM sys_config" + where, args.toArray());
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(pageSize);
            pageArgs.add((long) (pageNum - 1) * pageSize);
            List<Map<String, Object>> rows = SysSql.rows(c,
                    "SELECT config_id AS \"configId\", config_name AS \"configName\","
                            + " config_key AS \"configKey\", config_value AS \"configValue\","
                            + " config_type AS \"configType\", remark AS \"remark\","
                            + " to_char(create_time,'YYYY-MM-DD HH24:MI:SS') AS \"createTime\""
                            + " FROM sys_config" + where + " ORDER BY config_id DESC LIMIT ? OFFSET ?",
                    pageArgs.toArray());
            return table(rows, total);
        } catch (SQLException e) {
            throw failed("查询参数列表失败", e);
        }
    }

    @Override
    public Map<String, Object> getConfig(long configId) {
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> row = SysSql.one(c,
                    "SELECT config_id AS \"configId\", config_name AS \"configName\","
                            + " config_key AS \"configKey\", config_value AS \"configValue\","
                            + " config_type AS \"configType\", remark AS \"remark\""
                            + " FROM sys_config WHERE config_id = ?", configId);
            if (row == null) {
                throw notFound("参数不存在：" + configId);
            }
            return row;
        } catch (SQLException e) {
            throw failed("查询参数失败", e);
        }
    }

    @Override
    public Map<String, Object> getConfigByKey(String configKey) {
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> row = SysSql.one(c,
                    "SELECT config_id AS \"configId\", config_key AS \"configKey\","
                            + " config_value AS \"configValue\" FROM sys_config WHERE config_key = ?",
                    configKey);
            if (row == null) {
                // 与若依一致：这个端点是"取一个配置值"，没配就是空串，不是 404。
                Map<String, Object> empty = new LinkedHashMap<>();
                empty.put("configKey", configKey);
                empty.put("configValue", "");
                return empty;
            }
            return row;
        } catch (SQLException e) {
            throw failed("查询参数失败", e);
        }
    }

    @Override
    public long createConfig(Map<String, Object> body, String operator) {
        String key = str(body, "configKey");
        String name = str(body, "configName");
        if (StringUtils.isBlank(key) || StringUtils.isBlank(name)) {
            throw invalid("参数名称与键名都不能为空");
        }
        try (Connection c = dataSource.getConnection()) {
            long dup = SysSql.count(c, "SELECT count(*) FROM sys_config WHERE config_key = ?", key);
            if (dup > 0) {
                throw conflict("参数键名已存在：" + key);
            }
            return SysSql.insert(c,
                    "INSERT INTO sys_config (config_name, config_key, config_value, config_type,"
                            + " create_by, create_time, remark) VALUES (?,?,?,?,?,now(),?) RETURNING config_id",
                    name.trim(), key.trim(), defaultStr(body, "configValue", ""),
                    defaultStr(body, "configType", "N"), operator, str(body, "remark"));
        } catch (SQLException e) {
            throw failed("新建参数失败", e);
        }
    }

    @Override
    public int updateConfig(Map<String, Object> body, String operator) {
        long configId = longOf(body.get("configId"), 0L);
        if (configId <= 0) {
            throw invalid("缺少 configId");
        }
        try (Connection c = dataSource.getConnection()) {
            return SysSql.update(c,
                    "UPDATE sys_config SET config_name = ?, config_key = ?, config_value = ?,"
                            + " config_type = ?, remark = ?, update_by = ?, update_time = now()"
                            + " WHERE config_id = ?",
                    str(body, "configName"), str(body, "configKey"),
                    defaultStr(body, "configValue", ""), defaultStr(body, "configType", "N"),
                    str(body, "remark"), operator, configId);
        } catch (SQLException e) {
            throw failed("修改参数失败", e);
        }
    }

    @Override
    public int deleteConfigs(List<Long> configIds) {
        if (configIds == null || configIds.isEmpty()) {
            throw invalid("没有选中任何参数");
        }
        try (Connection c = dataSource.getConnection()) {
            return SysSql.update(c, "DELETE FROM sys_config WHERE config_id IN ("
                    + SysSql.placeholders(configIds.size()) + ")", configIds.toArray());
        } catch (SQLException e) {
            throw failed("删除参数失败", e);
        }
    }

    // 通知

    @Override
    public Map<String, Object> listNotices(Map<String, String> query) {
        int pageNum = positive(query.get("pageNum"), 1);
        int pageSize = positive(query.get("pageSize"), 10);
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (notBlank(query.get("noticeTitle"))) {
            where.append(" AND notice_title LIKE ?");
            args.add(SysSql.like(query.get("noticeTitle")));
        }
        if (notBlank(query.get("noticeType"))) {
            where.append(" AND notice_type = ?");
            args.add(query.get("noticeType"));
        }
        if (notBlank(query.get("createBy"))) {
            where.append(" AND create_by LIKE ?");
            args.add(SysSql.like(query.get("createBy")));
        }
        try (Connection c = dataSource.getConnection()) {
            long total = SysSql.count(c, "SELECT count(*) FROM sys_notice" + where, args.toArray());
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(pageSize);
            pageArgs.add((long) (pageNum - 1) * pageSize);
            List<Map<String, Object>> rows = SysSql.rows(c,
                    "SELECT notice_id AS \"noticeId\", notice_title AS \"noticeTitle\","
                            + " notice_type AS \"noticeType\", notice_content AS \"noticeContent\","
                            + " status AS \"status\", create_by AS \"createBy\","
                            + " to_char(create_time,'YYYY-MM-DD HH24:MI:SS') AS \"createTime\""
                            + " FROM sys_notice" + where + " ORDER BY notice_id DESC LIMIT ? OFFSET ?",
                    pageArgs.toArray());
            return table(rows, total);
        } catch (SQLException e) {
            throw failed("查询通知列表失败", e);
        }
    }

    @Override
    public Map<String, Object> topNotices(long userId) {
        try (Connection c = dataSource.getConnection()) {
            List<Map<String, Object>> rows = SysSql.rows(c,
                    "SELECT n.notice_id AS \"noticeId\", n.notice_title AS \"noticeTitle\","
                            + " n.notice_type AS \"noticeType\", n.notice_content AS \"noticeContent\","
                            + " n.create_by AS \"createBy\","
                            + " to_char(n.create_time,'YYYY-MM-DD HH24:MI:SS') AS \"createTime\","
                            + " (r.read_id IS NOT NULL) AS \"isRead\""
                            + " FROM sys_notice n"
                            + " LEFT JOIN sys_notice_read r"
                            + "   ON r.notice_id = n.notice_id AND r.user_id = ?"
                            + " WHERE n.status = '0'"
                            + " ORDER BY n.notice_id DESC LIMIT 10", userId);
            long unread = 0;
            for (Map<String, Object> row : rows) {
                // PG 的 boolean 经 JDBC 是 Boolean；判 null 兜住"老驱动给 0/1"的情况
                if (!Boolean.TRUE.equals(row.get("isRead"))) {
                    unread++;
                }
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("data", rows);
            out.put("unreadCount", unread);
            return out;
        } catch (SQLException e) {
            throw failed("查询通知失败", e);
        }
    }

    @Override
    public Map<String, Object> getNotice(long noticeId) {
        try (Connection c = dataSource.getConnection()) {
            Map<String, Object> row = SysSql.one(c,
                    "SELECT notice_id AS \"noticeId\", notice_title AS \"noticeTitle\","
                            + " notice_type AS \"noticeType\", notice_content AS \"noticeContent\","
                            + " status AS \"status\", create_by AS \"createBy\","
                            + " to_char(create_time,'YYYY-MM-DD HH24:MI:SS') AS \"createTime\""
                            + " FROM sys_notice WHERE notice_id = ?", noticeId);
            if (row == null) {
                throw notFound("通知不存在：" + noticeId);
            }
            return row;
        } catch (SQLException e) {
            throw failed("查询通知失败", e);
        }
    }

    @Override
    public long createNotice(Map<String, Object> body, String operator) {
        String title = str(body, "noticeTitle");
        if (StringUtils.isBlank(title)) {
            throw invalid("通知标题不能为空");
        }
        try (Connection c = dataSource.getConnection()) {
            return SysSql.insert(c,
                    "INSERT INTO sys_notice (notice_title, notice_type, notice_content, status,"
                            + " create_by, create_time) VALUES (?,?,?,?,?,now()) RETURNING notice_id",
                    title.trim(), defaultStr(body, "noticeType", "1"),
                    str(body, "noticeContent"), defaultStr(body, "status", "0"), operator);
        } catch (SQLException e) {
            throw failed("新建通知失败", e);
        }
    }

    @Override
    public int updateNotice(Map<String, Object> body, String operator) {
        long noticeId = longOf(body.get("noticeId"), 0L);
        if (noticeId <= 0) {
            throw invalid("缺少 noticeId");
        }
        try (Connection c = dataSource.getConnection()) {
            return SysSql.update(c,
                    "UPDATE sys_notice SET notice_title = ?, notice_type = ?, notice_content = ?,"
                            + " status = ?, update_by = ?, update_time = now() WHERE notice_id = ?",
                    str(body, "noticeTitle"), defaultStr(body, "noticeType", "1"),
                    str(body, "noticeContent"), defaultStr(body, "status", "0"), operator, noticeId);
        } catch (SQLException e) {
            throw failed("修改通知失败", e);
        }
    }

    @Override
    public int deleteNotices(List<Long> noticeIds) {
        if (noticeIds == null || noticeIds.isEmpty()) {
            throw invalid("没有选中任何通知");
        }
        try (Connection c = dataSource.getConnection()) {
            int n = SysSql.update(c, "DELETE FROM sys_notice WHERE notice_id IN ("
                    + SysSql.placeholders(noticeIds.size()) + ")", noticeIds.toArray());
            SysSql.update(c, "DELETE FROM sys_notice_read WHERE notice_id IN ("
                    + SysSql.placeholders(noticeIds.size()) + ")", noticeIds.toArray());
            return n;
        } catch (SQLException e) {
            throw failed("删除通知失败", e);
        }
    }

    @Override
    public int markRead(long noticeId, long userId) {
        try (Connection c = dataSource.getConnection()) {
            long exists = SysSql.count(c,
                    "SELECT count(*) FROM sys_notice_read WHERE notice_id = ? AND user_id = ?",
                    noticeId, userId);
            if (exists > 0) {
                return 0;
            }
            return SysSql.update(c,
                    "INSERT INTO sys_notice_read (notice_id, user_id, read_time) VALUES (?,?,now())",
                    noticeId, userId);
        } catch (SQLException e) {
            throw failed("标记已读失败", e);
        }
    }

    @Override
    public int markReadAll(long userId) {
        try (Connection c = dataSource.getConnection()) {
            return SysSql.update(c,
                    "INSERT INTO sys_notice_read (notice_id, user_id, read_time)"
                            + " SELECT n.notice_id, ?, now() FROM sys_notice n"
                            + " WHERE n.status = '0' AND NOT EXISTS ("
                            + "   SELECT 1 FROM sys_notice_read r"
                            + "   WHERE r.notice_id = n.notice_id AND r.user_id = ?)",
                    userId, userId);
        } catch (SQLException e) {
            throw failed("全部标记已读失败", e);
        }
    }

    @Override
    public Map<String, Object> readUsers(Map<String, String> query) {
        int pageNum = positive(query.get("pageNum"), 1);
        int pageSize = positive(query.get("pageSize"), 10);
        long noticeId = longOf(query.get("noticeId"), 0L);
        if (noticeId <= 0) {
            throw invalid("缺少 noticeId");
        }
        List<Object> args = new ArrayList<>();
        args.add(noticeId);
        StringBuilder where = new StringBuilder(" WHERE r.notice_id = ?");
        if (notBlank(query.get("searchValue"))) {
            where.append(" AND (u.user_name LIKE ? OR u.nick_name LIKE ?)");
            args.add(SysSql.like(query.get("searchValue")));
            args.add(SysSql.like(query.get("searchValue")));
        }
        try (Connection c = dataSource.getConnection()) {
            long total = SysSql.count(c,
                    "SELECT count(*) FROM sys_notice_read r JOIN sys_user u ON u.user_id = r.user_id"
                            + where, args.toArray());
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(pageSize);
            pageArgs.add((long) (pageNum - 1) * pageSize);
            List<Map<String, Object>> rows = SysSql.rows(c,
                    "SELECT u.user_id AS \"userId\", u.user_name AS \"userName\","
                            + " u.nick_name AS \"nickName\", d.dept_name AS \"deptName\","
                            + " u.phonenumber AS \"phonenumber\","
                            + " to_char(r.read_time,'YYYY-MM-DD HH24:MI:SS') AS \"readTime\""
                            + " FROM sys_notice_read r JOIN sys_user u ON u.user_id = r.user_id"
                            + " LEFT JOIN sys_dept d ON d.dept_id = u.dept_id"
                            + where + " ORDER BY r.read_time DESC LIMIT ? OFFSET ?",
                    pageArgs.toArray());
            return table(rows, total);
        } catch (SQLException e) {
            throw failed("查询已读用户失败", e);
        }
    }

    // 内部

    private Map<String, Object> table(List<Map<String, Object>> rows, long total) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rows", rows);
        out.put("total", total);
        return out;
    }

    private static boolean notBlank(String s) {
        return StringUtils.isNotBlank(s);
    }

    private static int positive(String raw, int def) {
        try {
            int v = Integer.parseInt(StringUtils.trimToEmpty(raw));
            return v > 0 ? v : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static String str(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private static String defaultStr(Map<String, Object> body, String key, String def) {
        String v = str(body, key);
        return StringUtils.isBlank(v) ? def : v;
    }

    private static long longOf(Object v, long def) {
        if (v == null) {
            return def;
        }
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static int intOf(Object v, int def) {
        return (int) longOf(v, def);
    }

    /** 前端批量删除传的是数组，单个删除也走数组（同一个端点） */
    static List<Long> idList(Object raw) {
        List<Long> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        if (raw instanceof Collection<?> col) {
            for (Object one : col) {
                long v = longOf(one, 0L);
                if (v > 0) {
                    out.add(v);
                }
            }
        }
        return out;
    }

    private static void closeQuietly(Connection c) {
        if (c != null) {
            try {
                c.close();
            } catch (SQLException ignored) {
                // 关闭失败不影响已完成的写入
            }
        }
    }

    private static AppException invalid(String message) {
        return new AppException(MetaErrorStageEnumVO.INPUT.getCode(), message, (String) null);
    }

    private static AppException notFound(String message) {
        return new AppException(MetaErrorStageEnumVO.NOT_FOUND.getCode(), message, (String) null);
    }

    private static AppException conflict(String message) {
        return new AppException(MetaErrorStageEnumVO.CONFLICT.getCode(), message, (String) null);
    }

    private static AppException failed(String message, Exception cause) {
        return new AppException(MetaErrorStageEnumVO.INTERNAL.getCode(),
                message + "：" + cause.getMessage(), cause);
    }
}
