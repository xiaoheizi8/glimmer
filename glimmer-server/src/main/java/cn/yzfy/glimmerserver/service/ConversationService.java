package cn.yzfy.glimmerserver.service;

import cn.yzfy.glimmerserver.common.api.PageResult;
import cn.yzfy.glimmerserver.entity.Conversation;
import cn.yzfy.glimmerserver.entity.Message;
import cn.yzfy.glimmerserver.vo.ConversationVO;

import java.util.List;
import java.util.Map;

/**
 * 会话与消息：写入即加密，读取解密；游标同步 + 计数反范式。
 */
public interface ConversationService {

    /** id 为空则新建会话（title 取首条消息截断）；非空校验属主。 */
    Conversation ensureConversation(Long userId, Long conversationId, String firstText, String channel);

    /**
     * 同上；conversationId 为空且 personaCode 非空时，优先复用该人格最近的 chat 会话
     * （一人格一活跃线程），没有才新建。personaCode 空走默认人格。
     */
    Conversation ensureConversation(Long userId, Long conversationId, String firstText,
                                    String channel, String personaCode);

    /**
     * 同上 + forceNew：跳过人格会话复用，强制开新线程（会话列表「新建对话」用）。
     */
    Conversation ensureConversation(Long userId, Long conversationId, String firstText,
                                    String channel, String personaCode, boolean forceNew);

    /** 显式新建空会话（会话列表「新建对话」；title 首条消息后再定）。 */
    Conversation createConversation(Long userId, String personaCode);

    /** 用户消息落库；clientMsgId 重复时幂等返回已存行。 */
    Message appendUserMessage(Conversation conv, String content, String clientMsgId, String kind);

    /** 带 meta（图片消息存 {"image": "/uploads/..."}，历史同步可回显） */
    Message appendUserMessage(Conversation conv, String content, String clientMsgId,
                              String kind, java.util.Map<String, Object> meta);

    /** 助手消息落库（meta 明文：model/token/延迟/路由）。 */
    Message appendAssistantMessage(Conversation conv, String content, Map<String, Object> meta, String kind);

    /** 最近 limit 条（按 id 正序返回，密文不解——给组装 prompt 用 decryptedRecent）。 */
    List<Message> recentRawMessages(Long conversationId, int limit);

    /** 解密后的上下文消息（role,plainContent）。 */
    record PlainMessage(String role, String content) {
    }

    List<PlainMessage> decryptedContext(Long conversationId, int limit);

    PageResult<ConversationVO> page(Long userId, long current, long size);

    /** Room 同步：id > cursor 正序 limit 条，content 已解密。 */
    List<Message> syncAfterCursor(Long userId, Long conversationId, long cursor, int limit);

    Conversation requireOwned(Long userId, Long conversationId);
}
