package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.infra.rag.SpringAiEmbeddingAdapter;
import cn.yzfy.glimmerserver.service.KnowledgeService;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.rag.knowledge.SimpleKnowledge;
import io.agentscope.core.rag.model.Document;
import io.agentscope.core.rag.model.DocumentMetadata;
import io.agentscope.core.rag.model.RetrieveConfig;
import io.agentscope.core.rag.store.InMemoryStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 陪伴领域知识库：agentscope simple RAG（SimpleKnowledge + InMemoryStore）。
 * 知识量小（几十块），全内存余弦检索即可，2C4G 友好；embedding 复用 Spring AI 的
 * text-embedding-v3（经 SpringAiEmbeddingAdapter），不为知识库引第二套模型 SDK。
 * 启动后异步加载：embedding 挂了只降级（retrieve 返回空），不拖启动、不拖聊天。
 */
@Slf4j
@Service
public class KnowledgeServiceImpl implements KnowledgeService {

    private final ObjectProvider<org.springframework.ai.embedding.EmbeddingModel> embeddingModel;
    private final GlimmerProperties props;
    private final String appDir;

    private volatile SimpleKnowledge knowledge;   // null = 未就绪
    private volatile int chunkCount;

    public KnowledgeServiceImpl(ObjectProvider<org.springframework.ai.embedding.EmbeddingModel> embeddingModel,
                                GlimmerProperties props,
                                @Value("${app.dir:${user.dir}}") String appDir) {
        this.embeddingModel = embeddingModel;
        this.props = props;
        this.appDir = appDir;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!props.getKnowledge().isEnabled()) {
            log.info("knowledge base disabled");
            return;
        }
        Thread loader = new Thread(this::load, "knowledge-load");
        loader.setDaemon(true);
        loader.start();
    }

    private void load() {
        try {
            org.springframework.ai.embedding.EmbeddingModel springAiModel = embeddingModel.getIfAvailable();
            if (springAiModel == null) {
                log.warn("knowledge load skipped: no EmbeddingModel available");
                return;
            }
            GlimmerProperties.Knowledge cfg = props.getKnowledge();
            List<Document> docs = new ArrayList<>();
            Resource[] files = new PathMatchingResourcePatternResolver()
                    .getResources("classpath*:knowledge/*.md");
            for (Resource f : files) {
                String name = f.getFilename() == null ? "doc" : f.getFilename();
                String text = new String(f.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                int i = 0;
                for (String chunk : chunk(text, cfg.getChunkChars())) {
                    docs.add(new Document(DocumentMetadata.builder()
                            .content(TextBlock.builder().text(chunk).build())
                            .docId(name)
                            .chunkId(name + "#" + (i++))
                            .addPayload("title", name)
                            .build()));
                }
            }
            if (docs.isEmpty()) {
                log.warn("knowledge load: no documents found");
                return;
            }
            SimpleKnowledge k = SimpleKnowledge.builder()
                    .embeddingModel(new SpringAiEmbeddingAdapter(springAiModel, props.getMemory().getEmbeddingDim()))
                    .embeddingStore(InMemoryStore.builder()
                            .dimensions(props.getMemory().getEmbeddingDim()).build())
                    .build();
            k.addDocuments(docs).block(Duration.ofMinutes(5));
            knowledge = k;
            chunkCount = docs.size();
            log.info("knowledge base ready: files={} chunks={}", files.length, docs.size());
        } catch (Exception e) {
            // 知识库是增强项：失败只降级，聊天主链路照常
            log.warn("knowledge load failed, RAG degraded off: {}", e.toString());
        }
    }

    /** 按空行切段，段内超限再按句号切；相邻块留一句重叠保上下文 */
    static List<String> chunk(String text, int maxChars) {
        List<String> out = new ArrayList<>();
        for (String para : text.split("\\n\\s*\\n")) {
            String p = para.replaceAll("#+\\s*", "").trim();   // 去 markdown 标题符号，保留文字
            if (p.isEmpty()) {
                continue;
            }
            if (p.length() <= maxChars) {
                out.add(p);
            } else {
                int start = 0;
                while (start < p.length()) {
                    int end = Math.min(start + maxChars, p.length());
                    int cut = p.lastIndexOf('。', end);
                    if (cut <= start) {
                        cut = end;
                    }
                    out.add(p.substring(start, cut + 1).trim());
                    start = cut + 1;
                }
            }
        }
        return out;
    }

    @Override
    public List<String> retrieve(String query, int topK) {
        SimpleKnowledge k = knowledge;
        if (k == null || query == null || query.isBlank()) {
            return List.of();
        }
        try {
            List<Document> hits = k.retrieve(query, RetrieveConfig.builder()
                    .limit(Math.max(1, topK))
                    .scoreThreshold(props.getKnowledge().getMinScore())
                    .build()).block(Duration.ofSeconds(8));
            if (hits == null) {
                return List.of();
            }
            List<String> out = new ArrayList<>(hits.size());
            for (Document d : hits) {
                String t = d.getMetadata().getContentText();
                if (t != null && !t.isBlank()) {
                    out.add(t);
                }
            }
            return out;
        } catch (Exception e) {
            log.warn("knowledge retrieve degraded: {}", e.toString());
            return List.of();
        }
    }

    @Override
    public String status() {
        return knowledge == null ? "loading-or-disabled" : "ready chunks=" + chunkCount;
    }
}
