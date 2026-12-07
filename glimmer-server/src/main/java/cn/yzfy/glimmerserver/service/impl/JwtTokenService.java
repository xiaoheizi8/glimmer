package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.common.exception.ErrorCode;
import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.service.TokenService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Date;
import java.util.UUID;

/**
 * JWT 签发/校验 + 吊销名单（Caffeine，按 token 剩余寿命自动过期）。
 * 单实例部署内存名单即够；logout 后 access/refresh 立即失效。
 */
@Service
@RequiredArgsConstructor
public class JwtTokenService implements TokenService {

    private static final String CLAIM_TYPE = "typ";
    private static final String TYPE_ACCESS = "a";
    private static final String TYPE_REFRESH = "r";

    private final GlimmerProperties props;
    private volatile SecretKey key;

    /** uid -> 吊销时刻：iat 早于此刻的 token 一律拒绝（重置密码全端下线） */
    private final java.util.concurrent.ConcurrentHashMap<String, Long> revokedBefore =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** jti -> 剩余寿命毫秒；到期自动清除（自定义 Expiry） */
    private final java.util.concurrent.ConcurrentHashMap<String, Long> revoked =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** jti -> 吊销标记，按剩余寿命过期 */
    private final Cache<String, Boolean> revokedCache = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfter(new com.github.benmanes.caffeine.cache.Expiry<String, Boolean>() {
                @Override
                public long expireAfterCreate(String jti, Boolean v, long currentTime) {
                    Long ttl = revoked.get(jti);
                    return ttl == null ? 0 : ttl * 1_000_000L;   // ms -> nanos
                }

                @Override
                public long expireAfterUpdate(String jti, Boolean v, long currentTime, long currentDuration) {
                    return currentDuration;
                }

                @Override
                public long expireAfterRead(String jti, Boolean v, long currentTime, long currentDuration) {
                    return currentDuration;
                }
            })
            .build();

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

    @Override
    public void revoke(String token) {
        try {
            Claims c = Jwts.parser().verifyWith(key()).build()
                    .parseSignedClaims(token).getPayload();
            long ttlMillis = c.getExpiration().getTime() - System.currentTimeMillis();
            if (ttlMillis > 0 && c.getId() != null) {
                revoked.put(c.getId(), ttlMillis);
                revokedCache.put(c.getId(), Boolean.TRUE);
            }
        } catch (JwtException | IllegalArgumentException ignored) {
            // 本来就无效/过期的 token 无需吊销
        }
    }

    @Override
    public void revokeAllForUser(Long userId) {
        revokedBefore.put(String.valueOf(userId), System.currentTimeMillis());
        // 该用户 token 最长活 30 天：条目保留到最旧 token 自然过期后由下次覆盖清理
    }

    private String issue(Long userId, String type, long ttlMillis) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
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
            String jti = c.getId();   // 老版本 token 没有 jti：跳过逐只吊销，仍受 revokeAll 管辖
            if (jti != null && Boolean.TRUE.equals(revokedCache.getIfPresent(jti))) {
                throw BizException.of(ErrorCode.UNAUTHORIZED);
            }
            Long cutoff = revokedBefore.get(c.getSubject());
            if (cutoff != null && c.getIssuedAt() != null && c.getIssuedAt().getTime() < cutoff) {
                throw BizException.of(ErrorCode.UNAUTHORIZED);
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
