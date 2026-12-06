package cn.yzfy.glimmerserver.infra.llm;

/**
 * 对话消息（role: system / user / assistant）。网关内部再翻译为 Spring AI Message。
 */
public record LlmMessage(String role, String content) {

    public static LlmMessage system(String content) {
        return new LlmMessage("system", content);
    }

    public static LlmMessage user(String content) {
        return new LlmMessage("user", content);
    }

    public static LlmMessage assistant(String content) {
        return new LlmMessage("assistant", content);
    }
}
