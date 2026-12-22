package vip.changpeng.nl2sql.cases.support;

import vip.changpeng.nl2sql.api.dto.admin.MetaIssueDTO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateIssueVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateResultVO;
import vip.changpeng.nl2sql.types.enums.IssueSeverityEnumVO;

import java.util.ArrayList;
import java.util.List;

/** 领域自检结果 →管理台DTO。 */
public final class MetaIssueAssembler {

    private MetaIssueAssembler() {
    }

    public static List<MetaIssueDTO> toDtoList(MetaValidateResultVO result) {
        return result == null ? List.of() : result.issues().stream().map(MetaIssueAssembler::toDto).toList();
    }

    /** 保存接口用：ERROR 全量 + 只属于本次写入对象的 WARN。 */
    public static MetaIssueBundle toOwnBundle(MetaValidateResultVO result, String ownTarget) {
        if (result == null || result.issues().isEmpty()) {
            return new MetaIssueBundle(List.of(), 0);
        }
        List<MetaIssueDTO> kept = new ArrayList<>(result.issues().size());
        int otherWarn = 0;
        for (MetaValidateIssueVO raw : result.issues()) {
            MetaIssueDTO dto = toDto(raw);
            if (dto == null) {
                continue;
            }
            boolean blocking = IssueSeverityEnumVO.ERROR == severityOf(raw);
            if (blocking || ownTarget == null || ownTarget.equals(dto.getTarget())) {
                kept.add(dto);
            } else {
                otherWarn++;
            }
        }
        return new MetaIssueBundle(kept, otherWarn);
    }

    /** 级别缺失时按 WARN：宁可少报一个"必须改"，也不要凭一个空值把整页标成红色 */
    private static IssueSeverityEnumVO severityOf(MetaValidateIssueVO issue) {
        return issue.getSeverity() == null ? IssueSeverityEnumVO.WARN : issue.getSeverity();
    }

    public static MetaIssueDTO toDto(MetaValidateIssueVO issue) {
        if (issue == null) {
            return null;
        }
        IssueSeverityEnumVO severity = severityOf(issue);
        return MetaIssueDTO.builder()
                .severity(severity.getCode())
                .target(issue.getTarget())
                .message(issue.getMessage())
                .build();
    }
}
