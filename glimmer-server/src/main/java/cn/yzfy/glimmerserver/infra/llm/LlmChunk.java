package cn.yzfy.glimmerserver.infra.llm;

/**
 * 流式增量块。last=true 的收尾块携带 usage 与实际模型（供应商流式尾包可能缺省，则字段为 null，服务层估算）。
 */
public record LlmChunk(
        String delta,
        Integer promptTokens,
        Integer completionTokens,
        String model,
        boolean last) {

    public static LlmChunk of(String delta) {
        return new LlmChunk(delta, null, null, null, false);
    }

    public static LlmChunk end(Integer promptTokens, Integer completionTokens, String model) {
        return new LlmChunk("", promptTokens, completionTokens, model, true);
    }
}
