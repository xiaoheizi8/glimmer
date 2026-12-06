package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.common.exception.ErrorCode;
import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.service.TokenService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Date;

@Service
@RequiredArgsConstructor
public class JwtTokenService implements TokenService {

    private static final String CLAIM_TYPE = "typ";
    private static final String TYPE_ACCESS = "a";
    private static final String TYPE_REFRESH = "r";

    private final GlimmerProperties props;
    private volatile SecretKey key;

    @Override
    public String issueAccessToken(Long userId) {
        return issue(userId, TYPE_ACCESS, props.getAuth().getAccessTtlMinutes() * 60_000L);
    }

    @Override
    public String issueRefreshToken(Long userId) {
        return issue(userId, TYPE_REFRESH, props.getAuth().getRefreshTtlDays() * 86_400_000L);
    }

    @Override
    public Long parseAccessToken(String token) {
        return parse(token, TYPE_ACCESS);
    }

    @Override
    public Long parseRefreshToken(String token) {
        return parse(token, TYPE_REFRESH);
    }

    private String issue(Long userId, String type, long ttlMillis) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim(CLAIM_TYPE, type)
                .issuedAt(new Date(now))
                .expiration(new Date(now + ttlMillis))
                .signWith(key())
                .compact();
    }

    private Long parse(String token, String expectType) {
        try {
            Claims c = Jwts.parser().verifyWith(key()).build()
                    .parseSignedClaims(token).getPayload();
            if (!expectType.equals(c.get(CLAIM_TYPE, String.class))) {
                throw BizException.of(ErrorCode.TOKEN_INVALID);
            }
            return Long.valueOf(c.getSubject());
        } catch (BizException e) {
            throw e;
        } catch (JwtException | IllegalArgumentException e) {
            throw BizException.of(ErrorCode.UNAUTHORIZED);
        }
    }

    private SecretKey key() {
        SecretKey k = key;
        if (k == null) {
            try {
                // 任意配置串 -> SHA-256 -> 32B HMAC key（生产注入高熵 secret 即可）
                byte[] raw = MessageDigest.getInstance("SHA-256")
                        .digest(props.getAuth().getJwtSecret().getBytes(StandardCharsets.UTF_8));
                k = new SecretKeySpec(raw, "HmacSHA256");
                key = k;
            } catch (Exception e) {
                throw new IllegalStateException("jwt key init failed", e);
            }
        }
        return k;
    }
}
