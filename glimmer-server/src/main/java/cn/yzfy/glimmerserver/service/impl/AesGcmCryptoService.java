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
    private static final int KEY_ID_LEN = 8;   // 密文头部主密钥指纹（轮换重加密依据）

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
            // 头部 8 字节主密钥指纹：轮换后可按 kid 筛出旧密文重加密
            byte[] out = new byte[KEY_ID_LEN + iv.length + ct.length];
            System.arraycopy(keyIdBytes(), 0, out, 0, KEY_ID_LEN);
            System.arraycopy(iv, 0, out, KEY_ID_LEN, iv.length);
            System.arraycopy(ct, 0, out, KEY_ID_LEN + iv.length, ct.length);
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
        // 新格式 kid||iv||ct 优先；失败回退旧格式 iv||ct（GCM 认证标签保证不会误判）
        if (cipher.length > KEY_ID_LEN + IV_LEN) {
            String s = doDecrypt(cipher, KEY_ID_LEN);
            if (s != null) {
                return s;
            }
        }
        return doDecrypt(cipher, 0);
    }

    private String doDecrypt(byte[] cipher, int off) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(TAG_BITS, cipher, off, IV_LEN));
            byte[] plain = c.doFinal(cipher, off + IV_LEN, cipher.length - off - IV_LEN);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public String masterKeyId() {
        return keyIdHex();
    }

    private volatile byte[] keyIdBytes;
    private volatile String keyIdHexCache;

    /** 主密钥指纹：SHA-256(key||salt) 前 8 字节 hex，随密钥变化 */
    private byte[] keyIdBytes() {
        byte[] b = keyIdBytes;
        if (b == null) {
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                md.update(key().getEncoded());
                md.update("glimmer-kid-v1".getBytes(StandardCharsets.UTF_8));
                b = Arrays.copyOf(md.digest(), KEY_ID_LEN);
                StringBuilder sb = new StringBuilder();
                for (byte x : b) {
                    sb.append(String.format("%02x", x));
                }
                keyIdHexCache = sb.toString();
                keyIdBytes = b;
            } catch (Exception e) {
                throw new IllegalStateException("key id init failed", e);
            }
        }
        return b;
    }

    private String keyIdHex() {
        keyIdBytes();
        return keyIdHexCache;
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
