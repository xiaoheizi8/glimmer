package cn.yzfy.glimmerserver.service;

import cn.yzfy.glimmerserver.dto.ChatSendDTO;

/**
 * 文本对话管线（SSE 由 controller 侧的 sink 承载，service 保持 Web 无关可单测）。
 */
public interface ChatService {

    void streamChat(Long userId, ChatSendDTO dto, ChatStreamSink sink);

    /**
     * 流式输出端口：controller 用 SseEmitter 实现；测试用收集器实现。
     */
    interface ChatStreamSink {
        void meta(long conversationId, long userMessageId);

        void delta(String text);

        void memoryRef(java.util.List<String> refs);

        void done(DoneInfo info);

        void fail(Throwable e);

        record DoneInfo(long conversationId, long messageId, String model,
                        Integer promptTokens, Integer completionTokens, long totalMs) {
        }
    }
}
