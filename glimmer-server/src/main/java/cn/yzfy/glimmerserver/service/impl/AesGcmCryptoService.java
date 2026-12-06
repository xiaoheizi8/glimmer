package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.service.CryptoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

@Slf4j
@Service
@RequiredArgsConstructor
public class AesGcmCryptoService implements CryptoService {

    private static final int IV_LEN = 12;      // GCM 标准 96bit nonce
    private static final int TAG_BITS = 128;

    private final GlimmerProperties props;
    private final SecureRandom random = new SecureRandom();
    private volatile SecretKeySpec cachedKey;

    @Override
    public byte[] encrypt(String plain) {
        if (plain == null) {
            return new byte[0];
        }
        try {
            byte[] iv = new byte[IV_LEN];
            random.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key(), new GCMParameterSpec(TAG_BITS, iv));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(ct, 0, out, iv.length, ct.length);
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("encrypt failed", e);
        }
    }

    @Override
    public String decrypt(byte[] cipher) {
        if (cipher == null || cipher.length <= IV_LEN) {
            return null;
        }
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(TAG_BITS, Arrays.copyOf(cipher, IV_LEN)));
            byte[] plain = c.doFinal(cipher, IV_LEN, cipher.length - IV_LEN);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("decrypt failed (bad key or corrupted row): {}", e.toString());
            return null;
        }
    }

    private SecretKeySpec key() {
        SecretKeySpec k = cachedKey;
        if (k == null) {
            synchronized (this) {
                k = cachedKey;
                if (k == null) {
                    k = buildKey(props.getCrypto().getAesKey());
                    cachedKey = k;
                }
            }
        }
        return k;
    }

    private SecretKeySpec buildKey(String configured) {
        if (configured == null || configured.isBlank()) {
            log.error("glimmer.crypto.aes-key 未配置，使用随机开发密钥（勿用于生产）");
            byte[] raw = new byte[32];
            random.nextBytes(raw);
            return new SecretKeySpec(raw, "AES");
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(configured);
        } catch (Exception ignore) {
            raw = configured.getBytes(StandardCharsets.UTF_8);   // 非 Base64 时按原文处理
        }
        if (raw.length != 16 && raw.length != 24 && raw.length != 32) {
            try {
                raw = MessageDigest.getInstance("SHA-256").digest(raw); // 兜底：任意配置串归一到 32B
            } catch (Exception e) {
                throw new IllegalStateException("aes key init failed", e);
            }
        }
        return new SecretKeySpec(raw, "AES");
    }
}
