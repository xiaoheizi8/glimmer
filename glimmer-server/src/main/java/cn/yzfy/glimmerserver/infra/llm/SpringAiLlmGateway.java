package cn.yzfy.glimmerserver.infra.llm;

import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.common.exception.ErrorCode;
import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.entity.ModelCallLog;
import cn.yzfy.glimmerserver.service.ModelCallLogService;
import com.openai.client.OpenAIClientAsyncImpl;
import com.openai.client.OpenAIClientImpl;
import com.openai.core.ClientOptions;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.http.okhttp.SpringAiOpenAiHttpClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 双供应商网关：Qwen（starter 自动配置 bean，主）+ 豆包/Ark（内部按配置懒建，短闲聊路由）。
 * 业务层只依赖 LlmGateway 接口，无感切换；账单落 model_call_log（provider/fallback 可见）。
 * <p>
 * 路由：routeReason=chitchat 且豆包已配置 → 豆包（便宜、角色感强）；显式 model 或带推理诉求 → Qwen。
 * 降级：首包产出前失败 → 切另一供应商重发一次（fallback=true）；流已吐字则不重连（半屏内容不拼接）。
 */
@Slf4j
@Component
public class SpringAiLlmGateway implements LlmGateway {

    private final ObjectProvider<ChatModel> qwenProvider;   // 测试上下文（model=none）下允许缺失
    private final ModelCallLogService callLogService;
    private final GlimmerProperties props;

    public SpringAiLlmGateway(ObjectProvider<ChatModel> qwenProvider,
                              ModelCallLogService callLogService,
                              GlimmerProperties props) {
        this.qwenProvider = qwenProvider;
        this.callLogService = callLogService;
        this.props = props;
    }

    private record Target(ChatModel model, String provider, String modelName) {
    }

    // ---------- 公共入口 ----------

    @Override
    public Flux<LlmChunk> streamChat(LlmChatRequest request) {
        Target t = primary(request);
        if (t == null) {
            throw BizException.of(ErrorCode.LLM_UNAVAILABLE);
        }
        return attemptStream(request, t, true);
    }

    @Override
    public LlmReply chat(LlmChatRequest request) {
        Target t = primary(request);
        if (t == null) {
            throw BizException.of(ErrorCode.LLM_UNAVAILABLE);
        }
        return attemptChat(request, t, true);
    }

    // ---------- 选择与懒建 ----------

    private Target primary(LlmChatRequest request) {
        if ("vision".equals(request.routeReason())) {
            return qwen(request);   // 带图请求钉死 qwen 视觉端：starter 默认模型不吃图，豆包兜底会静默丢图
        }
        if (request.model() != null) {   // 显式指定模型名：尊重调用方，走 starter（qwen）
            return qwen(request);
        }
        if ("chitchat".equals(request.routeReason()) && doubaoConfigured()) {
            Target d = doubao();
            if (d != null) {
                return d;
            }
        }
        Target q = qwen(request);
        return q != null ? q : doubao();  // starter bean 缺失时豆包兜底
    }

    private Target otherOf(Target t, LlmChatRequest request) {
        if ("vision".equals(request.routeReason())) {
            return null;   // 豆包角色模型不吃图：视觉请求不降级
        }
        if ("doubao".equals(t.provider())) {
            return qwen(request);
        }
        return doubaoConfigured() ? doubao() : null;
    }

    private Target qwen(LlmChatRequest request) {
        ChatModel m = qwenProvider.getIfAvailable();
        if (m == null) {
            return null;
        }
        String name = request.model() != null ? request.model() : props.getChat().getDefaultModel();
        return new Target(m, "qwen", name);
    }

    private boolean doubaoConfigured() {
        String ak = props.getProvider().getDoubao().getApiKey();
        return ak != null && !ak.isBlank();
    }

    private volatile ChatModel doubaoModel;
    private volatile boolean doubaoTried;

    private Target doubao() {
        ChatModel m = doubaoModel();
        if (m == null) {
            return null;
        }
        return new Target(m, "doubao", props.getProvider().getDoubao().getModel());
    }

