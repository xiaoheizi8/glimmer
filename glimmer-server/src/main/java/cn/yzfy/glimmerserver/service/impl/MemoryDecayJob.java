package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.mapper.MemoryItemMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 记忆热度每日衰减：0.995^90 ≈ 0.64，三个月前的普通记忆自然沉底（min-heat 0.30 挡召回）。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MemoryDecayJob {

    private final MemoryItemMapper memoryItemMapper;
    private final GlimmerProperties props;

    @Scheduled(cron = "0 30 4 * * *")
    public void decay() {
        try {
            int n = memoryItemMapper.decayAll(props.getMemory().getDecayDaily());
            log.info("memory decay applied rows={} factor={}", n, props.getMemory().getDecayDaily());
        } catch (Exception e) {
            log.warn("memory decay failed: {}", e.toString());
        }
    }
}
