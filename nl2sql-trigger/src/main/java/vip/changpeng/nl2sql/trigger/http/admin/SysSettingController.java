package vip.changpeng.nl2sql.trigger.http.admin;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vip.changpeng.nl2sql.cases.sys.ISysSettingCase;
import vip.changpeng.nl2sql.domain.identity.AdminContext;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 字典 / 参数 / 通知（旧工程 SysDictTypeController / SysDictDataController / SysConfigController / SysNoticeCont */
@RestController
@RequestMapping("/system")
public class SysSettingController {

    private final ISysSettingCase settingCase;

    public SysSettingController(ISysSettingCase settingCase) {
        this.settingCase = settingCase;
    }

    // 字典类型

    @RequirePerm("system:dict:list")
    @GetMapping("/dict/type/list")
    public Map<String, Object> listDictTypes(@RequestParam Map<String, String> query) {
        return LegacyResults.table(settingCase.listDictTypes(query));
    }

    @RequirePerm("system:dict:list")
    @GetMapping("/dict/type/optionselect")
    public Map<String, Object> dictTypeOptions() {
        return LegacyResults.ok(settingCase.dictTypeOptions());
    }

    @RequirePerm("system:dict:query")
    @GetMapping("/dict/type/{dictId}")
    public Map<String, Object> getDictType(@PathVariable("dictId") long dictId) {
        return LegacyResults.ok(settingCase.getDictType(dictId));
    }

    @RequirePerm("system:dict:add")
    @PostMapping("/dict/type")
    public Map<String, Object> addDictType(@RequestBody Map<String, Object> body) {
        long id = settingCase.createDictType(body, operator());
        return LegacyResults.ok(Map.of("dictId", id));
    }

    @RequirePerm("system:dict:edit")
    @PutMapping("/dict/type")
    public Map<String, Object> editDictType(@RequestBody Map<String, Object> body) {
        settingCase.updateDictType(body, operator());
        return LegacyResults.ok();
    }

    @RequirePerm("system:dict:remove")
    @DeleteMapping("/dict/type/refreshCache")
    public Map<String, Object> refreshDictCache() {
        // 本工程字典每次直接查库、没有二级缓存，所以这里是真的无事可做。
        return LegacyResults.ok();
    }

    @RequirePerm("system:dict:remove")
    @DeleteMapping("/dict/type/{dictIds}")
    public Map<String, Object> removeDictTypes(@PathVariable("dictIds") String dictIds) {
        settingCase.deleteDictTypes(ids(dictIds));
        return LegacyResults.ok();
    }

    // 字典数据

    @RequirePerm("system:dict:list")
    @GetMapping("/dict/data/list")
    public Map<String, Object> listDictData(@RequestParam Map<String, String> query) {
        return LegacyResults.table(settingCase.listDictData(query));
    }

    /** 按类型取字典项 —— 前端 useDict() 的唯一数据源。 */
    @RequirePerm(AdminPerms.NONE)
    @GetMapping("/dict/data/type/{dictType}")
    public Map<String, Object> dictDataByType(@PathVariable("dictType") String dictType) {
        return LegacyResults.ok(settingCase.dictDataByType(dictType));
    }

    @RequirePerm("system:dict:query")
    @GetMapping("/dict/data/{dictCode}")
    public Map<String, Object> getDictData(@PathVariable("dictCode") long dictCode) {
        return LegacyResults.ok(settingCase.getDictData(dictCode));
    }

    @RequirePerm("system:dict:add")
    @PostMapping("/dict/data")
    public Map<String, Object> addDictData(@RequestBody Map<String, Object> body) {
        long id = settingCase.createDictData(body, operator());
        return LegacyResults.ok(Map.of("dictCode", id));
    }

    @RequirePerm("system:dict:edit")
    @PutMapping("/dict/data")
    public Map<String, Object> editDictData(@RequestBody Map<String, Object> body) {
        settingCase.updateDictData(body, operator());
        return LegacyResults.ok();
    }

    @RequirePerm("system:dict:remove")
    @DeleteMapping("/dict/data/{dictCodes}")
    public Map<String, Object> removeDictData(@PathVariable("dictCodes") String dictCodes) {
        settingCase.deleteDictData(ids(dictCodes));
        return LegacyResults.ok();
    }

    // 参数

    @RequirePerm("system:config:list")
    @GetMapping("/config/list")
    public Map<String, Object> listConfigs(@RequestParam Map<String, String> query) {
        return LegacyResults.table(settingCase.listConfigs(query));
    }

