package cn.yzfy.glimmerserver.service;

import java.util.List;

/**
 * 陪伴领域知识库（RAG）：共享方法论知识，与用户长期记忆严格分离——
 * 记忆是"这个用户的事实"（加密、按人隔离），知识是"怎么陪"（公开、全员共用）。
 */
public interface KnowledgeService {

    /** 检索与 query 最相关的知识片段；未启用/失败时返回空列表，绝不抛异常影响主链路 */
    List<String> retrieve(String query, int topK);

    /** 知识库状态（管理端/自检用）：块数、是否就绪 */
    String status();
}
