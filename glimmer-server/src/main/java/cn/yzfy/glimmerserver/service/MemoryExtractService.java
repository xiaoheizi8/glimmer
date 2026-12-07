package cn.yzfy.glimmerserver.service;

/**
 * 记忆管家 Agent（三 Agent 架构之二号）：对话热路径外异步提炼长期记忆。
 * 链路：每 N 轮 enqueue → memory_outbox → 调度 drain → LLM 结构化提炼 → 去重/加密/embedding → memory_item。
 */
public interface MemoryExtractService {

    /** 助手消息落库后调用：满足轮次阈值且无待处理任务时入队（幂等、绝不抛错）。 */
    void enqueueIfDue(Long userId, Long conversationId);

    /** 手动排空一批（调度器与测试用），返回处理条数。 */
    int drainOnce();
}
