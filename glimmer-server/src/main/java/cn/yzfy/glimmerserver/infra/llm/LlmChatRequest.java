package cn.yzfy.glimmerserver.infra.llm;

import java.util.List;

/**
 * 一次推理请求。model 为空则用配置默认；temperature 为空用 starter 默认。
 *
 * @param routeReason 路由原因（chitchat/reasoning/vision/fallback），落账单
 */
public record LlmChatRequest(
        String model,
        Double temperature,
        List<LlmMessage> messages,
        String routeReason,
        Long userId,
        Long conversationId) {

    public static LlmChatRequest of(List<LlmMessage> messages, Long userId, Long conversationId) {
        return new LlmChatRequest(null, null, messages, "default", userId, conversationId);
    }
}
