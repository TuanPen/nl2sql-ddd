package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IExampleRepository;
import vip.changpeng.nl2sql.infrastructure.dao.IExampleDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.ExamplePO;

import java.util.Arrays;
import java.util.List;

/** 示例库仓储实现。 */
@Repository
public class ExampleRepository implements IExampleRepository {

    private static final String ARRAY_DELIMITER = "|";

    @Resource
    private IExampleDao exampleDao;

    @Override
    public List<ExampleEntity> list(String datasetCode, Long tenantId, String kind) {
        return exampleDao.selectByDataset(datasetCode, tenantId, StringUtils.trimToNull(kind))
                .stream().map(this::toEntity).toList();
    }

    @Override
    public long insert(String datasetCode, Long tenantId, ExampleEntity example) {
        ExamplePO po = new ExamplePO();
        po.setDatasetId(datasetCode);
        po.setTenantId(tenantId);
        // 默认 seed：前端不传时按"人工登记的"落库。
        po.setKind(StringUtils.defaultIfBlank(example.getKind(), "seed"));
        po.setQuestion(example.getQuestion());
        po.setMetric(example.getMetric());
        po.setTags(join(example.getTags()));
        po.setIr(example.getIr());
        po.setSqlText(example.getSqlText());
        po.setSource(StringUtils.defaultIfBlank(example.getSource(), "manual"));
        po.setSourceLogId(example.getSourceLogId());
        po.setEnabled(example.getEnabled() == null || example.getEnabled());
        po.setOrd(example.getOrd() == null ? 0 : example.getOrd());
        exampleDao.insert(po);
        return po.getId() == null ? 0L : po.getId();
    }

    @Override
    public int delete(long id, String datasetCode, Long tenantId) {
        return exampleDao.deleteById(id, datasetCode, tenantId);
    }

    private ExampleEntity toEntity(ExamplePO po) {
        return ExampleEntity.builder()
                .id(po.getId())
                .datasetCode(po.getDatasetId())
                .kind(po.getKind())
                .question(po.getQuestion())
                .metric(po.getMetric())
                .tags(split(po.getTags()))
                .ir(po.getIr())
                .sqlText(po.getSqlText())
                .source(po.getSource())
                .sourceLogId(po.getSourceLogId())
                .enabled(po.getEnabled())
                .ord(po.getOrd())
                .revision(po.getRevision())
                .build();
    }

    private String join(List<String> values) {
        if (values == null || values.isEmpty()) {
            return "";
        }
        return values.stream().filter(StringUtils::isNotBlank).map(String::trim)
                .reduce((a, b) -> a + ARRAY_DELIMITER + b).orElse("");
    }

    private List<String> split(String value) {
        if (StringUtils.isBlank(value)) {
            return List.of();
        }
        return Arrays.stream(value.split("\\" + ARRAY_DELIMITER))
                .map(String::trim).filter(StringUtils::isNotBlank).toList();
    }
}
