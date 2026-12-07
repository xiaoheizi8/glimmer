package cn.yzfy.glimmerserver.service;

import cn.yzfy.glimmerserver.dto.ChatSendDTO;

import java.util.function.Consumer;

/**
 * 语音对话（M3）：文本进 → LLM token 流 → 句级流水线逐句 TTS → 音频块出。
 * 与文字链路共用会话/记忆/审核/persona；voice 会话 channel=voice 落库。
 */
public interface VoiceService {

    /**
     * 一轮语音对话。
     *
     * @param turnSink      取消句柄（speak 内构建后立即交付，供生成期间 barge_in）
     * @param onMeta        会话/用户消息 id（收到即回，新会话靠它拿 id）
     * @param onTextDelta   逐字文本（端侧同步显示字幕）
     * @param onSentence    完整句（端侧可提前显示）
     * @param onAudio       音频块（PCM16 mono 24000 little-endian），TTS 不可用时不发
     * @param onDone        收尾（conversationId/messageId）
     * @param onError       错误（含打断后取消不算错）
     */
    void speak(Long userId, ChatSendDTO dto,
               Consumer<Turn> turnSink,
               java.util.function.BiConsumer<Long, Long> onMeta,
               Consumer<String> onTextDelta,
               Consumer<String> onSentence,
               Consumer<byte[]> onAudio,
               java.util.function.BiConsumer<Long, Long> onDone,
               Consumer<String> onError);

    /** 一轮生成的控制句柄。 */
    interface Turn {
        /** 打断：中断 LLM 生成 + flush 音频队列；返回已生成的部分文本（端侧决定落不落）。 */
        String cancel();
    }
}
