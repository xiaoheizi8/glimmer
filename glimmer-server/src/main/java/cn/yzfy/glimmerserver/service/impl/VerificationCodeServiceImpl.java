package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.common.exception.ErrorCode;
import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.service.MailService;
import cn.yzfy.glimmerserver.service.VerificationCodeService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;

@Slf4j
@Service
public class VerificationCodeServiceImpl implements VerificationCodeService {

    private final MailService mailService;
    private final Cache<String, String> codes;
    private final Cache<String, Boolean> resendGuard;
    private final SecureRandom random = new SecureRandom();

    public VerificationCodeServiceImpl(GlimmerProperties props, MailService mailService) {
        this.mailService = mailService;
        this.codes = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(props.getCode().getTtlSeconds()))
                .maximumSize(100_000).build();
        this.resendGuard = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(props.getCode().getResendIntervalSeconds()))
                .maximumSize(100_000).build();
    }

    @Override
    public void send(String email, String scene) {
        String guardKey = scene + ":" + email.toLowerCase();
        if (resendGuard.getIfPresent(guardKey) != null) {
            throw BizException.of(ErrorCode.CODE_TOO_FREQUENT);
        }
        String code = String.format("%06d", random.nextInt(1_000_000));
        codes.put(guardKey, code);
        resendGuard.put(guardKey, Boolean.TRUE);
        // 仅 DEBUG 级输出（生产 log level=INFO 不可见）：本地 E2E 取码用
        log.debug("code issued {} scene={} -> {}", code, scene, email);
        mailService.sendCode(email, code, scene);
    }

    @Override
    public boolean verify(String email, String scene, String code) {
        String guardKey = scene + ":" + email.toLowerCase();
        String expect = codes.getIfPresent(guardKey);
        if (expect != null && expect.equals(code)) {
            codes.invalidate(guardKey);
            return true;
        }
        return false;
    }
}
