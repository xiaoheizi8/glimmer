package cn.yzfy.glimmerserver.service;

import java.util.List;

/**
 * 记忆召回挂点（M1 先 noop，M2 换成 pgvector 实现，ChatService 不改）。
 * 返回可直接注入 prompt 的记忆片段（已解密的摘要文本）。
 */
public interface MemoryRecallService {

    List<String> recall(Long userId, String query, int topK);
}
