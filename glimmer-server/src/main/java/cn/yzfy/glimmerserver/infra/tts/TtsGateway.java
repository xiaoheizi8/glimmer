package cn.yzfy.glimmerserver.infra.tts;

import reactor.core.publisher.Flux;

/**
 * TTS 抽象（PRD ≤1s 首声：句级流水线逐句合成）。
 * 实现：DashScopeWebSocketTts（qwen3-tts-flash-realtime，复用 DASHSCOPE key）。
 */
public interface TtsGateway {

    /**
     * 一句话 → 音频块流（PCM16 mono 22050Hz little-endian，端侧转 WAV/AudioTrack）。
     * 订阅即开始合成；错误以 Flux error 下发，调用方决定降级（回退纯文本）。
     */
    Flux<byte[]> synthesize(String sentence);

    /** 是否已配置可用（缺 key 时语音入口直接给友好错误，不假装能合成）。 */
    boolean available();
}
