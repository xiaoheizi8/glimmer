package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.common.exception.ErrorCode;
import cn.yzfy.glimmerserver.common.util.StickerMarkers;
import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.dto.ChatSendDTO;
import cn.yzfy.glimmerserver.entity.Conversation;
import cn.yzfy.glimmerserver.entity.Message;
import cn.yzfy.glimmerserver.infra.llm.LlmChatRequest;
import cn.yzfy.glimmerserver.infra.llm.LlmGateway;
import cn.yzfy.glimmerserver.infra.llm.LlmMessage;
import cn.yzfy.glimmerserver.infra.llm.StickerStreamFilter;
import cn.yzfy.glimmerserver.service.ChatService;
import cn.yzfy.glimmerserver.service.ConversationService;
import cn.yzfy.glimmerserver.service.ContentModerationService;
import cn.yzfy.glimmerserver.service.KnowledgeService;
import cn.yzfy.glimmerserver.service.MemoryExtractService;
import cn.yzfy.glimmerserver.service.MemoryRecallService;
import cn.yzfy.glimmerserver.service.PersonaService;
import cn.yzfy.glimmerserver.service.StickerService;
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
    private final KnowledgeService knowledgeService;
    private final ContentModerationService moderationService;
    private final UploadService uploadService;
    private final StickerService stickerService;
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
                userId, dto.getConversationId(), dto.getContent(), "chat", dto.getPersonaCode(),
                Boolean.TRUE.equals(dto.getForceNew()));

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

        // 3) 记忆召回（有图时用配文做查询；SSE 只发条数，记忆原文不出服务端）
        List<String> memories = memoryRecallService.recall(
                userId, dto.getContent(), props.getMemory().getTopK());
        if (!memories.isEmpty()) {
            sink.memoryRef(memories.size());
        }

        // 3.5) 路由决策先行：表情包协议只对 Qwen 注入（豆包角色模型实测 0/3 遵从，注入反被模仿）
        String routeReason;
        String model = null;
        if (hasImage) {
            routeReason = "vision";
            model = props.getChat().getVisionModel();
        } else {
            routeReason = dto.getContent().length() <= props.getRouting().getChitchatMaxChars()
                    ? "chitchat" : "default";
        }
        boolean stickerOn = stickerService.enabled() && !"chitchat".equals(routeReason);

        // 4) 组装 prompt：system(persona+记忆+知识+事实纪律) + 历史窗口（当前输入已在库中）
        //    assistant 历史里的表情标记/裸 URL 必须清洗（防模仿裸吐，见 StickerMarkers）
        List<LlmMessage> msgs = new ArrayList<>();
        msgs.add(LlmMessage.system(buildSystemPrompt(
                conv.getPersonaCode(), memories, knowledgeService.retrieve(
                        dto.getContent(), props.getKnowledge().getTopK()), hasImage, stickerOn)));
        for (ConversationService.PlainMessage pm :
                conversationService.decryptedContext(conv.getId(), props.getChat().getHistoryWindow())) {
            if ("assistant".equals(pm.role())) {
                msgs.add(new LlmMessage("assistant", StickerMarkers.sanitize(pm.content())));
            } else {
                msgs.add(new LlmMessage(pm.role(), pm.content()));
            }
        }
        // 最后一条 user 消息挂上图片（历史里的旧图以文字占位，不重复送视觉 token）
        if (hasImage && !msgs.isEmpty()) {
            int last = msgs.size() - 1;
            LlmMessage lm = msgs.get(last);
            if ("user".equals(lm.role())) {
                msgs.set(last, LlmMessage.userWithImage(lm.content(), imageAbs));
            }
        }

        LlmChatRequest req = new LlmChatRequest(model, null, msgs, routeReason, userId, conv.getId());

        // 5) 流式推理 -> 表情标记边流边替换 -> SSE；结束后助手消息落库（带 URL 标记，端侧渲染气泡）
        StickerStreamFilter stickerFilter = stickerOn
                ? new StickerStreamFilter(stickerService) : new StickerStreamFilter();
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
                            String out = stickerFilter.push(c.delta());
                            if (!out.isEmpty()) {
                                acc.append(out);
                                sink.delta(out);
                            }
                        }
                    })
                    .blockLast(Duration.ofSeconds(props.getChat().getSseTimeoutSeconds()));
            String tail = stickerFilter.flush();
            if (!tail.isEmpty()) {
                acc.append(tail);
                sink.delta(tail);
            }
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
        if (stickerFilter.replacedCount() > 0) {
            meta.put("stickers", stickerFilter.replacedCount());
        }
        Message assistant = conversationService.appendAssistantMessage(conv, acc.toString(), meta, "text");

        // 6) 记忆管家：够轮次就异步入队提炼（绝不阻塞 SSE done）
        memoryExtractService.enqueueIfDue(userId, conv.getId());

        sink.done(new ChatStreamSink.DoneInfo(conv.getId(), assistant.getId(),
                usedModel.get() != null ? usedModel.get() : props.getChat().getDefaultModel(),
                pt.get(), ct.get(), (System.nanoTime() - start) / 1_000_000));
    }

    private String buildSystemPrompt(String personaCode, List<String> memories, List<String> knowledge,
                                     boolean vision, boolean stickerOn) {
        StringBuilder sb = new StringBuilder(personaService.getSystemPrompt(personaCode));
        if (memories != null && !memories.isEmpty()) {
            sb.append("\n\n关于这位用户的长期记忆（自然地体现，不要逐条复述）：\n");
            for (String m : memories) {
                sb.append("◈ ").append(m).append('\n');
            }
        }
        if (knowledge != null && !knowledge.isEmpty()) {
            sb.append(KNOWLEDGE_RULES).append('\n');
            for (int i = 0; i < knowledge.size(); i++) {
                sb.append("〔知识").append(i + 1).append("〕")
                        .append(abbrev(knowledge.get(i), 380)).append('\n');
            }
        }
        sb.append(FACTUALITY);
        if (vision) {
            sb.append(VISION_RULES);
        }
        if (stickerOn) {
            sb.append("\n\n").append(STICKER_RULES.formatted(String.join("/", stickerService.availableEmotions())));
        }
        return sb.toString();
    }

    private static String abbrev(String s, int max) {
        s = s.replaceAll("\\s+", " ").trim();
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }

    /** 知识只作方法参考，防止模型把方法论当用户事实或照本宣科 */
    private static final String KNOWLEDGE_RULES = """

            【陪伴知识】以下是通用的陪伴方法，仅供你把握分寸；不是这位用户的情况，绝不复述条文本身，融进自然回应里：""";

    /** 幻觉纪律：陪伴场景里编造"用户说过的话"比冷漠更伤信任（care 链路同款，三处保持一致） */
    private static final String FACTUALITY = """
            

            【事实纪律】
            1. 你对用户的了解仅限上面的记忆条目和本次对话；记忆条目之外的事绝不声称"你之前说过"。
            2. 用户没提过的近况、职业、关系、健康状况一律不得断言；好奇就用问句自然带出。
            3. 你的人设背景是你的来历，不是用户的信息，不得张冠李戴。""";

    private static final String VISION_RULES = """
            4. 看图只描述确实可见的内容；不得由图片推断用户的身份、所在地、职业、身体状况等现实信息；看不清就坦率说看不清，请对方补充。""";

    /** 表情包协议：模型只写情绪词，URL 由服务端流式替换——模型永远接触不到真实链接，杜绝编造与模仿 */
    private static final String STICKER_RULES = """
            【表情包】你可以偶尔用表情包回应（像真人聊天那样）。写法：在消息里单独写 [[sticker:情绪词]]，系统会自动换成一张真实表情图。
            可用情绪词：%s。
            纪律：
            1. 宁缺毋滥——情绪有明显起伏、想缓和气氛、或对方抛来玩梗时才发；大约每 4~6 条消息最多 1 张，连续两条都带图就过量了。
            2. 标记必须一字不改地用双中括号格式，情绪词只能从上面选；绝对不要自己编图片链接。
            3. 一条消息最多 1 张；对方在倾诉严肃/痛苦的话题时不要发表情包。""";
}
