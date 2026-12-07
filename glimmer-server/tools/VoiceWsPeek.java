import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** 语音 WS 协议 E2E 客户端：一轮 say 收全流；再一轮 say 测试 cancel（barge-in）。 */
public class VoiceWsPeek {

    static volatile long t0 = 0;
    static AtomicInteger binFrames = new AtomicInteger();
    static AtomicLong binBytes = new AtomicLong();
    static AtomicLong firstDeltaMs = new AtomicLong(-1);
    static AtomicLong firstAudioMs = new AtomicLong(-1);
    static CountDownLatch done = new CountDownLatch(1);
    static StringBuilder events = new StringBuilder();

    public static void main(String[] args) throws Exception {
        String base = args[0];          // ws://127.0.0.1:8080/ws/voice
        String token = args[1];
        String text = args.length > 2 ? args[2] : "我最近老是失眠，心里挺烦的";

        WebSocket ws = HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create(base + "?token=" + token), new WebSocket.Listener() {
                    StringBuilder partial = new StringBuilder();

                    @Override
                    public CompletionStage<?> onText(WebSocket w, CharSequence data, boolean last) {
                        partial.append(data);
                        if (last) {
                            String m = partial.toString();
                            partial.setLength(0);
                            long ms = System.currentTimeMillis() - t0;
                            if (m.contains("\"delta\"") && firstDeltaMs.get() < 0) {
                                firstDeltaMs.set(ms);
                            }
                            if (m.length() < 200) {
                                events.append(ms).append("ms TX< ").append(m).append('\n');
                            } else {
                                events.append(ms).append("ms TX< ").append(m.substring(0, 160)).append("…\n");
                            }
                            if (m.contains("\"done\"") || m.contains("\"error\"")) {
                                done.countDown();
                            }
                        }
                        w.request(1);
                        return null;
                    }

                    @Override
                    public CompletionStage<?> onBinary(WebSocket w, ByteBuffer data, boolean last) {
                        binBytes.addAndGet(data.remaining());
                        if (binFrames.getAndIncrement() == 0) {
                            firstAudioMs.set(System.currentTimeMillis() - t0);
                        }
                        w.request(1);
                        return null;
                    }

                    @Override
                    public CompletionStage<?> onClose(WebSocket w, int code, String reason) {
                        events.append("CLOSE ").append(code).append(' ').append(reason).append('\n');
                        done.countDown();
                        return null;
                    }

                    @Override
                    public void onError(WebSocket w, Throwable e) {
                        events.append("ERR ").append(e).append('\n');
                        done.countDown();
                    }
                }).join();

        t0 = System.currentTimeMillis();
        ws.sendText("{\"type\":\"say\",\"content\":\"" + text + "\",\"personaCode\":\"listener\"}", true);
        boolean finished = done.await(90, TimeUnit.SECONDS);
        System.out.println("=== round1 finished=" + finished);
        System.out.println("firstDeltaMs=" + firstDeltaMs.get());
        System.out.println("firstAudioMs=" + firstAudioMs.get());
        System.out.println("audioFrames=" + binFrames.get() + " bytes=" + binBytes.get());
        System.out.print(events);

        if (args.length > 3 && "barge".equals(args[3])) {
            // 第二轮：发长请求，2 秒后 cancel，应收到快速收尾
            long b0 = System.currentTimeMillis();
            done = new CountDownLatch(1);
            binFrames = new AtomicInteger();
            t0 = b0;
            ws.sendText("{\"type\":\"say\",\"content\":\"给我讲讲你印象最深的一次经历，详细一点，慢慢说\"}",
                    true);
            Thread.sleep(1500);
            long c0 = System.currentTimeMillis();
            ws.sendText("{\"type\":\"cancel\"}", true);
            long framesAtCancel = binFrames.get();
            System.out.println("=== cancel sent at +" + (c0 - b0) + "ms, audioFramesBeforeCancel=" + framesAtCancel);
            done.await(30, TimeUnit.SECONDS);
            long settled = System.currentTimeMillis() - c0;
            System.out.println("turn settled +" + settled + "ms after cancel, totalAudioFrames=" + binFrames.get()
                    + " (delta during-cancel-window=" + (binFrames.get() - framesAtCancel) + ")");
        }
        ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
        System.exit(0);
    }
}
