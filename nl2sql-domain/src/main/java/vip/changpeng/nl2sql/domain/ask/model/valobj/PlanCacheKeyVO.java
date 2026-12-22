package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.Locale;

/** 计划缓存的 key。 */
@Getter
public class PlanCacheKeyVO {

    /** 计划格式版本。 */
    public static final String PLAN_FORMAT_VERSION = "1";

    /** 三个字段之间用不可见字符分隔，避免"字段内容里正好含分隔符"拼出同一个 key */
    private static final char SEPARATOR = '\u0001';

    private final String datasetCode;

    private final long tenantId;

    /** 归一化后的问句 */
    private final String questionNorm;

    private final String modelTier;

    /** 计划格式：版本 + 提示词形状 */
    private final String planFormat;

    /** 语义层内容指纹 */
    private final String semanticDigest;

    public PlanCacheKeyVO(String datasetCode, long tenantId, String question, String modelTier,
                          String promptProfile, String semanticDigest) {
        if (StringUtils.isBlank(datasetCode)) {
            throw new IllegalArgumentException("计划缓存 key 缺少数据集");
        }
        String normalized = normalizeQuestion(question);
        if (normalized.isEmpty()) {
            // 空问句会拼出一个所有空输入共用的 key，等于让第一个空请求决定后面所有人的计划
            throw new IllegalArgumentException("计划缓存 key 的问句归一化后为空");
        }
        this.datasetCode = datasetCode;
        this.tenantId = tenantId;
        this.questionNorm = normalized;
        this.modelTier = StringUtils.defaultIfBlank(modelTier, "unknown");
        this.planFormat = "v" + PLAN_FORMAT_VERSION + ":"
                + StringUtils.defaultIfBlank(promptProfile, "default");
        this.semanticDigest = StringUtils.defaultIfBlank(semanticDigest, "no-digest");
    }

    /** 进库的 key：六个维度的 sha256 */
    public String cacheKey() {
        return sha256(canonical());
    }

    /** 拼成唯一字符串（不含哈希）。 */
    public String canonical() {
        StringBuilder sb = new StringBuilder(256);
        sb.append(datasetCode).append(SEPARATOR)
                .append(tenantId).append(SEPARATOR)
                .append(modelTier).append(SEPARATOR)
                .append(planFormat).append(SEPARATOR)
                .append(semanticDigest).append(SEPARATOR)
                .append(questionNorm);
        return sb.toString();
    }

    /** 日志用：不含哈希原文，但能一眼看出是哪个数据集、哪个档位 */
    public String describe() {
        return "dataset=" + datasetCode + " tenant=" + tenantId + " tier=" + modelTier
                + " format=" + planFormat + " digest=" + semanticDigest;
    }

    /** 问句归一化：只做 不影响语义 的归一，绝不做同义词改写。 */
    public static String normalizeQuestion(String raw) {
        if (raw == null) {
            return "";
        }
        String text = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim();
        if (text.isEmpty()) {
            return "";
        }
        text = text.replaceAll("\\s+", " ");
        // 只剥句尾：内部标点（如「华东/华南」）承载语义，不能动
        text = text.replaceAll("[\\s。？?！!，,、;；:：]+$", "");
        return text.toLowerCase(Locale.ROOT);
    }

    private static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            // JDK 必须提供 SHA-256；走到这里说明运行环境被人动过，不能静默退化成弱哈希
            throw new IllegalStateException("运行环境缺少 SHA-256", e);
        }
    }
}
