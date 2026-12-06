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
}
