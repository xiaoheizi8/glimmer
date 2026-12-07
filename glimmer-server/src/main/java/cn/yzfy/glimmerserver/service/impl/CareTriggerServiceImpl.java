package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.entity.CareTask;
import cn.yzfy.glimmerserver.entity.Conversation;
import cn.yzfy.glimmerserver.entity.Message;
import cn.yzfy.glimmerserver.entity.UserSetting;
import cn.yzfy.glimmerserver.infra.llm.LlmChatRequest;
import cn.yzfy.glimmerserver.infra.llm.LlmGateway;
import cn.yzfy.glimmerserver.infra.llm.LlmMessage;
import cn.yzfy.glimmerserver.mapper.CareTaskMapper;
import cn.yzfy.glimmerserver.mapper.UserSettingMapper;
import cn.yzfy.glimmerserver.service.CareTriggerService;
import cn.yzfy.glimmerserver.service.ConversationService;
import cn.yzfy.glimmerserver.service.KnowledgeService;
import cn.yzfy.glimmerserver.service.MemoryRecallService;
import cn.yzfy.glimmerserver.service.PersonaService;
import com.alibaba.cloud.ai.graph.CompiledGraph;
import com.alibaba.cloud.ai.graph.KeyStrategy;
import com.alibaba.cloud.ai.graph.StateGraph;
import com.alibaba.cloud.ai.graph.action.AsyncEdgeAction;
import com.alibaba.cloud.ai.graph.action.AsyncNodeAction;
import com.alibaba.cloud.ai.graph.exception.GraphStateException;
import com.alibaba.cloud.ai.graph.state.strategy.ReplaceStrategy;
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
 * 主动触发 Agent：静默用户 × 真实记忆 → 一条轻关怀。
 * 管线用 Spring AI Alibaba Graph 编排（结构即文档，节点可独立加监控/重试/扩展）：
 * <pre>
 * START → gate(频控闸门) ──skip──→ logskip → END
 *            │pass
 *            ↓
 * recall(记忆+RAG关怀知识) → generate(LLM) → critic(去引号/限长/空拦) ──skip──→ logskip
 *                                              │ok
 *                                              ↓
 *                                          persist(落库+记账) → END
 * </pre>
 * 纪律：开关/免打扰/日限/忽略冷却全不过才生成；任何节点失败只记 task，不影响在线链路。
 * 投递：写进会话（kind=care），客户端下次打开同步可见（推送通道 M4 接入后再升级）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CareTriggerServiceImpl implements CareTriggerService {

    private static final ZoneId SH = ZoneId.of("Asia/Shanghai");

    // 状态键
    private static final String K_CONV = "conv";
    private static final String K_LAST_MSG = "last_message_id";
    private static final String K_GATE = "gate";
    private static final String K_MEMORIES = "memories";
    private static final String K_TIPS = "tips";
    private static final String K_TEXT = "text";
    private static final String K_MODEL = "model";
    private static final String K_RESULT = "result";   // sent / 各类 skip 原因

    private final CareTaskMapper careTaskMapper;
    private final UserSettingMapper userSettingMapper;
    private final ConversationService conversationService;
    private final MemoryRecallService memoryRecallService;
    private final KnowledgeService knowledgeService;
    private final PersonaService personaService;
    private final LlmGateway llmGateway;
    private final GlimmerProperties props;

    private volatile CompiledGraph careGraph;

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
        try {
            careGraph().invoke(Map.of(K_CONV, conv, K_LAST_MSG,
                    lastMessageId == null ? 0L : lastMessageId));
        } catch (Exception e) {
            log.warn("care graph failed conv={}: {}", conv.getId(), e.toString());
            record(conv.getUserId(), conv.getId(), lastMessageId, "skipped",
                    "graph_error", e.getClass().getSimpleName());
        }
        return conv;
    }

    private CompiledGraph careGraph() throws GraphStateException {
        CompiledGraph g = careGraph;
        if (g != null) {
            return g;
        }
        synchronized (this) {
            if (careGraph == null) {
                careGraph = buildGraph().compile();
            }
            return careGraph;
        }
    }

    private StateGraph buildGraph() throws GraphStateException {
        KeyStrategy replace = new ReplaceStrategy();
        StateGraph graph = new StateGraph(() -> Map.of(
                K_CONV, replace, K_LAST_MSG, replace, K_GATE, replace,
                K_MEMORIES, replace, K_TIPS, replace, K_TEXT, replace,
                K_MODEL, replace, K_RESULT, replace));

        // 1) 频控闸门：用户级开关/静默/日限（user_setting 优先，缺省走全局配置）+ 上次被忽略冷却
        graph.addNode("gate", AsyncNodeAction.node_async(state -> {
            Conversation conv = state.<Conversation>value(K_CONV).orElseThrow();
            Long userId = conv.getUserId();
            UserSetting us = userSettingMapper.selectById(userId);
            if (us != null && Boolean.FALSE.equals(us.getCareEnabled())) {
                return Map.of(K_GATE, "skip", K_RESULT, "suppressed:user_off");
            }
            if (us != null && us.getQuietStart() != null && us.getQuietEnd() != null) {
                LocalTime now = LocalTime.now(SH);
                LocalTime qs = us.getQuietStart();
                LocalTime qe = us.getQuietEnd();
                boolean quiet = qs.compareTo(qe) <= 0
                        ? !now.isBefore(qs) && now.isBefore(qe)          // 同日段 22:30-08:00 跨天时 qs>qe
                        : !now.isBefore(qs) || now.isBefore(qe);         // 跨午夜段
                if (quiet) {
                    return Map.of(K_GATE, "skip", K_RESULT, "suppressed:quiet_hours");
                }
            }
            int maxPerDay = us != null && us.getMaxCarePerDay() != null
                    ? us.getMaxCarePerDay() : props.getCare().getMaxPerDay();
            if (careTaskMapper.countFiredToday(userId) >= maxPerDay) {
                return Map.of(K_GATE, "skip", K_RESULT, "suppressed:daily_cap");
            }
            if (Boolean.TRUE.equals(careTaskMapper.lastCareIgnored(userId))) {
                return Map.of(K_GATE, "skip", K_RESULT, "suppressed:ignored");
            }
            return Map.of(K_GATE, "pass");
        }));

        // 2) 召回：真实记忆 + 关怀方法知识（知识走 RAG，替代原来写死的提示词尾巴）
        graph.addNode("recall", AsyncNodeAction.node_async(state -> {
            Conversation conv = state.<Conversation>value(K_CONV).orElseThrow();
            List<String> memories = memoryRecallService.recall(conv.getUserId(), "用户最近", 3);
            List<String> tips = knowledgeService.retrieve(
                    "用户一段时间没来了，如何自然地关心近况又不给压力", 2);
            return Map.of(K_MEMORIES, memories, K_TIPS, tips);
        }));

        // 3) 生成：persona + 记忆 + 知识 → 一条轻关怀
        graph.addNode("generate", AsyncNodeAction.node_async(state -> {
            Conversation conv = state.<Conversation>value(K_CONV).orElseThrow();
            List<String> memories = state.<List<String>>value(K_MEMORIES).orElse(List.of());
            List<String> tips = state.<List<String>>value(K_TIPS).orElse(List.of());
            String system = personaService.getSystemPrompt(conv.getPersonaCode())
                    + "\n\n# 主动关怀任务\n"
                    + "对方已经有一段时间没来了，由你主动发一条关心：\n"
                    + "- 一到两句，轻、暖、不给压力，不要连环提问\n"
                    + "- 【重要】你的人设背景（比如你自己的经历、爱好）与用户无关；"
                    + "除了下方\"◈ 记忆\"列出的条目，你其实不知道用户任何具体信息——"
                    + "没有记忆就只聊通用的近况，绝不写\"你之前说过xx\"\n"
                    + "- 不提\"系统/任务/AI\"，就像朋友想起对方随手发一句\n"
                    + "- 只输出消息本身，不要引号或解释\n";
            if (!tips.isEmpty()) {
                system += "\n【陪伴要点】（通用方法，不是用户信息）：\n";
                for (String t : tips) {
                    String flat = t.replaceAll("\\s+", " ");
                    system += "- " + flat.substring(0, Math.min(160, flat.length())) + "\n";
                }
            }
            if (!memories.isEmpty()) {
                system += "\n◈ 记忆（真实存在）：\n";
                for (String m : memories) {
                    system += "- " + m + "\n";
                }
            }
            var reply = llmGateway.chat(new LlmChatRequest(null, 0.85,
                    List.of(LlmMessage.system(system),
                            LlmMessage.user("（现在是主动关心时刻，发一条简短的问候吧）")),
                    "care", conv.getUserId(), conv.getId()));
            Map<String, Object> out = new HashMap<>();
            out.put(K_TEXT, reply.content() == null ? "" : reply.content());
            out.put(K_MODEL, reply.model() == null ? "" : reply.model());
            return out;
        }));

        // 4) 把关：去引号、限长、空串拦截
        graph.addNode("critic", AsyncNodeAction.node_async(state -> {
            String text = state.<String>value(K_TEXT).orElse("")
                    .replaceAll("^[\"'“”]+|[\"'“”]+$", "").trim();
            if (text.length() > 80) {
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
                return Map.of(K_GATE, "skip", K_RESULT, "critic_blocked:empty");
            }
            return Map.of(K_TEXT, text, K_GATE, "ok");
        }));

        // 5) 落库 + 记账
        graph.addNode("persist", AsyncNodeAction.node_async(state -> {
            Conversation conv = state.<Conversation>value(K_CONV).orElseThrow();
            String text = state.<String>value(K_TEXT).orElseThrow();
            Long lastMsgId = state.<Long>value(K_LAST_MSG).orElse(0L);
            Map<String, Object> meta = new HashMap<>();
            meta.put("route", "care");
            meta.put("model", state.<String>value(K_MODEL).orElse(""));
            Message msg = conversationService.appendAssistantMessage(conv, text, meta, "care");
            record(conv.getUserId(), conv.getId(), lastMsgId, "fired", "sent", null);
            log.debug("care sent user={} conv={} msgId={}", conv.getUserId(), conv.getId(), msg.getId());
            return Map.of(K_RESULT, "sent");
        }));

        // skip 分支统一记账（gate/critic 的拦截原因落 care_task）
        graph.addNode("logskip", AsyncNodeAction.node_async(state -> {
            Conversation conv = state.<Conversation>value(K_CONV).orElseThrow();
            record(conv.getUserId(), conv.getId(), state.<Long>value(K_LAST_MSG).orElse(0L),
                    "skipped", state.<String>value(K_RESULT).orElse("suppressed"), null);
            return Map.of();
        }));

        graph.addEdge(StateGraph.START, "gate");
        graph.addConditionalEdges("gate",
                AsyncEdgeAction.edge_async(s -> "pass".equals(s.value(K_GATE).orElse("")) ? "go" : "stop"),
                Map.of("go", "recall", "stop", "logskip"));
        graph.addEdge("recall", "generate");
        graph.addEdge("generate", "critic");
        graph.addConditionalEdges("critic",
                AsyncEdgeAction.edge_async(s -> "ok".equals(s.value(K_GATE).orElse("")) ? "send" : "stop"),
                Map.of("send", "persist", "stop", "logskip"));
        graph.addEdge("persist", StateGraph.END);
        graph.addEdge("logskip", StateGraph.END);
        return graph;
    }

    private void record(Long userId, Long convId, Long lastMessageId,
                        String status, String result, String err) {
        try {
            CareTask t = new CareTask();
            t.setUserId(userId);
            t.setKind("quiet_greeting");
            t.setTriggerRef("{\"conversation_id\":" + convId
                    + (lastMessageId == null ? "" : ",\"after_message_id\":" + lastMessageId) + "}");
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
