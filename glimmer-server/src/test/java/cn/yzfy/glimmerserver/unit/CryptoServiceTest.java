package cn.yzfy.glimmerserver.unit;

import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.service.impl.AesGcmCryptoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class CryptoServiceTest {

    AesGcmCryptoService crypto;

    @BeforeEach
    void setup() {
        GlimmerProperties props = new GlimmerProperties();
        props.getCrypto().setAesKey("ZGV2LW9ubHktMzItYnl0ZXMta2V5LWRvLW5vdC11c2U=");
        crypto = new AesGcmCryptoService(props);
    }

    @Test
    void roundTrip() {
        String text = "今晚的月亮很圆，想和你说说话 🌙";
        assertEquals(text, crypto.decrypt(crypto.encrypt(text)));
    }

    @Test
    void sameInputDifferentCipher() {
        byte[] a = crypto.encrypt("x");
        byte[] b = crypto.encrypt("x");
        assertFalse(Arrays.equals(a, b), "GCM nonce 应随机");
    }

    @Test
    void tamperedReturnsNull() {
        byte[] c = crypto.encrypt("hello");
        c[c.length - 1] ^= 0x01;
        assertNull(crypto.decrypt(c), "tag 校验失败必须返回 null，不得抛穿");
    }

    @Test
    void emptyAndShort() {
        assertEquals("", crypto.decrypt(crypto.encrypt("")));
        assertNull(crypto.decrypt(new byte[4]));
        assertNull(crypto.decrypt(null));
        assertEquals(0, crypto.encrypt(null).length);
    }

    @Test
    void longText() {
        String long_ = "记".repeat(5000);
        assertEquals(long_, crypto.decrypt(crypto.encrypt(long_)));
    }
}
