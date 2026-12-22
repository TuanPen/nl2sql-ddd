package vip.changpeng.nl2sql.domain.sqlgen.service.compile.join;

import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.RelationTypeEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.JoinPlanVO;
import vip.changpeng.nl2sql.types.enums.ResponseCode;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** JOIN 路径推导：在外键图上跑最短路。 */
public class JoinPathResolver {

    private final SemanticModelAggregate model;

    public JoinPathResolver(SemanticModelAggregate model) {
        this.model = model;
    }

    /** 把 required 里的表全部连到 base 上。 */
    public JoinPlanVO resolve(String base, Set<String> required) {
        Set<String> joined = new LinkedHashSet<>();
        joined.add(base);
        StringBuilder sql = new StringBuilder();
        String fanOutTable = null;

        while (true) {
            String target = required.stream().filter(table -> !joined.contains(table)).findFirst().orElse(null);
            if (target == null) {
                return new JoinPlanVO(sql.toString(), fanOutTable);
            }

            List<MetaRelationEntity> path = shortestPath(joined, target);
            if (path == null) {
                throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                        "表之间缺少关联路径: " + required + "（已连通 " + joined + "，目标 " + target + "）",
                        "请在语义层补充表关系（meta_relation）");
            }

            for (MetaRelationEntity relation : path) {
                String next;
                if (joined.contains(relation.getLeftTable()) && !joined.contains(relation.getRightTable())) {
                    next = relation.getRightTable();
                } else if (joined.contains(relation.getRightTable()) && !joined.contains(relation.getLeftTable())) {
                    next = relation.getLeftTable();
                } else {
                    continue;   // 两端都已连通
                }
                // ON 条件的写法与方向无关：两边列名都是现成的
                String on = relation.getLeftTable() + "." + relation.getLeftColumn()
                        + " = " + relation.getRightTable() + "." + relation.getRightColumn();
                sql.append("JOIN ").append(next).append(" ON ").append(on).append('\n');
                joined.add(next);
                if (fanOutTable == null && isManySide(relation, next)) {
                    fanOutTable = next;
                }
            }
        }
    }

    /** 这一跳是否走向「多」端。 */
    private boolean isManySide(MetaRelationEntity relation, String table) {
        RelationTypeEnumVO type = relation.getRelType();
        String many = RelationTypeEnumVO.ONE_TO_MANY == type
                ? relation.getRightTable()
                : relation.getLeftTable();
        return many != null && many.equalsIgnoreCase(table);
    }

    /** 从已连通集合出发到 target 的最短路（按关系跳数），返回沿途关系。 */
    private List<MetaRelationEntity> shortestPath(Set<String> sources, String target) {
        Map<String, MetaRelationEntity> arrivedBy = new LinkedHashMap<>();
        Map<String, String> parent = new LinkedHashMap<>();
        Set<String> visited = new LinkedHashSet<>(sources);
        Deque<String> queue = new ArrayDeque<>(sources);

        while (!queue.isEmpty()) {
            String current = queue.poll();
            if (current.equals(target)) {
                break;
            }
            for (MetaRelationEntity relation : model.getRelations()) {
                String next = null;
                if (relation.getLeftTable() != null && relation.getLeftTable().equals(current)) {
                    next = relation.getRightTable();
                } else if (relation.getRightTable() != null && relation.getRightTable().equals(current)) {
                    next = relation.getLeftTable();
                }
                if (next == null || visited.contains(next)) {
                    continue;
                }
                visited.add(next);
                parent.put(next, current);
                arrivedBy.put(next, relation);
                queue.add(next);
            }
        }

        if (!visited.contains(target)) {
            return null;
        }

        LinkedList<MetaRelationEntity> path = new LinkedList<>();
        String current = target;
        while (!sources.contains(current)) {
            MetaRelationEntity relation = arrivedBy.get(current);
            if (relation == null) {
                return null;
            }
            path.addFirst(relation);
            current = parent.get(current);
        }
        return path;
    }
}
