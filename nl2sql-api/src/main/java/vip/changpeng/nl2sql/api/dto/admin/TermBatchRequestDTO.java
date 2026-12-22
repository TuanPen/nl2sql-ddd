package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 批量导入词条。 */
@Data
public class TermBatchRequestDTO {

    private List<TermRequestDTO> items = new ArrayList<>();
}
