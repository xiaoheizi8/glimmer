package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.common.util.PgText;
import cn.yzfy.glimmerserver.entity.MemoryItem;
import cn.yzfy.glimmerserver.entity.MemoryOutbox;
import cn.yzfy.glimmerserver.entity.Message;
import cn.yzfy.glimmerserver.infra.llm.LlmChatRequest;
import cn.yzfy.glimmerserver.infra.llm.LlmGateway;
import cn.yzfy.glimmerserver.infra.llm.LlmMessage;
import cn.yzfy.glimmerserver.mapper.MemoryItemMapper;
import cn.yzfy.glimmerserver.mapper.MemoryOutboxMapper;
import cn.yzfy.glimmerserver.mapper.MessageMapper;
import cn.yzfy.glimmerserver.service.ConversationService;
import cn.yzfy.glimmerserver.service.CryptoService;
import cn.yzfy.glimmerserver.service.MemoryExtractService;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 记忆管家 Agent：对话热路径只写 outbox（毫秒级），提炼由调度器异步消费——
 * 不占首 token 预算，失败退避重试，天然削峰。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MemoryExtractServiceImpl implements MemoryExtractService {

    /** 提炼指令：宁缺毋滥，杜绝一次性情绪进长期库 */
    private static final String EXTRACT_SYSTEM = """
            你是「记忆管家」，从陪伴对话中提炼值得长期记住的关于用户的事实。
            规则：
            1. 只提取用户明确说过或强烈暗示的稳定信息：人名/宠物/作息/喜好/约定/学业工作/重要事件/持续的情绪来源。
            2. 不提取：闲聊客套、你的推测、临时情绪（"今天好烦"若没有指向具体持续事件就不要）。
            3. 每条只写一个独立事实（一事一条，绝不合并），第三人称陈述句，不超过 40 字，例：用户养了一只叫摩卡的橘猫。
            4. keywords 2~5 个实体词；tags 从 [人际,作息,喜好,约定,学业,工作,健康,家庭] 中选 1~2 个。
            5. 绝不脑补：用户转述别人的话、讨论 fictional/网络内容、假设句（"如果我养猫"）都不是用户的事实；拿不准就不提取，宁缺毋滥。
            6. 严格输出 JSON 数组（可以是 []），不要任何解释或代码块标记。
            格式：[{"summary":"...","keywords":["..."],"tags":["..."]}]
            """;

    private final MemoryOutboxMapper outboxMapper;
    private final MemoryItemMapper memoryItemMapper;
    private final MessageMapper messageMapper;
    private final ConversationService conversationService;
    private final LlmGateway llmGateway;
    private final CryptoService cryptoService;
    private final ObjectProvider<EmbeddingModel> embeddingModel;   // 软依赖：测试 profile 下可为 none
    private final GlimmerProperties props;
    /** 自持实例：测试切片上下文无 Jackson 自动配置，且这里只做简单 Map/List 编解码 */
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public void enqueueIfDue(Long userId, Long conversationId) {
        try {
            int every = Math.max(1, props.getMemory().getEveryNTurns());
            long userTurns = messageMapper.selectCount(Wrappers.<Message>lambdaQuery()
                    .eq(Message::getConversationId, conversationId)
                    .eq(Message::getRole, "user"));
            if (userTurns == 0 || userTurns % every != 0) {
                return;
            }
            if (outboxMapper.countPendingForConv(String.valueOf(conversationId)) > 0) {
                return;   // 同会话排队中，不重复入队
            }
            Map<String, Object> payload = new HashMap<>();
            payload.put("user_id", userId);
            payload.put("conversation_id", conversationId);
            payload.put("op", "extract");
            MemoryOutbox row = new MemoryOutbox();
            row.setPayload(objectMapper.writeValueAsString(payload));
            row.setStatus("pending");
            row.setRetryCount(0);
            outboxMapper.insert(row);
            log.debug("memory extract enqueued conv={} turns={}", conversationId, userTurns);
        } catch (Exception e) {
            // 入队失败绝不影响对话
            log.warn("memory enqueue failed conv={}: {}", conversationId, e.toString());
        }
    }

    @Scheduled(fixedDelay = 20_000, initialDelay = 15_000)
    public void drain() {
        drainOnce();
    }

    @Override
    public int drainOnce() {
        List<MemoryOutbox> batch = outboxMapper.fetchPending(2);
        int done = 0;
        for (MemoryOutbox task : batch) {
            try {
                process(task);
                outboxMapper.markDone(task.getId());
                done++;
            } catch (Exception e) {
                // 队列错误位不落原文：模型输出/对话片段可能含用户事实，只留异常类型
                String err = e.getClass().getSimpleName() + ": " + e.getMessage().hashCode();
                log.warn("memory extract failed id={}: {}", task.getId(), err);
                outboxMapper.markRetry(task.getId(), 3, 5, err);
            }
        }
        return done;
    }

    private void process(MemoryOutbox task) throws Exception {
        Map<String, Object> payload = objectMapper.readValue(
                task.getPayload(), new TypeReference<Map<String, Object>>() {
                });
        Long userId = ((Number) payload.get("user_id")).longValue();
        Long convId = ((Number) payload.get("conversation_id")).longValue();

        List<ConversationService.PlainMessage> window =
                conversationService.decryptedContext(convId, props.getMemory().getWindowMessages());
        if (window.isEmpty()) {
            return;
        }
        StringBuilder dialogue = new StringBuilder();
        for (ConversationService.PlainMessage m : window) {
            String who = "user".equals(m.role()) ? "用户" : "陪伴者";
            String body = m.content().length() > 200 ? m.content().substring(0, 200) : m.content();
            dialogue.append(who).append("：").append(body).append('\n');
        }

        var reply = llmGateway.chat(new LlmChatRequest(null, 0.1,
                List.of(LlmMessage.system(EXTRACT_SYSTEM),
                        LlmMessage.user("对话记录：\n" + dialogue)),
                "memory_extract", userId, convId));
        String json = stripFence(reply.content());
        List<Map<String, Object>> facts;
        try {
            facts = objectMapper.readValue(json, new TypeReference<List<Map<String, Object>>>() {
            });
        } catch (Exception parse) {
            log.warn("extract output not JSON (model drift?), len={}", json == null ? 0 : json.length());
            return;   // 视为空结果，不算失败；不落原文防记忆内容进日志
        }

        int stored = 0;
        for (Map<String, Object> fact : facts) {
            if (stored >= 5) {
                break;   // 单窗口宁缺毋滥
            }
            String summary = str(fact.get("summary")).trim();
            if (summary.length() < 4 || summary.length() > 120) {
                continue;
            }
            String hash = PgText.sha256Hex(summary.toLowerCase());
            if (memoryItemMapper.countByHash(userId, hash) > 0) {
                continue;   // 去重
            }
            float[] vec = embeddingModel.getObject().embed(summary);

            MemoryItem item = new MemoryItem();
            item.setUserId(userId);
            item.setModality("text");
            item.setSummaryEnc(cryptoService.encrypt(summary));
            // 实体关键词（人名/宠物名）密文化；明文列不再写入
            item.setKeywordsEnc(cryptoService.encrypt(PgText.textArray(strList(fact.get("keywords")))));
            item.setTags(PgText.textArray(strList(fact.get("tags"))));
            item.setContentHash(hash);
            item.setEmbedding(PgText.vector(vec));
            item.setHeat(BigDecimal.ONE);
            item.setPinned(false);
            memoryItemMapper.insert(item);
            stored++;
        }
        log.info("memory extracted conv={} facts={}", convId, stored);
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static List<String> strList(Object o) {
        if (o instanceof List<?> l) {
            return l.stream().map(MemoryExtractServiceImpl::str)
                    .filter(s -> !s.isBlank()).limit(5).toList();
        }
        return List.of();
    }

    private static String stripFence(String s) {
        if (s == null) {
            return "[]";
        }
        String t = s.replace("```json", "").replace("```", "").trim();
        int a = t.indexOf('['), b = t.lastIndexOf(']');
        return (a >= 0 && b > a) ? t.substring(a, b + 1) : "[]";
    }
}
