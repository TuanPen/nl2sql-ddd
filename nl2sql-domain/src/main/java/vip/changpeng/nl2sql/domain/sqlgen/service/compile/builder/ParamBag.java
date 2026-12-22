package vip.changpeng.nl2sql.domain.sqlgen.service.compile.builder;

import java.util.LinkedHashMap;
import java.util.Map;

/** 命名参数收集器。 */
public class ParamBag {

    private final Map<String, Object> values = new LinkedHashMap<>();

    /** 登记一个值并返回占位符文本。 */
    public String add(Object value) {
        String name = "p" + values.size();
        values.put(name, value);
        return ":" + name;
    }

    public Map<String, Object> values() {
        return values;
    }

    public int size() {
        return values.size();
    }
}
