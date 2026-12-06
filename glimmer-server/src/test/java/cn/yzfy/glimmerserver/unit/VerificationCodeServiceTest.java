package cn.yzfy.glimmerserver.unit;

import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.common.exception.ErrorCode;
import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.service.MailService;
import cn.yzfy.glimmerserver.service.impl.VerificationCodeServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class VerificationCodeServiceTest {

    AtomicReference<String> lastCode = new AtomicReference<>();
    VerificationCodeServiceImpl svc;

    @BeforeEach
    void setup() {
        GlimmerProperties props = new GlimmerProperties();   // ttl 300s / resend 60s
        MailService capturing = (to, code, scene) -> lastCode.set(code);
        svc = new VerificationCodeServiceImpl(props, capturing);
    }

    @Test
    void sendThenVerifyOnce() {
        svc.send("A@Example.com", "register");
        String code = lastCode.get();
        assertNotNull(code);
        assertTrue(code.matches("\\d{6}"));
        assertTrue(svc.verify("a@example.com", "register", code));  // 大小写无关
        assertFalse(svc.verify("a@example.com", "register", code), "一次性，不可重放");
    }

    @Test
    void wrongCodeFails() {
        svc.send("b@ex.com", "register");
        assertFalse(svc.verify("b@ex.com", "register", "999999"));
    }

    @Test
    void resendThrottled() {
        svc.send("c@ex.com", "register");
        BizException e = assertThrows(BizException.class, () -> svc.send("c@ex.com", "register"));
        assertEquals(ErrorCode.CODE_TOO_FREQUENT, e.getErrorCode());
        // 不同 scene 不互斥
        assertDoesNotThrow(() -> svc.send("c@ex.com", "reset"));
    }

    @Test
    void sceneIsolation() {
        svc.send("d@ex.com", "register");
        String code = lastCode.get();
        assertFalse(svc.verify("d@ex.com", "reset", code));
    }
}
