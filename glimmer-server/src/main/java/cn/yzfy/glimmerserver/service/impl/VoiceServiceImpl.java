package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.common.util.StickerMarkers;
import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.dto.ChatSendDTO;
import cn.yzfy.glimmerserver.entity.Conversation;
import cn.yzfy.glimmerserver.entity.Message;
import cn.yzfy.glimmerserver.infra.llm.LlmChatRequest;
import cn.yzfy.glimmerserver.infra.llm.LlmGateway;
import cn.yzfy.glimmerserver.infra.llm.LlmMessage;
import cn.yzfy.glimmerserver.infra.tts.TtsGateway;
import cn.yzfy.glimmerserver.service.ContentModerationService;
import cn.yzfy.glimmerserver.service.ConversationService;
import cn.yzfy.glimmerserver.service.KnowledgeService;
import cn.yzfy.glimmerserver.service.MemoryExtractService;
import cn.yzfy.glimmerserver.service.MemoryRecallService;
import cn.yzfy.glimmerserver.service.PersonaService;
import cn.yzfy.glimmerserver.service.VoiceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.Disposable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * 语音链路（M3 服务端段）：LLM token 流 → 句级切分 → 逐句并行 TTS → 按句序下发音频块。
 * 句边界：。！？；… 或 \n；首句 ≥4 字即切（压首声延迟），后续 ≥8 字；流结束 flush 残句。
 * 打断（barge_in）：dispose LLM 流 + 丢弃未播音频 + 停播放线程；半句照常落库。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VoiceServiceImpl implements VoiceService {

    private static final String SENTENCE_END = "。！？；…!?;\n";
    private static final int FIRST_MIN = 4;    // 首句最少字数（更快出声）
    private static final int MIN = 8;

    private final ConversationService conversationService;
    private final PersonaService personaService;
    private final MemoryRecallService memoryRecallService;
    private final MemoryExtractService memoryExtractService;
    private final KnowledgeService knowledgeService;
    private final ContentModerationService moderationService;
    private final LlmGateway llmGateway;
    private final TtsGateway ttsGateway;
    private final GlimmerProperties props;

    @Override
    public void speak(Long userId, ChatSendDTO dto,
                      Consumer<Turn> turnSink,
                      BiConsumer<Long, Long> onMeta,
                      Consumer<String> onTextDelta,
                      Consumer<String> onSentence,
                      Consumer<byte[]> onAudio,
                      BiConsumer<Long, Long> onDone,
                      Consumer<String> onError) {

        // 会话：voice 通道一人格一线程
        Conversation conv = conversationService.ensureConversation(
                userId, dto.getConversationId(), dto.getContent(), "voice", dto.getPersonaCode());
        Message userMsg = conversationService.appendUserMessage(
                conv, dto.getContent(), dto.getClientMsgId(), "voice");
        onMeta.accept(conv.getId(), userMsg.getId());

        if (!moderationService.passInput(dto.getContent())) {
            turnSink.accept(() -> "");
            onError.accept("内容不适宜，换个说法试试");
            return;
        }

        List<String> memories = memoryRecallService.recall(
                userId, dto.getContent(), props.getMemory().getTopK());
        List<LlmMessage> msgs = new ArrayList<>();
        msgs.add(LlmMessage.system(buildSystemPrompt(
                conv.getPersonaCode(), memories,
                knowledgeService.retrieve(dto.getContent(), props.getKnowledge().getTopK()))));
        for (ConversationService.PlainMessage pm :
                conversationService.decryptedContext(conv.getId(), props.getChat().getHistoryWindow())) {
            // 语音链路不主动发图，但会话与 chat 复用——清洗历史里的表情标记，防模型模仿裸吐 URL 进 TTS
            msgs.add("assistant".equals(pm.role())
                    ? new LlmMessage("assistant", StickerMarkers.sanitize(pm.content()))
                    : new LlmMessage(pm.role(), pm.content()));
        }

        LlmChatRequest req = new LlmChatRequest(null, null, msgs, "voice", userId, conv.getId());
        boolean ttsOn = ttsGateway.available();

        StringBuilder acc = new StringBuilder();
        StringBuilder buf = new StringBuilder();
        AtomicReference<Disposable> llmSub = new AtomicReference<>();
        AtomicReference<String> errorRef = new AtomicReference<>();
        AtomicBoolean cancelled = new AtomicBoolean();
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);

        // —— 播报管线：逐句并行合成（连接不互相拖），队首句子完成后按块串行下发 ——
        java.util.ArrayDeque<SentenceAudio> playQ = new java.util.ArrayDeque<>();
        AtomicBoolean noMoreSentences = new AtomicBoolean();

        // 切句入队：从 buf 取前 k 个原始字符，清洗后发字幕 + 并行 TTS
        IntConsumer take = (int k) -> {
            if (k <= 0 || k > buf.length() || cancelled.get()) {
                return;
            }
            String raw = buf.substring(0, k);
            buf.delete(0, k);
            String s = stripForSpeech(raw);
            if (s.isBlank()) {
                return;
            }
            onSentence.accept(s);
            if (!ttsOn) {
                return;
            }
            SentenceAudio sa = new SentenceAudio();
            synchronized (playQ) {
                playQ.add(sa);
            }
            sa.sub = ttsGateway.synthesize(s)
                    .timeout(Duration.ofSeconds(15))
                    .subscribe(
                            c -> {
                                synchronized (sa.chunks) {
                                    sa.chunks.add(c);
                                }
                            },
                            e -> {
                                log.warn("tts degraded sentence={}: {}", s, e.toString());
                                sa.done = true;   // 失败也放行队首，只缺这句音频
                            },
                            () -> sa.done = true);
        };

        // 播放线程：队首完成即下发；打断/全部结束即退出
        Thread.ofVirtual().name("voice-play").start(() -> {
            try {
                while (!cancelled.get()) {
                    SentenceAudio head;
                    synchronized (playQ) {
                        head = playQ.peek();
                    }
                    if (head == null) {
                        if (noMoreSentences.get()) {
                            break;
                        }
                        Thread.sleep(60);
                        continue;
                    }
                    if (!head.done) {
                        Thread.sleep(40);
                        continue;
                    }
                    synchronized (playQ) {
                        playQ.poll();
                    }
                    for (byte[] chunk : head.chunks) {
                        if (cancelled.get()) {
                            return;
                        }
                        onAudio.accept(chunk);
                    }
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        });

        llmSub.set(llmGateway.streamChat(req)
                .doOnNext(c -> {
                    if (c.delta() == null || c.delta().isEmpty()) {
                        return;
                    }
                    acc.append(c.delta());
                    onTextDelta.accept(c.delta());
                    buf.append(c.delta());
                    // 缓冲超 40 字仍无句末标点：按逗号软切，防首声拖太久
                    if (buf.length() >= 40 && lastEnd(buf) < 0) {
                        int soft = -1;
                        for (int i = buf.length() - 1; i >= 12; i--) {
                            char ch = buf.charAt(i);
                            if (ch == '，' || ch == '、' || ch == ',') {
                                soft = i;
                                break;
                            }
                        }
                        take.accept(soft >= 0 ? soft + 1 : 24);
                    }
                    // 句边界切分：最近句末标点且已成句长度达标
                    int cut = lastEnd(buf);
                    if (cut >= 0) {
                        int min = acc.length() <= FIRST_MIN + MIN ? FIRST_MIN : MIN;
                        if (cut + 1 >= min) {
                            take.accept(cut + 1);
                        }
                    }
                })
                .doOnError(e -> {
                    errorRef.set(e.toString());
                    noMoreSentences.set(true);
                })
                .doOnComplete(() -> {
                    if (buf.length() > 0) {
                        take.accept(buf.length());   // 残句 flush
                    }
                    noMoreSentences.set(true);
                })
                .subscribe());

        // 打断句柄：停 LLM、丢弃未播音频（已生成半句由主流程落库）
        Turn turn = () -> {
            if (cancelled.compareAndSet(false, true)) {
                Disposable a = llmSub.get();
                if (a != null) {
                    a.dispose();
                }
                synchronized (playQ) {
                    for (SentenceAudio sa : playQ) {
                        Disposable d = sa.sub;
                        if (d != null) {
                            d.dispose();
                        }
                    }
                    playQ.clear();
                }
                noMoreSentences.set(true);
            }
            return acc.toString();
        };
        // 句柄立即交付：生成期间 cancel 即可打断
        turnSink.accept(turn);

        // 等待本轮完成（speak 在 WS 专属虚拟线程内同步等待）
        boolean completed;
        try {
            completed = done.await(Duration.ofSeconds(
                    props.getChat().getSseTimeoutSeconds() + 10).toMillis(),
                    java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            completed = false;
        }

        String text = acc.toString();
        if (cancelled.get()) {
            // 打断：半句也算回复，落库后收尾（通知客户端本轮结束）
            Message partial = null;
            if (!text.isEmpty()) {
                Map<String, Object> meta = new HashMap<>();
                meta.put("route", "voice");
                meta.put("barge_in", true);
                partial = conversationService.appendAssistantMessage(conv, text, meta, "voice");
            }
            onDone.accept(conv.getId(), partial == null ? 0L : partial.getId());
            return;
        }
        if (!completed || (errorRef.get() != null && text.isEmpty())) {
            onError.accept(errorRef.get() == null ? "生成超时" : "生成失败");
            return;
        }
        if (text.isEmpty()) {
            onError.accept("模型没有产出");
            return;
        }

        Map<String, Object> meta = new HashMap<>();
        meta.put("route", "voice");
        meta.put("tts", ttsOn ? "on" : "off");
        Message assistant = conversationService.appendAssistantMessage(conv, text, meta, "voice");
        memoryExtractService.enqueueIfDue(userId, conv.getId());
        onDone.accept(conv.getId(), assistant.getId());
    }

    /** 语音播报前清洗：表情标记→占位、去 markdown 符号/装饰字符，绝不让 URL 进 TTS。 */
    private static String stripForSpeech(String s) {
        return StickerMarkers.sanitize(s)
                .replaceAll("[*#`>◈〔〕\\[\\]]", "").trim();
    }

    /** buf 中最近的句末标点下标；没有返回 -1。 */
    private static int lastEnd(CharSequence buf) {
        for (int i = buf.length() - 1; i >= 0; i--) {
            if (SENTENCE_END.indexOf(buf.charAt(i)) >= 0) {
                return i;
            }
        }
        return -1;
    }

    /** 一句的并行合成缓冲：chunk 边到边存，done 后由播放线程按序下发。 */
    private static final class SentenceAudio {
        final List<byte[]> chunks = new ArrayList<>();
        volatile boolean done;
        volatile Disposable sub;
    }

    private String buildSystemPrompt(String personaCode, List<String> memories, List<String> knowledge) {
        StringBuilder sb = new StringBuilder(personaService.getSystemPrompt(personaCode));
        if (memories != null && !memories.isEmpty()) {
            sb.append("\n\n关于这位用户的长期记忆（自然地体现，不要逐条复述）：\n");
            for (String m : memories) {
                sb.append("◈ ").append(m).append('\n');
            }
        }
        if (knowledge != null && !knowledge.isEmpty()) {
            sb.append("\n\n【陪伴知识】通用陪伴方法，仅供把握分寸，绝不复述条文：\n");
            for (String k : knowledge) {
                sb.append("〔知识〕").append(k.replaceAll("\\s+", " ").trim()).append('\n');
            }
        }
        sb.append("\n\n【语音模式】你正在用语音和用户交谈：口语化、短句、不用任何符号和列表；")
                .append("记忆条目之外的事绝不声称对方说过。");
        return sb.toString();
    }
}
