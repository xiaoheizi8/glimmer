package cn.yzfy.glimmerserver.infra.llm;

/**
 * 阻塞调用聚合结果。
 */
public record LlmReply(
        String content,
        String model,
        Integer promptTokens,
        Integer completionTokens,
        int totalMs) {
}
