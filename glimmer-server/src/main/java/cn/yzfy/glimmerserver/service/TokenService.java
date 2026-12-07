package cn.yzfy.glimmerserver.service;

/**
 * JWT 签发/校验（access+refresh 双 token，选型 §3.5）。
 */
public interface TokenService {

    String issueAccessToken(Long userId);

    String issueRefreshToken(Long userId);

    /** 校验 access，非法/过期抛 BizException(UNAUTHORIZED/TOKEN_INVALID)。 */
    Long parseAccessToken(String token);

    /** 校验 refresh 并返回 userId（用于续期）。 */
    Long parseRefreshToken(String token);

    /** 吊销（logout）：按 jti 进名单直到自然过期；无效 token 静默忽略。 */
    void revoke(String token);

    /** 吊销某用户全部已签发 token（重置密码）：以 uid 为粒度，iat 早于吊销时刻的一律拒绝。 */
    void revokeAllForUser(Long userId);
}
