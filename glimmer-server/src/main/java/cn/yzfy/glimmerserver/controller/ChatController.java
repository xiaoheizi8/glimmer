package cn.yzfy.glimmerserver.controller;

import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.common.exception.ErrorCode;
import cn.yzfy.glimmerserver.common.util.JsonUtils;
import cn.yzfy.glimmerserver.common.util.UserContext;
import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.dto.ChatSendDTO;
import cn.yzfy.glimmerserver.service.ChatService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;

/**
 * SSE 流式对话。事件协议见 weiguang-dev-plan.md §3：
 * meta -> delta* -> (memory_ref)? -> done / error。
 */
@Slf4j
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;
    private final GlimmerProperties props;
    private final TaskExecutor applicationTaskExecutor; // 虚拟线程（spring.threads.virtual.enabled）

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@RequestBody @Valid ChatSendDTO dto) {
        Long userId = UserContext.get();
        SseEmitter emitter = new SseEmitter(props.getChat().getSseTimeoutSeconds() * 1000);
        applicationTaskExecutor.execute(() ->
                chatService.streamChat(userId, dto, new SseSink(emitter)));
        emitter.onCompletion(() -> log.debug("sse completed"));
        emitter.onTimeout(emitter::complete);
        return emitter;
    }

    /** service 层输出端口的 SSE 实现；IO 异常视为端断开，静默终止流。 */
    private class SseSink implements ChatService.ChatStreamSink {

        private final SseEmitter emitter;
        private boolean broken = false;

        SseSink(SseEmitter emitter) {
            this.emitter = emitter;
        }

        @Override
        public void meta(long conversationId, long userMessageId) {
            send("meta", java.util.Map.of("conversationId", conversationId, "userMessageId", userMessageId));
        }

        @Override
        public void delta(String text) {
            sendRaw("delta", text);
        }

        @Override
        public void memoryRef(int count) {
            send("memory_ref", java.util.Map.of("count", count));
        }

        @Override
        public void done(DoneInfo info) {
            send("done", info);
            complete();
        }

        @Override
        public void fail(Throwable e) {
            // 只暴露业务文案；未知异常一律固定话术，内部细节留在服务端日志
            if (e instanceof BizException b) {
                send("error", java.util.Map.of("code", b.getErrorCode().getCode(), "msg", b.getMessage()));
            } else {
                log.warn("sse stream error: {}", e.toString());
                send("error", java.util.Map.of("code", 5000, "msg", ErrorCode.SYSTEM_ERROR.getMsg()));
            }
            complete();
        }

        @SneakyThrows
        private void send(String event, Object data) {
            if (!broken) {
                try {
                    emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
                } catch (IOException | IllegalStateException e) {
                    broken = true; // 客户端断开
                }
            }
        }

        @SneakyThrows
        private void sendRaw(String event, String data) {
            if (!broken) {
                try {
                    // delta 走 JSON 字符串包装，避免换行破坏 SSE 帧
                    emitter.send(SseEmitter.event().name(event)
                            .data(JsonUtils.toJson(java.util.Map.of("t", data)),
                                    MediaType.APPLICATION_JSON));
                } catch (IOException | IllegalStateException e) {
                    broken = true;
                }
            }
        }

        private void complete() {
            if (!broken) {
                try {
                    emitter.complete();
                } catch (Exception ignore) {
                    // already completed
                }
            }
        }
    }
}
