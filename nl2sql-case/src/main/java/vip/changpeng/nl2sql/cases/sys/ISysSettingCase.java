package vip.changpeng.nl2sql.cases.sys;

import java.util.List;
import java.util.Map;

/** 基座「系统管理」里的配置类用例：字典、参数、通知公告。 */
public interface ISysSettingCase {

    // 字典类型

    Map<String, Object> listDictTypes(Map<String, String> query);

    Map<String, Object> getDictType(long dictId);

    long createDictType(Map<String, Object> body, String operator);

    int updateDictType(Map<String, Object> body, String operator);

    int deleteDictTypes(List<Long> dictIds);

    List<Map<String, Object>> dictTypeOptions();

    // 字典数据

    Map<String, Object> listDictData(Map<String, String> query);

    Map<String, Object> getDictData(long dictCode);

    /** 按字典类型取全部启用项；前端 useDict 用它换标签 */
    List<Map<String, Object>> dictDataByType(String dictType);

    long createDictData(Map<String, Object> body, String operator);

    int updateDictData(Map<String, Object> body, String operator);

    int deleteDictData(List<Long> dictCodes);

    // 参数

    Map<String, Object> listConfigs(Map<String, String> query);

    Map<String, Object> getConfig(long configId);

    Map<String, Object> getConfigByKey(String configKey);

    long createConfig(Map<String, Object> body, String operator);

    int updateConfig(Map<String, Object> body, String operator);

    int deleteConfigs(List<Long> configIds);

    // 通知

    Map<String, Object> listNotices(Map<String, String> query);

    /** 顶栏消息铃铛的数据（GET /system/notice/listTop）。 */
    Map<String, Object> topNotices(long userId);

    Map<String, Object> getNotice(long noticeId);

    long createNotice(Map<String, Object> body, String operator);

    int updateNotice(Map<String, Object> body, String operator);

    int deleteNotices(List<Long> noticeIds);

    int markRead(long noticeId, long userId);

    int markReadAll(long userId);

    Map<String, Object> readUsers(Map<String, String> query);
}
