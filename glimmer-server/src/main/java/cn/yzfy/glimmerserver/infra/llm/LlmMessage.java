package cn.yzfy.glimmerserver.infra.llm;

/**
 * 对话消息（role: system / user / assistant）。网关内部再翻译为 Spring AI Message。
 * mediaUrl：本地图片绝对路径（仅 user 消息），非空则组多模态内容走视觉模型。
 */
public record LlmMessage(String role, String content, String mediaUrl) {

    public LlmMessage(String role, String content) {
        this(role, content, null);
    }

    public static LlmMessage system(String content) {
        return new LlmMessage("system", content, null);
    }

    public static LlmMessage user(String content) {
        return new LlmMessage("user", content, null);
    }

    public static LlmMessage userWithImage(String content, String mediaUrl) {
        return new LlmMessage("user", content, mediaUrl);
    }

    public static LlmMessage assistant(String content) {
        return new LlmMessage("assistant", content, null);
    }
}
