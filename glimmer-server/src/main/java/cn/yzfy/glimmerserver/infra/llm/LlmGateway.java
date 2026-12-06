package cn.yzfy.glimmerserver.infra.llm;

import reactor.core.publisher.Flux;

/**
 * LLM 推理统一网关（选型 §3.3：业务层不直接触碰 Spring AI/供应商 SDK）。
 * <p>
 * 职责：调用组装、超时、计费埋点（model_call_log）、未来的路由/降级都在此收敛。
 * 业务 service 只依赖本接口——豆包接入（M4）新增实现或在此路由，上层零改动。
 */
public interface LlmGateway {

    /**
     * 流式对话。每个元素为一段增量文本；完成信号由 Flux 语义表达。
     * 实现内部负责记录调用日志（含失败）。
     */
    Flux<LlmChunk> streamChat(LlmChatRequest request);

    /**
     * 阻塞对话（摘要/抽取/critic 等非实时链路用）。
     */
    LlmReply chat(LlmChatRequest request);
}
