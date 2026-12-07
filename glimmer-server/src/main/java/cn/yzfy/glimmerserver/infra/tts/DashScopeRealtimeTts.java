package cn.yzfy.glimmerserver.infra.tts;

import cn.yzfy.glimmerserver.config.GlimmerProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.CompletionStage;

/**
 * 百炼 Qwen3-TTS-Flash-Realtime（OpenAI Realtime 风格事件协议，裸 WebSocket 文本帧 JSON）：
 *   连接 wss://dashscope.aliyuncs.com/api-ws/v1/realtime?model=...（Bearer 鉴权）
 *   → session.update {voice, response_format:"pcm", sample_rate:24000}
 *   → input_text_buffer.append {text} → input_text_buffer.commit
 *   ← session.created / session.updated / response.audio.delta（base64 PCM16 mono 24k）/ response.done
 * 用 JDK HttpClient WebSocket（协议实测通），Flux.create 桥接。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DashScopeRealtimeTts implements TtsGateway {

    private static final ObjectMapper M = new ObjectMapper();
    private static final String DEFAULT_URL = "wss://dashscope.aliyuncs.com/api-ws/v1/realtime";

    private final GlimmerProperties props;

    @Override
    public boolean available() {
        return !props.getVoice().getTts().getApiKey().isBlank();
    }

    @Override
    public Flux<byte[]> synthesize(String sentence) {
        if (!available() || sentence == null || sentence.isBlank()) {
            return Flux.empty();
        }
        GlimmerProperties.Voice.Tts t = props.getVoice().getTts();
        String url = (t.getProviderUrl().isBlank() ? DEFAULT_URL : t.getProviderUrl())
                + "?model=" + t.getModel();

        return Flux.<byte[]>create(sink -> {
            Listener listener = new Listener(sink, t, sentence);
            HttpClient.newHttpClient().newWebSocketBuilder()
                    .header("Authorization", "Bearer " + t.getApiKey())
                    .buildAsync(URI.create(url), listener)
                    .whenComplete((ws, err) -> {
                        if (err != null) {
                            sink.error(err);
                            return;
                        }
                        listener.attach(ws);
                        sink.onDispose(() -> {
                            try {
                                ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
                            } catch (Exception ignore) {
                                ws.abort();
                            }
                        });
                    });
        }, FluxSink.OverflowStrategy.BUFFER);
    }

    /** 连接建立后按序发三条指令；入站逐事件出音频。 */
    private final class Listener implements WebSocket.Listener {
        private final FluxSink<byte[]> sink;
        private final GlimmerProperties.Voice.Tts t;
        private final String sentence;
        private final StringBuilder buf = new StringBuilder();
        private WebSocket ws;

        Listener(FluxSink<byte[]> sink, GlimmerProperties.Voice.Tts t, String sentence) {
            this.sink = sink;
            this.t = t;
            this.sentence = sentence;
        }

        void attach(WebSocket ws) {
            this.ws = ws;
            ws.request(1);
            String setup = sessionUpdate(t) + "\u0000" + appendText(sentence) + "\u0000" + commit();
            String[] parts = setup.split("\u0000");
            ws.sendText(parts[0], true)
                    .thenCompose(v -> ws.sendText(parts[1], true))
                    .thenCompose(v -> ws.sendText(parts[2], true))
                    .exceptionally(e -> {
                        sink.error(e);
                        return null;
                    });
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buf.append(data);
            if (last) {
                String ev = buf.toString();
                buf.setLength(0);
                handle(ev);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            sink.error(error);
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            sink.complete();
            return null;
        }

        private void handle(String ev) {
            try {
                var node = M.readTree(ev);
                String type = node.path("type").asText("");
                switch (type) {
                    case "response.audio.delta" -> {
                        String b64 = node.path("delta").asText("");
                        if (!b64.isEmpty()) {
                            sink.next(Base64.getDecoder().decode(b64));
                        }
                    }
                    case "response.done", "session.finished" -> sink.complete();
                    case "error" -> {
                        log.warn("tts error event: {}", abbrev(ev));
                        sink.error(new IllegalStateException("tts error: "
                                + node.path("error").path("message").asText("unknown")));
                    }
                    default -> {
                        // session.created / updated / buffer.committed / response.created 等忽略
                    }
                }
            } catch (Exception e) {
                log.debug("tts evt parse skip: {}", e.getMessage());
            }
        }
    }

    private String sessionUpdate(GlimmerProperties.Voice.Tts t) {
        try {
            return M.writeValueAsString(Map.of(
                    "event_id", "g_" + System.nanoTime(),
                    "type", "session.update",
                    "session", Map.of(
                            "voice", t.getVoice(),
                            "response_format", "pcm",
                            "sample_rate", 24000)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String appendText(String text) {
        try {
            return M.writeValueAsString(Map.of(
                    "event_id", "g_" + System.nanoTime(),
                    "type", "input_text_buffer.append", "text", text));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String commit() {
        return "{\"event_id\":\"g_" + System.nanoTime() + "\",\"type\":\"input_text_buffer.commit\"}";
    }

    private static String abbrev(String s) {
        return s.length() > 300 ? s.substring(0, 300) + "…" : s;
    }
}
