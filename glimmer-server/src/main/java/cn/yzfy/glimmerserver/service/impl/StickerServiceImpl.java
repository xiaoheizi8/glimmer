package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.service.StickerService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;

/**
 * 双源表情包素材（接口注释为准）。内置 manifest 为 情绪 -> jsdelivr CDN URL 列表，
 * 启动一次性加载；本地目录 stickers/&lt;情绪&gt;/ 图片优先并可覆盖内置池。
 * 运行时零外部 API 调用。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StickerServiceImpl implements StickerService {

    /** 本地表情池相对 upload 根的子目录（经 /uploads/** 静态映射直接回读） */
    private static final String LOCAL_SUBDIR = "stickers";
    private static final List<String> IMAGE_EXTS = List.of(".gif", ".jpg", ".jpeg", ".png", ".webp");

    private final GlimmerProperties props;
    private final ResourceLoader resourceLoader;
    /** 与 MemoryExtractServiceImpl 同款：manifest 解析独立 mapper，不赌容器 autoconfig（Boot4 Jackson3 迁移期） */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 情绪 -> URL 池（内置 + 本地合并，本地在前优先抽） */
    private final Map<String, List<String>> pools = new ConcurrentHashMap<>();
    /** 保序情绪词表（注入 prompt 用，内置顺序为准） */
    private final List<String> emotionOrder = new ArrayList<>();
    private volatile long lastLocalScan;

    @PostConstruct
    public void load() {
        if (!props.getSticker().isEnabled()) {
            log.info("表情包已禁用（glimmer.sticker.enabled=false）");
            return;
        }
        loadBuiltin();
        scanLocal();
        if (pools.isEmpty()) {
            log.warn("表情包素材池为空：聊天将不带表情");
        } else {
            long total = pools.values().stream().mapToLong(List::size).sum();
            log.info("表情包加载完成：{} 种情绪 / {} 个素材源", pools.size(), total);
        }
    }

    private void loadBuiltin() {
        try {
            Resource res = resourceLoader.getResource(props.getSticker().getManifest());
            try (InputStream in = res.getInputStream()) {
                JsonNode root = objectMapper.readTree(in);
                root.properties().forEach(e -> {
                    List<String> urls = new ArrayList<>();
                    e.getValue().forEach(u -> {
                        if (u.isTextual() && !u.asText().isBlank()) {
                            urls.add(u.asText());
                        }
                    });
                    if (!urls.isEmpty()) {
                        pools.put(e.getKey(), new ArrayList<>(urls));   // 副本，供本地合并插前
                        emotionOrder.add(e.getKey());
                    }
                });
            }
        } catch (Exception ex) {
            log.warn("内置表情包 manifest 加载失败：{}", ex.toString());
        }
    }

    /** 扫本地 stickers/&lt;情绪&gt;/ 目录：命中的情绪本地插最前；新情绪直接建池 */
    private synchronized void scanLocal() {
        lastLocalScan = System.currentTimeMillis();
        Path base = Paths.get(props.getUpload().getDir()).toAbsolutePath().normalize().resolve(LOCAL_SUBDIR);
        if (!Files.isDirectory(base)) {
            return;
        }
        try (Stream<Path> dirs = Files.list(base)) {
            dirs.filter(Files::isDirectory).forEach(d -> {
                String emo = d.getFileName().toString();
                List<String> urls = new ArrayList<>();
                try (Stream<Path> fs = Files.list(d)) {
                    fs.filter(f -> {
                        String n = f.getFileName().toString().toLowerCase(Locale.ROOT);
                        return IMAGE_EXTS.stream().anyMatch(n::endsWith);
                    }).sorted(Comparator.comparing(f -> f.getFileName().toString())).forEach(f ->
                            urls.add("/uploads/" + LOCAL_SUBDIR + "/" + emo + "/" + f.getFileName()));
                } catch (Exception ignored) {
                }
                if (!urls.isEmpty()) {
                    urls.addAll(pools.getOrDefault(emo, List.of()));
                    pools.put(emo, urls);
                    if (!emotionOrder.contains(emo)) {
                        emotionOrder.add(emo);
                    }
                    log.info("本地表情池合并：{} +{} 张", emo, urls.size());
                }
            });
        } catch (Exception ex) {
            log.warn("本地表情目录扫描失败：{}", ex.toString());
        }
    }

    @Override
    public boolean enabled() {
        return props.getSticker().isEnabled() && !pools.isEmpty();
    }

    @Override
    public List<String> availableEmotions() {
        return List.copyOf(emotionOrder);
    }

    @Override
    public String resolveMarker(String inner) {
        if (!props.getSticker().isEnabled() || inner == null || inner.isBlank()) {
            return null;
        }
        String s = inner.trim();
        // 模型抄回 URL（历史模仿残留）：可信前缀原样放行
        if (s.startsWith("http://") || s.startsWith("https://") || s.startsWith("/uploads/")) {
            return isImageUrl(s) ? s : null;
        }
        // 情绪词精确命中
        List<String> pool = pools.get(s);
        // 未命中：子串模糊（「超级开心」→「开心」；取最长包含 key，避免「开心」抢走「不开心」——否定词场景宁可不出图）
        if (pool == null) {
            String best = null;
            for (String emo : emotionOrder) {
                if (s.contains(emo) && (best == null || best.length() < emo.length())) {
                    best = emo;
                }
            }
            if (best == null && s.length() >= 2 && s.length() <= 4 && System.currentTimeMillis() - lastLocalScan > 60_000) {
                scanLocal();               // 新补的本地表情 1 分钟内生效
                pool = pools.get(s);
            }
            if (pool == null) {
                pool = best != null ? pools.get(best) : null;
            }
        }
        if (pool == null || pool.isEmpty()) {
            return null;
        }
        return pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
    }

    /** 防呆：拒绝 .html 之类非图片 URL 注入（jsdelivr 上任何仓库路径都可能被模型拼出来） */
    private static boolean isImageUrl(String url) {
        String path = url.toLowerCase(Locale.ROOT);
        int q = path.indexOf('?');
        if (q >= 0) {
            path = path.substring(0, q);
        }
        return IMAGE_EXTS.stream().anyMatch(path::endsWith)
                && (path.startsWith("/uploads/") || path.startsWith("https://cdn.jsdelivr.net/"));
    }

    /** 单测/预热注入（LinkedHashMap 保序，测试可控） */
    Map<String, List<String>> poolsSnapshot() {
        return new LinkedHashMap<>(pools);
    }
}
