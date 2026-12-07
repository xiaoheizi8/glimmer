package cn.yzfy.glimmerserver.service;

import cn.yzfy.glimmerserver.entity.Conversation;

/**
 * 主动触发 Agent（三 Agent 架构之三号的 MVP）：定时扫描静默用户，
 * 基于人格 + 真实记忆生成一条轻量关怀，写入其活跃会话（客户端下次同步可见）。
 */
public interface CareTriggerService {

    /** 扫一轮候选并尝试发送（开关/免打扰/限流全在内部）。 */
    void scanOnce();

    /** 为指定用户-会话生成并落库一条关怀（内部使用，测试可直接驱动）。 */
    Conversation fireFor(Conversation conv, Long lastMessageId);
}
