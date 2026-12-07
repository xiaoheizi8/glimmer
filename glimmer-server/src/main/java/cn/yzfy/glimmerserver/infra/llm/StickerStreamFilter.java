package cn.yzfy.glimmerserver.infra.llm;

import cn.yzfy.glimmerserver.common.util.StickerMarkers;
import cn.yzfy.glimmerserver.service.StickerService;

/**
 * SSE 流式表情包解析器：把模型输出的 [[sticker:情绪词]] 边流边替换成 [[sticker:真实URL]]。
 * <p>
 * 标记可能被任意截断成多个 delta（如 "[[sti" + "cker:开" + "心]]"），未闭合部分扣在缓冲区，
 * 凑齐才解析下发；流结束（flush）仍未闭合则原样吐出（当作普通文本，不吞内容）。
 * 情绪词解析不到（乱写/词表外）则整个标记丢弃，宁可无图不可坏气泡。
 * <p>
 * 非线程安全：一次流一个实例。
 */
public final class StickerStreamFilter {

    private final StickerService stickerService;
    private final StringBuilder hold = new StringBuilder();
    private int replaced;

    public StickerStreamFilter(StickerService stickerService) {
        this.stickerService = stickerService;
    }

    /** 表情包链路关闭时：传 null，完整标记一律丢弃（防历史模仿裸吐到端上） */
    public StickerStreamFilter() {
        this(null);
    }

    /** 喂入一个 delta，返回当前可安全下发的文本（可能为空串） */
    public String push(String delta) {
        hold.append(delta);
        return drain(false);
    }

    /** 流结束：吐出全部残留 */
    public String flush() {
        return drain(true);
    }

    /** 本次流成功替换的标记数（落 meta / 日志） */
    public int replacedCount() {
        return replaced;
    }

    private String drain(boolean eof) {
        StringBuilder out = new StringBuilder();
        String s = hold.toString();
        int i = 0;
        while (i < s.length()) {
            int open = s.indexOf(StickerMarkers.PREFIX, i);
            if (open < 0) {
                int keep = eof ? 0 : danglingPrefix(s);
                out.append(s, i, s.length() - keep);
                resetTail(s, s.length() - keep);
                return out.toString();
            }
            out.append(s, i, open);
            int close = s.indexOf(StickerMarkers.SUFFIX, open + StickerMarkers.PREFIX.length());
            if (close < 0) {
                if (!eof) {
                    hold.setLength(0);
                    hold.append(s, open, s.length());   // 等后续 delta 补齐 ]]
                    return out.toString();
                }
                out.append(s, open, s.length());        // 断流残缺：原样，交给清洗器兜底
                hold.setLength(0);
                return out.toString();
            }
            String url = stickerService == null ? null
                    : stickerService.resolveMarker(
                            s.substring(open + StickerMarkers.PREFIX.length(), close));
            if (url != null) {
                out.append(StickerMarkers.PREFIX).append(url).append(StickerMarkers.SUFFIX);
                replaced++;
            }
            i = close + StickerMarkers.SUFFIX.length();
        }
        hold.setLength(0);
        return out.toString();
    }

    /** 尾部恰是 PREFIX 的前缀（"[[st"）时扣住，防止跨 delta 标记漏判 */
    private static int danglingPrefix(String s) {
        int max = Math.min(s.length(), StickerMarkers.PREFIX.length() - 1);
        for (int k = max; k > 0; k--) {
            if (s.endsWith(StickerMarkers.PREFIX.substring(0, k))) {
                return k;
                }
        }
        return 0;
    }

    private void resetTail(String s, int from) {
        String tail = s.substring(from);
        hold.setLength(0);
        hold.append(tail);
    }
}
