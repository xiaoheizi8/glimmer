package cn.yzfy.glimmerserver.config;

import cn.yzfy.glimmerserver.ws.VoiceWebSocketHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * 语音 WS 端点：/ws/voice?token=<access>&conv=<id>&persona=<code>
 * （浏览器/端侧 WS 无法带自定义 Header，握手用 query token 鉴权，Handler 内校验）。
 */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

    private final VoiceWebSocketHandler voiceHandler;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(voiceHandler, "/ws/voice").setAllowedOriginPatterns("*");
    }
}
