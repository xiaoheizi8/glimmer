package cn.yzfy.glimmerserver.infra.rag;

import io.agentscope.core.embedding.EmbeddingModel;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.TextBlock;
import reactor.core.publisher.Mono;

/**
 * Spring AI EmbeddingModel -> AgentScope EmbeddingModel 适配。
 * 复用已配置的 text-embedding-v3（DashScope compatible-mode），不引 agentscope 自带模型 SDK。
 */
public class SpringAiEmbeddingAdapter implements EmbeddingModel {

    private final org.springframework.ai.embedding.EmbeddingModel delegate;
    private final int dimensions;

    public SpringAiEmbeddingAdapter(org.springframework.ai.embedding.EmbeddingModel delegate, int dimensions) {
        this.delegate = delegate;
        this.dimensions = dimensions;
    }

    @Override
    public Mono<double[]> embed(ContentBlock block) {
        String text = block instanceof TextBlock t ? t.getText() : String.valueOf(block);
        return Mono.fromCallable(() -> {
            float[] vec = delegate.embed(text);
            double[] out = new double[vec.length];
            for (int i = 0; i < vec.length; i++) {
                out[i] = vec[i];
            }
            return out;
        });
    }

    @Override
    public String getModelName() {
        return "spring-ai-delegate";
    }

    @Override
    public int getDimensions() {
        return dimensions;
    }
}
