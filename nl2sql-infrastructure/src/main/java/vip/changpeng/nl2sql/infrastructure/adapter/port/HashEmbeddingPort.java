package vip.changpeng.nl2sql.infrastructure.adapter.port;

import vip.changpeng.nl2sql.domain.retrieval.adapter.port.IEmbeddingPort;

import java.util.ArrayList;
import java.util.List;

/** 确定性哈希向量（hashing trick）。 */
public class HashEmbeddingPort implements IEmbeddingPort {

    /** 模式名。 */
    public static final String MODE = "hash";

    /** 单 token 的第二个投递位置的权重：降低哈希碰撞带来的噪声 */
    private static final float SECOND_SLOT_WEIGHT = 0.5f;

    private final int dimension;

    public HashEmbeddingPort(int dimension) {
        this.dimension = dimension;
    }

    @Override
    public float[] embed(String text) {
        float[] vector = new float[dimension];
        List<String> tokens = tokenize(text);
        for (String token : tokens) {
            int hash = token.hashCode();
            int first = Math.floorMod(hash, dimension);
            float sign = ((hash >>> 15) & 1) == 0 ? 1.0f : -1.0f;
            vector[first] += sign;

            int second = Math.floorMod(hash * 31 + 17, dimension);
            vector[second] += sign * SECOND_SLOT_WEIGHT;
        }
        return normalize(vector);
    }

    @Override
    public List<float[]> embedAll(List<String> texts) {
        List<float[]> out = new ArrayList<>(texts.size());
        texts.forEach(text -> out.add(embed(text)));
        return out;
    }

    @Override
    public int dimension() {
        return dimension;
    }

    @Override
    public String mode() {
        return MODE;
    }

    @Override
    public boolean realModel() {
        return false;
    }

    /** 单位化：余弦相似度只看方向，不归一的话长文本会因为模长大而占优 */
    private float[] normalize(float[] vector) {
        double sum = 0;
        for (float value : vector) {
            sum += (double) value * value;
        }
        if (sum <= 0) {
            return vector;
        }
        float inverse = (float) (1.0 / Math.sqrt(sum));
        for (int i = 0; i < vector.length; i++) {
            vector[i] *= inverse;
        }
        return vector;
    }

    /** 分词：英文按整词 + 中文按 2-gram。 */
    private List<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> tokens = new ArrayList<>();
        String normalized = text.toLowerCase().replaceAll("[\\p{Punct}\\s]+", " ").trim();
        for (String part : normalized.split(" ")) {
            if (part.isEmpty()) {
                continue;
            }
            tokens.add(part);
            for (int i = 0; i + 1 < part.length(); i++) {
                tokens.add(part.substring(i, i + 2));
            }
        }
        return tokens;
    }
}
