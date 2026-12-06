package cn.yzfy.glimmerserver.service;

/**
 * 邮箱验证码：生成、发送、校验。单实例内存态（Caffeine），与选型 §3.6「Redis 替身」一致。
 */
public interface VerificationCodeService {

    /** scene: register / reset。60s 重发限频，5 分钟有效。 */
    void send(String email, String scene);

    /** 校验并消费（一次性）。 */
    boolean verify(String email, String scene, String code);
}
