import java.net.URI;
import java.net.http.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** 裸连百炼 realtime TTS：打印会话 created 与所有事件头 80 字。args: apiKey [model] */
public class TtsWirePeek {
    public static void main(String[] a) throws Exception {
        String key = a[0];
        String model = a.length > 1 ? a[1] : "qwen3-tts-flash-realtime";
        CountDownLatch done = new CountDownLatch(1);
        AtomicBoolean sent = new AtomicBoolean();
        WebSocket ws = HttpClient.newHttpClient().newWebSocketBuilder()
                .header("Authorization", "Bearer " + key)
                .buildAsync(URI.create("wss://dashscope.aliyuncs.com/api-ws/v1/realtime?model=" + model),
                        new WebSocket.Listener() {
                            StringBuilder sb = new StringBuilder();
                            @Override
                            public CompletionStage<?> onText(WebSocket w, CharSequence data, boolean last) {
                                sb.append(data);
                                if (last) {
                                    String m = sb.toString();
                                    sb.setLength(0);
                                    System.out.println("EVT(" + m.length() + "): " + m.substring(0, Math.min(110, m.length())));
                                    if (m.contains("response.done") || m.contains("session.finished")) done.countDown();
                                    if (m.contains("\"error\"")) done.countDown();
                                }
                                w.request(1);
                                return null;
                            }
                            @Override
                            public void onError(WebSocket w, Throwable e) {
                                System.out.println("ERR: " + e);
                                done.countDown();
                            }
                        }).join();
        System.out.println("OPENED");
        // 不等 created，直接按时序发（若 created 先到会先打印）
        ws.sendText("{\"event_id\":\"e1\",\"type\":\"session.update\",\"session\":{"
                + "\"voice\":\"Cherry\",\"response_format\":\"pcm\",\"sample_rate\":24000}}", true);
        Thread.sleep(300);
        ws.sendText("{\"event_id\":\"e2\",\"type\":\"input_text_buffer.append\",\"text\":\"你好，我是测试。\"}", true);
        ws.sendText("{\"event_id\":\"e3\",\"type\":\"input_text_buffer.commit\"}", true);
        done.await(20, TimeUnit.SECONDS);
        try { ws.sendClose(1000, "bye").join(); } catch (Exception ignore) {}
        System.exit(0);
    }
}