    @RequirePerm("system:config:query")
    @GetMapping("/config/configKey/{configKey}")
    public Map<String, Object> getConfigByKey(@PathVariable("configKey") String configKey) {
        Map<String, Object> row = settingCase.getConfigByKey(configKey);
        Object value = row == null ? null : row.get("configValue");
        return LegacyResults.okMsg(value == null ? "" : String.valueOf(value));
    }

    @RequirePerm("system:config:query")
    @GetMapping("/config/{configId}")
    public Map<String, Object> getConfig(@PathVariable("configId") long configId) {
        return LegacyResults.ok(settingCase.getConfig(configId));
    }

    @RequirePerm("system:config:add")
    @PostMapping("/config")
    public Map<String, Object> addConfig(@RequestBody Map<String, Object> body) {
        long id = settingCase.createConfig(body, operator());
        return LegacyResults.ok(Map.of("configId", id));
    }

    @RequirePerm("system:config:edit")
    @PutMapping("/config")
    public Map<String, Object> editConfig(@RequestBody Map<String, Object> body) {
        settingCase.updateConfig(body, operator());
        return LegacyResults.ok();
    }

    @RequirePerm("system:config:remove")
    @DeleteMapping("/config/refreshCache")
    public Map<String, Object> refreshConfigCache() {
        return LegacyResults.ok();
    }

    @RequirePerm("system:config:remove")
    @DeleteMapping("/config/{configIds}")
    public Map<String, Object> removeConfigs(@PathVariable("configIds") String configIds) {
        settingCase.deleteConfigs(ids(configIds));
        return LegacyResults.ok();
    }

    // 通知

    @RequirePerm("system:notice:list")
    @GetMapping("/notice/list")
    public Map<String, Object> listNotices(@RequestParam Map<String, String> query) {
        return LegacyResults.table(settingCase.listNotices(query));
    }

    /** 顶栏消息铃铛的数据。 */
    @RequirePerm(AdminPerms.NONE)
    @GetMapping("/notice/listTop")
    public Map<String, Object> listTop() {
        return LegacyResults.flat(settingCase.topNotices(currentUserId()));
    }

    @RequirePerm("system:notice:query")
    @GetMapping("/notice/{noticeId}")
    public Map<String, Object> getNotice(@PathVariable("noticeId") long noticeId) {
        return LegacyResults.ok(settingCase.getNotice(noticeId));
    }

    @RequirePerm("system:notice:add")
    @PostMapping("/notice")
    public Map<String, Object> addNotice(@RequestBody Map<String, Object> body) {
        long id = settingCase.createNotice(body, operator());
        return LegacyResults.ok(Map.of("noticeId", id));
    }

    @RequirePerm("system:notice:edit")
    @PutMapping("/notice")
    public Map<String, Object> editNotice(@RequestBody Map<String, Object> body) {
        settingCase.updateNotice(body, operator());
        return LegacyResults.ok();
    }

    @RequirePerm("system:notice:remove")
    @DeleteMapping("/notice/{noticeIds}")
    public Map<String, Object> removeNotices(@PathVariable("noticeIds") String noticeIds) {
        settingCase.deleteNotices(ids(noticeIds));
        return LegacyResults.ok();
    }

    @RequirePerm(AdminPerms.NONE)
    @PostMapping("/notice/markRead")
    public Map<String, Object> markRead(@RequestParam("noticeId") long noticeId) {
        settingCase.markRead(noticeId, currentUserId());
        return LegacyResults.ok();
    }

    @RequirePerm(AdminPerms.NONE)
    @PostMapping("/notice/markReadAll")
    public Map<String, Object> markReadAll() {
        settingCase.markReadAll(currentUserId());
        return LegacyResults.ok();
    }

    @RequirePerm("system:notice:list")
    @GetMapping("/notice/readUsers/list")
    public Map<String, Object> readUsers(@RequestParam Map<String, String> query) {
        return LegacyResults.table(settingCase.readUsers(query));
    }

    // 内部

    private long currentUserId() {
        LoginUserVO user = AdminContext.get();
        return user == null ? 0L : user.getUserId();
    }

    private String operator() {
        LoginUserVO user = AdminContext.get();
        return user == null ? "system" : user.getUserName();
    }

    private static List<Long> ids(String csv) {
        List<Long> out = new ArrayList<>();
        for (String part : csv.split(",")) {
            try {
                long v = Long.parseLong(part.trim());
                if (v > 0) {
                    out.add(v);
                }
            } catch (NumberFormatException ignored) {
                // 非法段跳过，不因为一个空段让整批删除失败
            }
        }
        return out;
    }

}
