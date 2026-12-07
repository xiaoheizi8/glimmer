package cn.yzfy.glimmerserver.service;

/**
 * 敏感内容字段级加密（AES-256-GCM，输出 iv||ciphertext+tag）。
 * 消息正文 / 记忆摘要 / 人设 prompt 统一走这里，密钥只在配置注入，禁止散落实现。
 */
public interface CryptoService {

    byte[] encrypt(String plain);

    /** 解密失败返回 null（兼容历史明文/损坏行），由调用方决定降级展示。 */
    String decrypt(byte[] cipher);

    /** 当前主密钥指纹（sha256 hex 前 12 位），密文头部记账用，支持密钥轮换 */
    String masterKeyId();
}
