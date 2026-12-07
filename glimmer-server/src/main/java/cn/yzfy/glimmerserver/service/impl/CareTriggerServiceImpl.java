package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.entity.CareTask;
import cn.yzfy.glimmerserver.entity.Conversation;
import cn.yzfy.glimmerserver.entity.Message;
import cn.yzfy.glimmerserver.infra.llm.LlmChatRequest;
import cn.yzfy.glimmerserver.infra.llm.LlmGateway;
import cn.yzfy.glimmerserver.infra.llm.LlmMessage;
import cn.yzfy.glimmerserver.mapper.CareTaskMapper;
import cn.yzfy.glimmerserver.service.CareTriggerService;
import cn.yzfy.glimmerserver.service.ConversationService;
import cn.yzfy.glimmerserver.service.MemoryRecallService;
import cn.yzfy.glimmerserver.service.PersonaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 主动触发 Agent（MVP）：静默用户 × 真实记忆 → 一条轻关怀。
 * 纪律：开关/免打扰/日限/忽略冷却全不过才生成；生成失败只记 task，不影响任何在线链路。
 * 投递：写进会话（kind=care），客户端下次打开同步可见（推送通道 M4 接入后再升级）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CareTriggerServiceImpl implements CareTriggerService {

    private static final ZoneId SH = ZoneId.of("Asia/Shanghai");

    private final CareTaskMapper careTaskMapper;
    private final ConversationService conversationService;
    private final MemoryRecallService memoryRecallService;
    private final PersonaService personaService;
    private final LlmGateway llmGateway;
    private final GlimmerProperties props;

    @Scheduled(fixedDelay = 60_000, initialDelay = 45_000)
    public void scan() {
        scanOnce();
    }

    @Override
    public void scanOnce() {
        GlimmerProperties.Care care = props.getCare();
        if (!care.isEnabled()) {
            return;
        }
        LocalTime now = LocalTime.now(SH);
        if (now.getHour() < care.getQuietStartHour() || now.getHour() >= care.getQuietEndHour()) {
            return;   // 免打扰时段
        }
        List<Map<String, Object>> candidates;
        try {
            candidates = careTaskMapper.selectIdleCandidates(care.getIdleHours(), care.getActiveDays(), 3);
        } catch (Exception e) {
            log.warn("care scan failed: {}", e.toString());
            return;
        }
        for (Map<String, Object> c : candidates) {
            Long userId = ((Number) c.get("user_id")).longValue();
            try {
                if (careTaskMapper.countFiredToday(userId) >= care.getMaxPerDay()) {
                    record(userId, c, "skipped", "suppressed", "daily cap");
                    continue;
                }
                Boolean ignored = careTaskMapper.lastCareIgnored(userId);
                if (Boolean.TRUE.equals(ignored)) {
                    record(userId, c, "skipped", "suppressed", "last care ignored");
                    continue;
                }
                Long convId = ((Number) c.get("conversation_id")).longValue();
                Long lastMsgId = c.get("last_message_id") == null ? 0L
                        : ((Number) c.get("last_message_id")).longValue();
                Conversation conv = conversationService.requireOwned(userId, convId);
                fireFor(conv, lastMsgId);
            } catch (Exception e) {
                log.warn("care failed user={}: {}", userId, e.toString());
            }
        }
    }

    @Override
    public Conversation fireFor(Conversation conv, Long lastMessageId) {
        Long userId = conv.getUserId();
        // 泛化查询词与"近况"类记忆语义距离 ~0.42 够不着阈值，会漏掉最该关心的事；用「用户最近」贴近陈述句向量
        List<String> memories = memoryRecallService.recall(userId, "用户最近", 3);
        String system = personaService.getSystemPrompt(conv.getPersonaCode())
                + "\n\n# 主动关怀任务\n"
                + "对方已经有一段时间没来了，由你主动发一条关心：\n"
                + "- 一到两句，轻、暖、不给压力，不要连环提问\n"
                + "- 【重要】你的人设背景（比如你自己的经历、爱好）与用户无关；"
                + "除了下方\"◈ 记忆\"列出的条目，你其实不知道用户任何具体信息——"
                + "没有记忆就只聊通用的近况，绝不写\"你之前说过xx\"\n"
                + "- 不提\"系统/任务/AI\"，就像朋友想起对方随手发一句\n"
                + "- 只输出消息本身，不要引号或解释\n";
        if (!memories.isEmpty()) {
            system += "\n◈ 记忆（真实存在）：\n";
            for (String m : memories) {
                system += "- " + m + "\n";
            }
        }
        var reply = llmGateway.chat(new LlmChatRequest(null, 0.85,
                List.of(LlmMessage.system(system),
                        LlmMessage.user("（现在是主动关心时刻，发一条简短的问候吧）")),
                "care", userId, conv.getId()));
        String text = reply.content() == null ? "" : reply.content().replaceAll("^[\"'“”]+|[\"'“”]+$", "").trim();
        if (text.length() > 80) {
            // 拆条：按换行/句号切，取最完整的一段（≤80 字一条，更像真人分条发消息）
            String[] parts = text.split("[\\n。！!]");
            StringBuilder pick = new StringBuilder();
            for (String p : parts) {
                String seg = p.trim();
                if (seg.isEmpty()) {
                    continue;
                }
                if (pick.length() + seg.length() + 1 > 80) {
                    break;
                }
                if (pick.length() > 0) {
                    pick.append('。');
                }
                pick.append(seg);
            }
            text = pick.length() > 0 ? pick.toString() : text.substring(0, Math.min(80, text.length()));
        }
        if (text.length() < 2) {
            record(userId, Map.of("conversation_id", conv.getId()), "skipped", "critic_blocked",
                    "empty output");
            return conv;
        }
        Map<String, Object> meta = new HashMap<>();
        meta.put("route", "care");
        meta.put("model", reply.model());
        Message msg = conversationService.appendAssistantMessage(conv, text, meta, "care");
        record(userId, Map.of("conversation_id", conv.getId(), "after_message_id", lastMessageId),
                "fired", "sent", null);
        log.debug("care sent user={} conv={} msgId={}", userId, conv.getId(), msg.getId());
        return conv;
    }

    private void record(Long userId, Map<String, Object> ref, String status, String result, String err) {
        try {
            CareTask t = new CareTask();
            t.setUserId(userId);
            t.setKind("quiet_greeting");
            t.setTriggerRef("{\"conversation_id\":" + ref.get("conversation_id")
                    + (ref.get("after_message_id") == null ? ""
                    : ",\"after_message_id\":" + ref.get("after_message_id")) + "}");
            t.setScore(BigDecimal.ONE);
            t.setDueAt(ZonedDateTime.now(SH).toOffsetDateTime());
            t.setStatus(status);
            t.setResult(result);
            t.setFiredAt("fired".equals(status) ? ZonedDateTime.now(SH).toOffsetDateTime() : null);
            t.setLastError(err);
            careTaskMapper.insert(t);
        } catch (Exception e) {
            log.debug("care task record failed: {}", e.toString());
        }
    }
}
