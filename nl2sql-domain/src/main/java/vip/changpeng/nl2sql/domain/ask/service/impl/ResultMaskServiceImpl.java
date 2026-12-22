package vip.changpeng.nl2sql.domain.ask.service.impl;

import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO;
import vip.changpeng.nl2sql.domain.ask.service.IResultMaskService;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** 结果脱敏：按语义层的敏感标记替换值。 */
@Service
public class ResultMaskServiceImpl implements IResultMaskService {

    private static final String MASK = "******";

    @Override
    public QueryResultVO mask(QueryResultVO result, SemanticModelAggregate model) {
        if (result == null || result.emptyResult() || model == null) {
            return result;
        }
        Set<Integer> sensitive = sensitiveIndexes(result.getColumns(), model);
        if (sensitive.isEmpty()) {
            return result;
        }

        List<List<Object>> maskedRows = new ArrayList<>(result.getRows().size());
        for (List<Object> row : result.getRows()) {
            List<Object> copy = new ArrayList<>(row);
            for (Integer index : sensitive) {
                if (index < copy.size() && copy.get(index) != null) {
                    copy.set(index, MASK);
                }
            }
            maskedRows.add(copy);
        }

        List<String> maskedColumns = new ArrayList<>(sensitive.size());
        for (Integer index : sensitive) {
            maskedColumns.add(result.getColumns().get(index));
        }
        return new QueryResultVO(result.getColumns(), maskedRows, result.isTruncated(),
                result.getElapsedMillis(), maskedColumns);
    }

    private Set<Integer> sensitiveIndexes(List<String> columns, SemanticModelAggregate model) {
        Set<Integer> indexes = new LinkedHashSet<>();
        for (int i = 0; i < columns.size(); i++) {
            if (isSensitiveColumn(columns.get(i), model)) {
                indexes.add(i);
            }
        }
        return indexes;
    }

    /** 列名是否指向敏感列。 */
    private boolean isSensitiveColumn(String label, SemanticModelAggregate model) {
        if (label == null || label.isBlank()) {
            return false;
        }
        Optional<MetaColumnEntity> qualified = model.findColumn(label);
        if (qualified.isPresent()) {
            MetaColumnEntity column = qualified.get();
            MetaTableEntity owner = model.findTable(column.getTableName()).orElse(null);
            return column.isSensitive(owner);
        }

        int matched = 0;
        int sensitiveMatched = 0;
        for (MetaTableEntity table : model.retrievableTables()) {
            for (MetaColumnEntity column : table.getColumns()) {
                if (label.equalsIgnoreCase(column.getName())) {
                    matched++;
                    if (column.isSensitive(table)) {
                        sensitiveMatched++;
                    }
                }
            }
        }
        return matched > 0 && sensitiveMatched == matched;
    }
}
