package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.service.CryptoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 字段级密文的两类一次性维护（跑完打 DONE 日志，重启不再触发）：
 * <ol>
 *   <li><b>密钥轮换</b>：设 GLIMMER_AES_KEY_PREV=旧密钥 —— 新钥能解开的行跳过，
 *       解不开的用旧钥解密后重加密（kid 头保证幂等可重跑）。
 *       覆盖 message.content_enc / memory_item.summary_enc+keywords_enc / persona.prompt_enc。</li>
 *   <li><b>明文迁移</b>：设 GLIMMER_MIGRATE_PLAIN=1 —— 把历史明文列（memory_item.keywords
 *       text[]）迁入对应 *_enc，并清空明文列。</li>
 * </ol>
 * 约定单实例维护窗口执行（双实例混跑会互相写对方解不开的密文）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KeyRotationRunner implements ApplicationRunner {

    private final JdbcTemplate jdbc;
    private final CryptoService cryptoService;
    private final GlimmerProperties props;

    @Override
    public void run(ApplicationArguments args) {
        String prev = System.getenv("GLIMMER_AES_KEY_PREV");
        boolean migratePlain = "1".equals(System.getenv("GLIMMER_MIGRATE_PLAIN"));
        if ((prev == null || prev.isBlank()) && !migratePlain) {
            return;   // 常规启动零开销
        }
        CryptoService oldCrypto = null;
        if (prev != null && !prev.isBlank()) {
            GlimmerProperties oldProps = new GlimmerProperties();
            oldProps.getCrypto().setAesKey(prev);
            oldCrypto = new AesGcmCryptoService(oldProps);
            log.warn("key rotation start: current kid={}", cryptoService.masterKeyId());
            int n1 = rotate("message", "content_enc", oldCrypto);
            int n2 = rotate("memory_item", "summary_enc", oldCrypto);
            int n3 = rotate("memory_item", "keywords_enc", oldCrypto);
            int n4 = rotate("persona", "prompt_enc", oldCrypto);
            log.warn("key rotation DONE: message={} memory={} kw={} persona={}", n1, n2, n3, n4);
        }
        if (migratePlain) {
            int moved = migratePlainKeywords();
            log.warn("plaintext keywords migration DONE rows={}", moved);
        }
    }

    /** 新钥解不开且旧钥解得开的行 → 重加密。幂等，可安全重跑。 */
    private int rotate(String table, String column, CryptoService oldCrypto) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, " + column + " AS enc FROM " + table
                        + " WHERE " + column + " IS NOT NULL");
        int changed = 0;
        for (Map<String, Object> row : rows) {
            byte[] enc = (byte[]) row.get("enc");
            if (enc == null || enc.length == 0 || cryptoService.decrypt(enc) != null) {
                continue;   // 已是当前密钥
            }
            String plain = oldCrypto.decrypt(enc);
            if (plain == null) {
                log.error("rotation skip: {} id={} undecryptable by BOTH keys", table, row.get("id"));
                continue;
            }
            jdbc.update("UPDATE " + table + " SET " + column + " = ? WHERE id = ?",
                    cryptoService.encrypt(plain), row.get("id"));
            changed++;
        }
        log.warn("rotation {}:{} changed={}/{}", table, column, changed, rows.size());
        return changed;
    }

    /** 旧明文 keywords text[] → keywords_enc（PG array 字面量整串加密），并清空明文列。 */
    private int migratePlainKeywords() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, keywords::text AS kw FROM memory_item "
                        + "WHERE keywords_enc IS NULL AND cardinality(keywords) > 0");
        for (Map<String, Object> row : rows) {
            jdbc.update("UPDATE memory_item SET keywords_enc = ?, keywords = '{}' WHERE id = ?",
                    cryptoService.encrypt(String.valueOf(row.get("kw"))), row.get("id"));
        }
        return rows.size();
    }
}