    private ChatModel doubaoModel() {
        if (doubaoTried) {
            return doubaoModel;
        }
        synchronized (this) {
            if (!doubaoTried) {
                try {
                    GlimmerProperties.Doubao d = props.getProvider().getDoubao();
                    var http = SpringAiOpenAiHttpClient.builder().build();
                    var co = ClientOptions.builder()
                            .baseUrl(d.getBaseUrl())
                            .apiKey(d.getApiKey())
                            .timeout(Duration.ofSeconds(60))
                            .httpClient(http)
                            .build();
                    doubaoModel = OpenAiChatModel.builder()
                            .openAiClient(new OpenAIClientImpl(co))
                            .openAiClientAsync(new OpenAIClientAsyncImpl(co))
                            .options(OpenAiChatOptions.builder().build())
                            .build();
                } catch (Exception e) {
                    log.warn("doubao client init failed: {}", e.toString());
                    doubaoModel = null;
                } finally {
                    doubaoTried = true;
                }
            }
        }
        return doubaoModel;
    }

    // ---------- 执行 ----------

    private Flux<LlmChunk> attemptStream(LlmChatRequest req, Target t, boolean canFallback) {
        long start = System.nanoTime();
        Prompt prompt = buildPrompt(req, t);
        AtomicReference<Integer> pt = new AtomicReference<>();
        AtomicReference<Integer> ct = new AtomicReference<>();
        AtomicReference<String> used = new AtomicReference<>(t.modelName());
        AtomicInteger outChars = new AtomicInteger();
        AtomicBoolean emitted = new AtomicBoolean();
        AtomicLong firstTokenAt = new AtomicLong(0);

        return t.model().stream(prompt)
                .timeout(Duration.ofSeconds(props.getChat().getFirstTokenTimeoutSeconds()))
                .map(resp -> {
                    capture(resp, pt, ct, used);
                    String text = extractText(resp);
                    if (!text.isEmpty()) {
                        emitted.set(true);
                        firstTokenAt.compareAndSet(0, System.nanoTime());
                    }
                    outChars.addAndGet(text.length());
                    return LlmChunk.of(text);
                })
                .concatWith(Flux.defer(() -> Flux.just(
                        LlmChunk.end(pt.get(), ct.get(), used.get()))))
                .doOnComplete(() -> record(req, t, used.get(), pt.get(), ct.get(), outChars.get(),
                        firstTokenAt.get(), start, true, null, false))
                .onErrorResume(e -> {
                    if (canFallback && props.getRouting().isFallbackEnabled() && !emitted.get()) {
                        Target alt = otherOf(t, req);
                        if (alt != null) {
                            log.warn("llm {} failed pre-token -> fallback to {}: {}",
                                    t.provider(), alt.provider(), e.toString());
                            record(req, t, null, null, null, 0, 0, start, false,
                                    e.getClass().getSimpleName(), true);
                            return attemptStream(req, alt, false);
                        }
                    }
                    log.warn("llm stream failed: {}", e.toString());
                    record(req, t, null, null, null, 0, firstTokenAt.get(), start, false,
                            e.getClass().getSimpleName(), false);
                    return Flux.error(e instanceof BizException ? e
                            : BizException.of(ErrorCode.LLM_UNAVAILABLE));
                });
    }

    private LlmReply attemptChat(LlmChatRequest req, Target t, boolean canFallback) {
        long start = System.nanoTime();
        AtomicReference<Integer> pt = new AtomicReference<>();
        AtomicReference<Integer> ct = new AtomicReference<>();
        AtomicReference<String> used = new AtomicReference<>(t.modelName());
        try {
            ChatResponse resp = t.model().call(buildPrompt(req, t));
            capture(resp, pt, ct, used);
            String text = extractText(resp);
            int totalMs = (int) ((System.nanoTime() - start) / 1_000_000);
            record(req, t, used.get(), pt.get(), ct.get(), text.length(), System.nanoTime(), start, true, null, false);
            return new LlmReply(text, used.get(), pt.get(), ct.get(), totalMs);
        } catch (Exception e) {
            boolean willFallback = canFallback && props.getRouting().isFallbackEnabled();
            Target alt = willFallback ? otherOf(t, req) : null;
            record(req, t, null, null, null, 0, 0, start, false, e.getClass().getSimpleName(), alt != null);
            if (alt != null) {
                log.warn("llm {} call failed -> fallback {}: {}", t.provider(), alt.provider(), e.toString());
                return attemptChat(req, alt, false);
            }
            throw BizException.of(ErrorCode.LLM_UNAVAILABLE);
        }
    }

    // ---------- 组装 ----------

