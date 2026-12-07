package cn.yzfy.glimmerserver.ws;

import cn.yzfy.glimmerserver.dto.ChatSendDTO;
import cn.yzfy.glimmerserver.service.TokenService;
import cn.yzfy.glimmerserver.service.VoiceService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;

import java.net.URI;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 语音 WS 协议 v1（M3.1）：
 *
 * 握手：GET /ws/voice?token=<access JWT>（query 鉴权，浏览器/端侧无法带 Header 时通用）
 * 上行（文本帧 JSON）：
 *   {"type":"say","content":"...","conversationId":9,"personaCode":"listener","clientMsgId":".."}
 *   {"type":"cancel"}                      -- 打断（barge_in）
 * 下行：
 *   文本帧 {"type":"meta","conversationId":..,"userMessageId":..}
 *          {"type":"delta","t":".."}            -- 字幕逐字
 *          {"type":"sentence","t":".."}         -- 完整句
 *          {"type":"audio_begin","seq":N}       -- 一句音频开始
 *          {"type":"done","conversationId":..,"messageId":..,"totalMs":..}
 *          {"type":"error","msg":".."}
 *   二进制帧：PCM16 mono 24000 little-endian 音频块（audio_begin 之后连续到达）
 *
 * 一期 ASR 在端侧（系统识别/后续接入），服务端收文本即说话。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VoiceWebSocketHandler extends AbstractWebSocketHandler {

    private static final ObjectMapper M = new ObjectMapper();

    private final TokenService tokenService;
    private final VoiceService voiceService;
    private final cn.yzfy.glimmerserver.mapper.AppUserMapper userMapper;
    private final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();

    /** session -> 当前生成轮次句柄（cancel 用） */
    private final Map<String, VoiceService.Turn> turns = new ConcurrentHashMap<>();

    @Override
    protected void handleTextMessage(WebSocketSession ws, TextMessage message) {
        try {
            JsonNode n = M.readTree(message.getPayload());
            String type = n.path("type").asText("");
            if ("cancel".equals(type)) {
                VoiceService.Turn t = turns.get(ws.getId());
                if (t != null) {
                    t.cancel();
                    sendJson(ws, Map.of("type", "sentence", "t", ""));   // 清字幕
                }
                return;
            }
            if (!"say".equals(type)) {
                return;
            }
            if (turns.containsKey(ws.getId())) {
                sendJson(ws, Map.of("type", "error", "msg", "上一条还在说"));
                return;
            }
            Long userId = auth(ws);
            if (userId == null) {
                ws.close(CloseStatus.NOT_ACCEPTABLE.withReason("bad token"));
                return;
            }
            ChatSendDTO dto = new ChatSendDTO();
            dto.setContent(n.path("content").asText(""));
            if (dto.getContent().isBlank()) {
                sendJson(ws, Map.of("type", "error", "msg", "没听到内容"));
                return;
            }
            if (n.has("conversationId") && n.get("conversationId").asLong() > 0) {
                dto.setConversationId(n.get("conversationId").asLong());
            }
            dto.setPersonaCode(n.path("personaCode").asText(null));
            if (dto.getPersonaCode() == null || dto.getPersonaCode().isBlank()) {
                cn.yzfy.glimmerserver.entity.AppUser u = userMapper.selectById(userId);
                if (u != null && u.getPersonaCode() != null && !u.getPersonaCode().isBlank()) {
                    dto.setPersonaCode(u.getPersonaCode());   // 缺省走用户默认人格
                }
            }
            dto.setClientMsgId(n.path("clientMsgId").asText(null));

            long start = System.nanoTime();
            final int[] seq = {0};
            // 先占位防并发 say；speak 内部会通过 turnSink 替换为真句柄
            turns.put(ws.getId(), () -> "");
            pool.execute(() -> {
                try {
                    voiceService.speak(userId, dto,
                            t -> turns.put(ws.getId(), t),
                            (cId, uId) -> sendJsonQuiet(ws, Map.of(
                                    "type", "meta", "conversationId", cId, "userMessageId", uId)),
                            delta -> sendJsonQuiet(ws, Map.of("type", "delta", "t", delta)),
                            sentence -> {
                                sendJsonQuiet(ws, Map.of("type", "sentence", "t", sentence));
                                sendJsonQuiet(ws, Map.of("type", "audio_begin", "seq", ++seq[0]));
                            },
                            pcm -> {
                                try {
                                    if (ws.isOpen()) {
                                        synchronized (ws) {
                                            ws.sendMessage(new BinaryMessage(ByteBuffer.wrap(pcm)));
                                        }
                                    }
                                } catch (Exception e) {
                                    log.debug("voice audio frame dropped: {}", e.toString());
                                }
                            },
                            (convId, msgId) -> sendJsonQuiet(ws, Map.of(
                                    "type", "done", "conversationId", convId, "messageId", msgId,
                                    "totalMs", (System.nanoTime() - start) / 1_000_000)),
                            err -> sendJsonQuiet(ws, Map.of("type", "error", "msg", err)));
                } catch (Exception e) {
                    log.warn("voice turn failed: {}", e.toString());
                    sendJsonQuiet(ws, Map.of("type", "error", "msg", "语音服务开小差了"));
                } finally {
                    turns.remove(ws.getId());
                }
            });
        } catch (Exception e) {
            log.warn("voice frame parse failed: {}", e.toString());
        }
    }

    private Long auth(WebSocketSession ws) {
        String q = ws.getUri() == null ? null : ws.getUri().getQuery();
        if (q == null) {
            return null;
        }
        for (String kv : q.split("&")) {
            if (kv.startsWith("token=")) {
                try {
                    return tokenService.parseAccessToken(
                            java.net.URLDecoder.decode(kv.substring(6), java.nio.charset.StandardCharsets.UTF_8));
                } catch (Exception e) {
                    return null;
                }
            }
        }
        return null;
    }

    private void sendJson(WebSocketSession ws, Map<String, ?> payload) throws Exception {
        if (ws.isOpen()) {
            synchronized (ws) {
                ws.sendMessage(new TextMessage(M.writeValueAsString(payload)));
            }
        }
    }

    private void sendJsonQuiet(WebSocketSession ws, Map<String, ?> payload) {
        try {
            sendJson(ws, payload);
        } catch (Exception e) {
            log.debug("voice send failed: {}", e.toString());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession ws, CloseStatus status) {
        VoiceService.Turn t = turns.remove(ws.getId());
        if (t != null) {
            t.cancel();
        }
    }
}
