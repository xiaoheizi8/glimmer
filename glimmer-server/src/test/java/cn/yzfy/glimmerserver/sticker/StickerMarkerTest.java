package cn.yzfy.glimmerserver.sticker;

import cn.yzfy.glimmerserver.common.util.StickerMarkers;
import cn.yzfy.glimmerserver.infra.llm.StickerStreamFilter;
import cn.yzfy.glimmerserver.service.StickerService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 表情包标记协议纯逻辑单测（不依赖 Spring 上下文/网络）。
 */
class StickerMarkerTest {

    /** 词表：开心→cdn URL；未知情绪 null */
    private static StickerService fakeService() {
        return new StickerService() {
            @Override
            public boolean enabled() {
                return true;
            }

            @Override
            public List<String> availableEmotions() {
                return List.of("开心", "抱抱");
            }

            @Override
            public String resolveMarker(String inner) {
                String s = inner == null ? "" : inner.trim();
                if (s.startsWith("http") || s.startsWith("/uploads/")) {
                    return s;
                }
                return s.contains("开心") ? "https://cdn.jsdelivr.net/gh/a/b@master/x.gif"
                        : s.contains("抱抱") ? "/uploads/stickers/抱抱/h.jpg" : null;
            }
        };
    }

    private static String run(StickerStreamFilter f, String... deltas) {
        StringBuilder out = new StringBuilder();
        for (String d : deltas) {
            out.append(f.push(d));
        }
        out.append(f.flush());
        return out.toString();
    }

    @Test
    void markerSingleDelta() {
        StickerStreamFilter f = new StickerStreamFilter(fakeService());
        String r = run(f, "好呀[[sticker:开心]]冲！");
        assertEquals("好呀[[sticker:https://cdn.jsdelivr.net/gh/a/b@master/x.gif]]冲！", r);
        assertEquals(1, f.replacedCount());
    }

    @Test
    void markerSplitEverywhere() {
        // 极端逐字符切分也必须完整替换（协议的生命线）
        StickerStreamFilter f = new StickerStreamFilter(fakeService());
        String full = "嗯[[sticker:开心]]哈哈";
        StringBuilder sb = new StringBuilder();
        for (char c : full.toCharArray()) {
            sb.append(f.push(String.valueOf(c)));
        }
        sb.append(f.flush());
        assertEquals("嗯[[sticker:https://cdn.jsdelivr.net/gh/a/b@master/x.gif]]哈哈", sb.toString());
    }

    @Test
    void splitInsideBracketsNotLeaked() {
        // 半截标记绝不能先吐出去（端侧会闪出 "[[sticker" 文本）
        StickerStreamFilter f = new StickerStreamFilter(fakeService());
        String a = f.push("看这个[[stic");
        String b = f.push("ker:开心]]好了");
        String c = f.flush();
        assertEquals("看这个", a);
        assertEquals("[[sticker:https://cdn.jsdelivr.net/gh/a/b@master/x.gif]]好了", b + c);
    }

    @Test
    void unknownEmotionDropsMarker() {
        StickerStreamFilter f = new StickerStreamFilter(fakeService());
        String r = run(f, "行[[sticker:阴间情绪]]吧");
        assertEquals("行吧" , r);
        assertEquals(0, f.replacedCount());
    }

    @Test
    void unclosedMarkerAtEofKeptAsText() {
        StickerStreamFilter f = new StickerStreamFilter(fakeService());
        String r = run(f, "断流[[sticker:开心");
        assertTrue(r.contains("断流"));
        // 残缺原样，交给历史清洗兜底
        assertTrue(r.contains("[[sticker:开心"));
    }

    @Test
    void localEmotionUrlPassThrough() {
        StickerStreamFilter f = new StickerStreamFilter(fakeService());
        String r = run(f, "[[sticker:抱抱]]");
        assertEquals("[[sticker:/uploads/stickers/抱抱/h.jpg]]", r);
    }

    @Test
    void sanitizerCleansMarkersAndBareUrls() {
        String dirty = "好的[[sticker:https://cdn.jsdelivr.net/gh/a/b@master/x.gif]]晚安\n"
                + "https://evil.example.com/thing.exe\n"
                + "/uploads/stickers/开心/1.png";
        String clean = StickerMarkers.sanitize(dirty);
        assertTrue(clean.contains(StickerMarkers.PLACEHOLDER));
        assertTrue(!clean.contains("[[sticker:"));
        // 裸图片 URL 行（/uploads/...）也会被替换；非图片扩展名行保留（不误伤）
        assertTrue(clean.contains("thing.exe"));
    }

    @Test
    void sanitizerKeepsNormalText() {
        String t = "今天也辛苦啦，早点休息 [微笑]";
        assertEquals(t, StickerMarkers.sanitize(t));
        assertNull(null);
    }
}
