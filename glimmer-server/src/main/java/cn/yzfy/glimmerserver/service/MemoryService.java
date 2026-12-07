package cn.yzfy.glimmerserver.service;

import cn.yzfy.glimmerserver.vo.MemoryVO;

import java.util.List;

/**
 * 记忆管理（PRD「记忆可见可删」：用户能浏览/搜索/置顶/删除自己的长期记忆）。
 */
public interface MemoryService {

    /** 列表：pinned 优先 + created_at 倒序。 */
    List<MemoryVO> list(Long userId, int limit);

    /** 语义搜索（复用 pgvector + 热度阈值同 recall 逻辑，但返回带 id 的完整 VO）。 */
    List<MemoryVO> search(Long userId, String query, int topK);

    /** 置顶/取消。 */
    void setPinned(Long userId, Long memoryId, boolean pinned);

    /** 删除（用户行使遗忘权）。 */
    void delete(Long userId, Long memoryId);
}