    private Prompt buildPrompt(LlmChatRequest request, Target t) {
        List<Message> messages = request.messages().stream().map(m -> switch (m.role()) {
            case "system" -> (Message) new SystemMessage(m.content());
            case "assistant" -> new AssistantMessage(m.content());
            default -> toUser(m);
        }).toList();
        OpenAiChatOptions.Builder opts = OpenAiChatOptions.builder();
        // 模型/温度显式落进 Prompt：不依赖 starter 默认项合并语义（2.x 行为已变）
        opts.model(t.modelName());
        Double temp = request.temperature() != null ? request.temperature() : props.getChat().getDefaultTemperature();
        if (temp != null) {
            opts.temperature(temp);
        }
        return new Prompt(messages, opts.build());
    }

    /** 带图消息 → OpenAI 兼容多模态（Spring AI 将本地文件转 base64 data URL，DashScope qwen-vl 接受）。 */
    private Message toUser(LlmMessage m) {
        if (m.mediaUrl() == null) {
            return new UserMessage(m.content());
        }
        try {
            org.springframework.core.io.FileSystemResource res =
                    new org.springframework.core.io.FileSystemResource(m.mediaUrl());
            org.springframework.util.MimeType mime = mimeOf(m.mediaUrl());
            return UserMessage.builder()
                    .text(m.content() == null || m.content().isBlank() ? "看看这张图" : m.content())
                    .media(new org.springframework.ai.content.Media(mime, res))
                    .build();
        } catch (Exception e) {
            log.warn("media attach failed, degrade to text-only: {}", e.toString());
            return new UserMessage(m.content());
        }
    }

    private static org.springframework.util.MimeType mimeOf(String path) {
        String p = path.toLowerCase();
        if (p.endsWith(".png")) {
            return org.springframework.util.MimeTypeUtils.IMAGE_PNG;
        }
        if (p.endsWith(".webp")) {
            return org.springframework.util.MimeType.valueOf("image/webp");
        }
        if (p.endsWith(".gif")) {
            return org.springframework.util.MimeTypeUtils.IMAGE_GIF;
        }
        return org.springframework.util.MimeTypeUtils.IMAGE_JPEG;
    }

    private void capture(ChatResponse resp, AtomicReference<Integer> pt,
                         AtomicReference<Integer> ct, AtomicReference<String> used) {
        if (resp == null || resp.getMetadata() == null) {
            return;
        }
        var usage = resp.getMetadata().getUsage();
        if (usage != null) {
            if (usage.getPromptTokens() > 0) {
                pt.compareAndSet(null, (int) usage.getPromptTokens());
            }
            if (usage.getCompletionTokens() > 0) {
                ct.compareAndSet(null, (int) usage.getCompletionTokens());
            }
        }
        String m = resp.getMetadata().getModel();
        if (m != null && !m.isEmpty()) {
            used.set(m);
        }
    }

    private String extractText(ChatResponse resp) {
        if (resp == null || resp.getResult() == null || resp.getResult().getOutput() == null) {
            return "";
        }
        String t = resp.getResult().getOutput().getText();
        return t == null ? "" : t;
    }

    private void record(LlmChatRequest req, Target t, String usedModel, Integer pt, Integer ct,
                        int outChars, long firstTokenAt, long start, boolean ok, String err, boolean fallback) {
        try {
            ModelCallLog logRow = new ModelCallLog();
            logRow.setUserId(req.userId());
            logRow.setConversationId(req.conversationId());
            logRow.setProvider(t.provider());
            logRow.setModel(usedModel != null && !usedModel.isEmpty() ? usedModel : t.modelName());
            logRow.setKind("chat");
            logRow.setPromptTokens(pt != null ? pt : 0);
            logRow.setCompletionTokens(ct != null ? ct : (ok ? Math.max(1, outChars / 2) : 0)); // 尾包缺 usage 时按字数粗估
            logRow.setFirstTokenMs(firstTokenAt == 0 ? null : (int) ((firstTokenAt - start) / 1_000_000));
            logRow.setTotalMs((int) ((System.nanoTime() - start) / 1_000_000));
            logRow.setRouteReason(req.routeReason());
            logRow.setFallback(fallback);
            logRow.setSuccess(ok);
            logRow.setErrorCode(err);
            callLogService.record(logRow);
        } catch (Exception e) {
            log.warn("call log failed (ignored): {}", e.toString());
        }
    }
}
