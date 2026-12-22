package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 批量导入回执。 */
@Data
@Builder
public class TermBatchAckDTO {

    private boolean ok;

    private String dataset;

    private int saved;

    /** 按自然键覆盖的既有行数 */
    private int overwritten;

    /** 行错误。 */
    private List<Error> errors;

    @Data
    @Builder
    public static class Error {
        private int index;
        private String term;
        private String message;
    }
}
