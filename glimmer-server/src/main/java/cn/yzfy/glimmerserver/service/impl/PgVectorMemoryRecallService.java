package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.common.util.PgText;
import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.entity.MemoryItem;
import cn.yzfy.glimmerserver.mapper.MemoryItemMapper;
import cn.yzfy.glimmerserver.service.CryptoService;
import cn.yzfy.glimmerserver.service.MemoryRecallService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * pgvector 真召回（顶掉 M1 的 Noop）：embedding 余弦 top-K + 相似度阈值 + heat 过滤。
 * 任何异常一律降级为空结果——记忆是锦上添花，绝不能把聊天拖下水。
 */
@Slf4j
@Service
@Primary
@RequiredArgsConstructor
public class PgVectorMemoryRecallService implements MemoryRecallService {

    private final MemoryItemMapper memoryItemMapper;
    private final ObjectProvider<EmbeddingModel> embeddingModel;
    private final CryptoService cryptoService;
    private final GlimmerProperties props;

    @Override
    public List<String> recall(Long userId, String query, int topK) {
        if (userId == null || query == null || query.isBlank() || topK <= 0) {
            return List.of();
        }
        try {
            long t0 = System.nanoTime();
            float[] vec = requireEmbedding().embed(query);
            List<MemoryItem> rows = memoryItemMapper.searchTop(
                    userId, PgText.vector(vec), topK, props.getMemory().getMinHeat());
            double threshold = props.getMemory().getSimilarityThreshold();
            List<String> out = new ArrayList<>();
            List<Long> hitIds = new ArrayList<>();
            for (MemoryItem r : rows) {
                if (r.getScore() != null && r.getScore() < threshold) {
                    continue;
                }
                String plain = cryptoService.decrypt(r.getSummaryEnc());
                if (plain != null && !plain.isBlank()) {
                    out.add(plain);
                    hitIds.add(r.getId());
                }
            }
            if (!hitIds.isEmpty()) {
                try {
                    memoryItemMapper.touchUsed(hitIds);   // 衰减豁免 + recency 依据
                } catch (Exception ignore) {
                    // 记账失败不影响召回
                }
            }
            log.debug("recall user={} hits={}/{} scores={} in {}ms", userId, out.size(), rows.size(),
                    rows.stream().map(r -> String.format("%.3f", r.getScore())).toList(),
                    (System.nanoTime() - t0) / 1_000_000);
            return out;
        } catch (Exception e) {
            log.warn("recall degraded user={}: {}", userId, e.toString());
            return List.of();
        }
    }

    /** 软依赖：embedding 未装配（如测试 profile=none）时走 catch 降级，不炸容器。 */
    private EmbeddingModel requireEmbedding() {
        EmbeddingModel m = embeddingModel.getIfAvailable();
        if (m == null) {
            throw new IllegalStateException("embedding model unavailable");
        }
        return m;
    }
}
