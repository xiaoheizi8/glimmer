package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.common.api.PageResult;
import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.common.exception.ErrorCode;
import cn.yzfy.glimmerserver.common.util.BeanCopyUtils;
import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.entity.Conversation;
import cn.yzfy.glimmerserver.entity.Message;
import cn.yzfy.glimmerserver.mapper.ConversationMapper;
import cn.yzfy.glimmerserver.mapper.MessageMapper;
import cn.yzfy.glimmerserver.service.ConversationService;
import cn.yzfy.glimmerserver.service.CryptoService;
import cn.yzfy.glimmerserver.service.PersonaService;
import cn.yzfy.glimmerserver.vo.ConversationVO;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ConversationServiceImpl implements ConversationService {

    private final ConversationMapper conversationMapper;
    private final MessageMapper messageMapper;
    private final CryptoService cryptoService;
    private final PersonaService personaService;
    private final GlimmerProperties props;

    @Override
    public Conversation ensureConversation(Long userId, Long conversationId, String firstText, String channel) {
        return ensureConversation(userId, conversationId, firstText, channel, null);
    }

    @Override
    public Conversation ensureConversation(Long userId, Long conversationId, String firstText,
                                           String channel, String personaCode) {
        return ensureConversation(userId, conversationId, firstText, channel, personaCode, false);
    }

    @Override
    public Conversation ensureConversation(Long userId, Long conversationId, String firstText,
                                           String channel, String personaCode, boolean forceNew) {
        if (conversationId != null) {
            return requireOwned(userId, conversationId);
        }
        String ch = channel == null ? "chat" : channel;
        String persona = (personaCode == null || personaCode.isBlank())
                ? props.getPersona().getDefaultId() : personaCode;
        if (personaCode != null && !personaCode.isBlank()) {
            personaService.validateUsable(userId, persona);   // 自定义人格防越权引用
        }
        if (("chat".equals(ch) || "voice".equals(ch)) && !forceNew) {
            // 一人格一活跃线程：复用该人格最近的会话（语音通话也续在同一线程）
            Conversation exist = conversationMapper.selectOne(Wrappers.<Conversation>lambdaQuery()
                    .eq(Conversation::getUserId, userId)
                    .eq(Conversation::getPersonaCode, persona)
                    .eq(Conversation::getChannel, ch)
                    .orderByDesc(Conversation::getLastMessageAt)
                    .last("limit 1"));
            if (exist != null) {
                return exist;
            }
        }
        Conversation c = new Conversation();
        c.setUserId(userId);
        c.setPersonaCode(persona);
        c.setChannel(ch);
        c.setTitle(firstText.length() > 16 ? firstText.substring(0, 16) : firstText);
        c.setMessageCount(0);
        c.setLastMessageAt(OffsetDateTime.now());
        conversationMapper.insert(c);
        return c;
    }

    @Override
    public Conversation createConversation(Long userId, String personaCode) {
        String persona = (personaCode == null || personaCode.isBlank())
                ? props.getPersona().getDefaultId() : personaCode;
        if (personaCode != null && !personaCode.isBlank()) {
            personaService.validateUsable(userId, persona);
        }
        Conversation c = new Conversation();
        c.setUserId(userId);
        c.setPersonaCode(persona);
        c.setChannel("chat");
        c.setTitle("新对话");
        c.setMessageCount(0);
        c.setLastMessageAt(OffsetDateTime.now());
        conversationMapper.insert(c);
        return c;
    }

    @Override
    public Message appendUserMessage(Conversation conv, String content, String clientMsgId, String kind) {
        return appendUserMessage(conv, content, clientMsgId, kind, null);
    }

    @Override
    public Message appendUserMessage(Conversation conv, String content, String clientMsgId,
                                     String kind, Map<String, Object> meta) {
        if (clientMsgId != null && !clientMsgId.isBlank()) {
            Message exist = messageMapper.selectOne(Wrappers.<Message>lambdaQuery()
                    .eq(Message::getConversationId, conv.getId())
                    .eq(Message::getClientMsgId, clientMsgId).last("limit 1"));
            if (exist != null) {
                return exist; // 幂等：重传直接命中已有行
            }
        }
        Message m = new Message();
        m.setConversationId(conv.getId());
        m.setRole("user");
        m.setKind(kind == null ? "text" : kind);
        m.setContentEnc(cryptoService.encrypt(content));
        m.setContentMeta(meta == null ? new HashMap<>() : new HashMap<>(meta));
        m.setClientMsgId(clientMsgId == null || clientMsgId.isBlank() ? null : clientMsgId);
        try {
            messageMapper.insert(m);
        } catch (DuplicateKeyException dup) {
            return messageMapper.selectOne(Wrappers.<Message>lambdaQuery()
                    .eq(Message::getConversationId, conv.getId())
                    .eq(Message::getClientMsgId, clientMsgId).last("limit 1"));
        }
        touch(conv.getId(), 1);
        return m;
    }

    @Override
    public Message appendAssistantMessage(Conversation conv, String content, Map<String, Object> meta, String kind) {
        Message m = new Message();
        m.setConversationId(conv.getId());
        m.setRole("assistant");
        m.setKind(kind == null ? "text" : kind);
        m.setContentEnc(cryptoService.encrypt(content));
        m.setContentMeta(meta == null ? new HashMap<>() : new HashMap<>(meta));
        messageMapper.insert(m);
        touch(conv.getId(), 1);
        return m;
    }

    @Override
    public List<Message> recentRawMessages(Long conversationId, int limit) {
        List<Message> list = messageMapper.selectList(Wrappers.<Message>lambdaQuery()
                .eq(Message::getConversationId, conversationId)
                .orderByDesc(Message::getId).last("limit " + limit));
        Collections.reverse(list);
        return list;
    }

    @Override
    public List<PlainMessage> decryptedContext(Long conversationId, int limit) {
        List<PlainMessage> out = new ArrayList<>();
        for (Message m : recentRawMessages(conversationId, limit)) {
            String plain = cryptoService.decrypt(m.getContentEnc());
            if (plain == null) {
                continue;
            }
            if (!"user".equals(m.getRole()) && !"assistant".equals(m.getRole())) {
                continue;
            }
            out.add(new PlainMessage(m.getRole(), plain));
        }
        return out;
    }

    @Override
    public PageResult<ConversationVO> page(Long userId, long current, long size) {
        Page<Conversation> p = conversationMapper.selectPage(new Page<>(current, Math.min(size, 50)),
                Wrappers.<Conversation>lambdaQuery()
                        .eq(Conversation::getUserId, userId)
                        .orderByDesc(Conversation::getLastMessageAt));
        return PageResult.of(p, c -> BeanCopyUtils.copy(c, ConversationVO.class));
    }

    @Override
    public List<Message> syncAfterCursor(Long userId, Long conversationId, long cursor, int limit) {
        requireOwned(userId, conversationId);
        return messageMapper.selectList(Wrappers.<Message>lambdaQuery()
                .eq(Message::getConversationId, conversationId)
                .gt(Message::getId, cursor)
                .orderByAsc(Message::getId).last("limit " + Math.min(limit, 200)));
    }

    @Override
    public Conversation requireOwned(Long userId, Long conversationId) {
        Conversation c = conversationMapper.selectById(conversationId);
        if (c == null) {
            throw BizException.of(ErrorCode.CONVERSATION_NOT_FOUND);
        }
        if (!c.getUserId().equals(userId)) {
            throw BizException.of(ErrorCode.FORBIDDEN);
        }
        return c;
    }

    /** 计数与活跃时间原子更新 */
    private void touch(Long convId, int delta) {
        conversationMapper.update(null, Wrappers.<Conversation>lambdaUpdate()
                .eq(Conversation::getId, convId)
                .setSql("message_count = message_count + " + delta)
                .set(Conversation::getLastMessageAt, OffsetDateTime.now()));
    }
}
