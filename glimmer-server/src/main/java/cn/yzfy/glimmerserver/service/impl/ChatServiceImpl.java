package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.common.exception.ErrorCode;
import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.dto.ChatSendDTO;
import cn.yzfy.glimmerserver.entity.Conversation;
import cn.yzfy.glimmerserver.entity.Message;
import cn.yzfy.glimmerserver.infra.llm.LlmChatRequest;
import cn.yzfy.glimmerserver.infra.llm.LlmGateway;
import cn.yzfy.glimmerserver.infra.llm.LlmMessage;
import cn.yzfy.glimmerserver.service.ChatService;
import cn.yzfy.glimmerserver.service.ConversationService;
import cn.yzfy.glimmerserver.service.ContentModerationService;
import cn.yzfy.glimmerserver.service.MemoryExtractService;
import cn.yzfy.glimmerserver.service.MemoryRecallService;
import cn.yzfy.glimmerserver.service.PersonaService;
import cn.yzfy.glimmerserver.service.UploadService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatServiceImpl implements ChatService {

    private final ConversationService conversationService;
    private final PersonaService personaService;
    private final MemoryRecallService memoryRecallService;
    private final MemoryExtractService memoryExtractService;
    private final ContentModerationService moderationService;
    private final UploadService uploadService;
    private final LlmGateway llmGateway;
    private final GlimmerProperties props;

    @Override
    public void streamChat(Long userId, ChatSendDTO dto, ChatStreamSink sink) {
        long start = System.nanoTime();

        // 0) 附件校验（有图必须能解析到真实文件，否则 400）
        String imageAbs = null;
        boolean hasImage = dto.getImageUrl() != null && !dto.getImageUrl().isBlank();
        if (hasImage) {
            imageAbs = uploadService.resolveAbsPath(dto.getImageUrl());
            if (imageAbs == null) {
                throw BizException.of(ErrorCode.PARAM_ERROR);
            }
        }

        Conversation conv = conversationService.ensureConversation(
                userId, dto.getConversationId(), dto.getContent(), "chat", dto.getPersonaCode());

        // 1) 用户消息落库（密文 + 幂等；图片 URL 进 meta 供历史回显）
        Map<String, Object> userMeta = hasImage ? Map.of("image", dto.getImageUrl()) : null;
        Message userMsg = conversationService.appendUserMessage(
                conv, dto.getContent(), dto.getClientMsgId(), hasImage ? "image" : "text", userMeta);
        sink.meta(conv.getId(), userMsg.getId());

        // 2) 输入审核
        if (!moderationService.passInput(dto.getContent())) {
            sink.fail(BizException.of(ErrorCode.MODERATION_REJECTED));
            return;
        }

        // 3) 记忆召回（有图时用配文做查询；图片内容进库放 M2 后半：对视觉描述再 embed）
        List<String> memories = memoryRecallService.recall(
                userId, dto.getContent(), props.getMemory().getTopK());
        if (!memories.isEmpty()) {
            sink.memoryRef(memories);
        }

        // 4) 组装 prompt：system(persona+记忆) + 历史窗口（当前输入已在库中）
        List<LlmMessage> msgs = new ArrayList<>();
        msgs.add(LlmMessage.system(buildSystemPrompt(conv.getPersonaCode(), memories)));
        for (ConversationService.PlainMessage pm :
                conversationService.decryptedContext(conv.getId(), props.getChat().getHistoryWindow())) {
            msgs.add(new LlmMessage(pm.role(), pm.content()));
        }
        // 最后一条 user 消息挂上图片（历史里的旧图以文字占位，不重复送视觉 token）
        if (hasImage && !msgs.isEmpty()) {
            int last = msgs.size() - 1;
            LlmMessage lm = msgs.get(last);
            if ("user".equals(lm.role())) {
                msgs.set(last, LlmMessage.userWithImage(lm.content(), imageAbs));
            }
        }

        String routeReason;
        String model = null;
        if (hasImage) {
            routeReason = "vision";
            model = props.getChat().getVisionModel();
        } else {
            routeReason = dto.getContent().length() <= props.getRouting().getChitchatMaxChars()
                    ? "chitchat" : "default";
        }
        LlmChatRequest req = new LlmChatRequest(model, null, msgs, routeReason, userId, conv.getId());

        // 5) 流式推理 -> 透传 SSE；结束后助手消息落库
        StringBuilder acc = new StringBuilder();
        AtomicInteger pt = new AtomicInteger();
        AtomicInteger ct = new AtomicInteger();
        AtomicReference<String> usedModel = new AtomicReference<>();
        try {
            llmGateway.streamChat(req)
                    .doOnNext(c -> {
                        if (c.last()) {
                            if (c.promptTokens() != null) pt.set(c.promptTokens());
                            if (c.completionTokens() != null) ct.set(c.completionTokens());
                            if (c.model() != null && !c.model().isEmpty()) usedModel.set(c.model());
                        } else if (c.delta() != null && !c.delta().isEmpty()) {
                            acc.append(c.delta());
                            sink.delta(c.delta());
                        }
                    })
                    .blockLast(Duration.ofSeconds(props.getChat().getSseTimeoutSeconds()));
        } catch (BizException e) {
            sink.fail(e);
            return;
        } catch (Exception e) {
            log.warn("chat stream aborted: {}", e.toString());
            sink.fail(BizException.of(ErrorCode.LLM_UNAVAILABLE));
            return;
        }
        if (acc.isEmpty()) {
            sink.fail(BizException.of(ErrorCode.LLM_UNAVAILABLE));
            return;
        }

        Map<String, Object> meta = new HashMap<>();
        meta.put("route", routeReason);
        meta.put("promptTokens", pt.get());
        meta.put("completionTokens", ct.get());
        Message assistant = conversationService.appendAssistantMessage(conv, acc.toString(), meta, "text");

        // 6) 记忆管家：够轮次就异步入队提炼（绝不阻塞 SSE done）
        memoryExtractService.enqueueIfDue(userId, conv.getId());

        sink.done(new ChatStreamSink.DoneInfo(conv.getId(), assistant.getId(),
                usedModel.get() != null ? usedModel.get() : props.getChat().getDefaultModel(),
                pt.get(), ct.get(), (System.nanoTime() - start) / 1_000_000));
    }

    private String buildSystemPrompt(String personaCode, List<String> memories) {
        StringBuilder sb = new StringBuilder(personaService.getSystemPrompt(personaCode));
        if (memories != null && !memories.isEmpty()) {
            sb.append("\n\n关于这位用户的长期记忆（自然地体现，不要逐条复述）：\n");
            for (String m : memories) {
                sb.append("◈ ").append(m).append('\n');
            }
        }
        return sb.toString();
    }
}
