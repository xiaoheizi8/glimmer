package cn.yzfy.glimmerserver.unit;

import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.common.exception.ErrorCode;
import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.service.impl.JwtTokenService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JwtTokenServiceTest {

    JwtTokenService svc(GlimmerProperties p) {
        return new JwtTokenService(p);
    }

    GlimmerProperties props() {
        GlimmerProperties p = new GlimmerProperties();
        p.getAuth().setJwtSecret("unit-test-secret");
        return p;
    }

    @Test
    void accessRoundTrip() {
        JwtTokenService s = svc(props());
        assertEquals(42L, s.parseAccessToken(s.issueAccessToken(42L)));
    }

    @Test
    void typeCrossUseRejected() {
        JwtTokenService s = svc(props());
        String refresh = s.issueRefreshToken(7L);
        BizException e = assertThrows(BizException.class, () -> s.parseAccessToken(refresh));
        assertEquals(ErrorCode.TOKEN_INVALID, e.getErrorCode());
    }

    @Test
    void tamperedTokenRejected() {
        JwtTokenService s = svc(props());
        String t = s.issueAccessToken(1L) + "x";
        assertThrows(BizException.class, () -> s.parseAccessToken(t));
    }

    @Test
    void otherSecretCannotVerify() {
        String t = svc(props()).issueAccessToken(9L);
        GlimmerProperties p2 = props();
        p2.getAuth().setJwtSecret("another-secret");
        BizException e = assertThrows(BizException.class, () -> svc(p2).parseAccessToken(t));
        assertEquals(ErrorCode.UNAUTHORIZED, e.getErrorCode());
    }

    @Test
    void expiredRejected() {
        GlimmerProperties p = props();
        p.getAuth().setAccessTtlMinutes(-1);
        String t = svc(p).issueAccessToken(3L);
        assertThrows(BizException.class, () -> svc(p).parseAccessToken(t));
    }
}
