package cn.yzfy.glimmerserver.common.util;

import java.util.regex.Pattern;

/**
 * 表情包标记协议：assistant 消息里以 [[sticker:URL]] 表示一张表情包。
 * <p>
 * 落库保留标记（端侧渲染成图片气泡）；<b>注入 LLM 历史前必须 sanitize</b>——
 * 否则模型模仿历史里的裸 URL 直接吐链接（参考项目线上事故：TTS 还会把 URL 念出来），
 * 清洗成语义占位后模型只知道「这里发过一个表情包」。
 */
public final class StickerMarkers {

    public static final String PREFIX = "[[sticker:";
    public static final String SUFFIX = "]]";

    /** 语义占位：LLM 不会把它当 URL 模仿 */
    public static final String PLACEHOLDER = "(此处发表了一个表情包)";

    /** [[sticker:...]] 标记（内容可能是情绪词/URL/乱写的东西），不跨行 */
    private static final Pattern MARKER = Pattern.compile("\\[\\[sticker:[^\\]\\n]*]]");

    /** 整行是图片 URL（模型裸吐的情形） */
    private static final Pattern URL_LINE = Pattern.compile(
            "^\\s*(?:https?://\\S+\\.(?:gif|jpe?g|png|webp)(?:\\?\\S*)?|https?://cdn\\.jsdelivr\\.net/\\S+|/uploads/\\S+)\\s*$",
            Pattern.CASE_INSENSITIVE);

    private StickerMarkers() {
    }

    /** 清洗文本：标记与裸图片 URL 行 → 占位。用于历史注入 prompt / TTS 分句前。 */
    public static String sanitize(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String cleaned = MARKER.matcher(text).replaceAll(PLACEHOLDER);
        if (cleaned.contains("http") || cleaned.contains("/uploads/")) {
            String[] lines = cleaned.split("\n", -1);
            StringBuilder sb = new StringBuilder(cleaned.length());
            for (int i = 0; i < lines.length; i++) {
                if (URL_LINE.matcher(lines[i]).matches()) {
                    sb.append(PLACEHOLDER);
                } else {
                    sb.append(lines[i]);
                }
                if (i < lines.length - 1) {
                    sb.append('\n');
                }
            }
            cleaned = sb.toString();
        }
        return cleaned;
    }

    /** 整条文本是否就是一个纯标记（气泡独立成图的情形） */
    public static boolean isPureMarker(String text) {
        if (text == null) {
            return false;
        }
        String t = text.trim();
        return t.startsWith(PREFIX) && t.endsWith(SUFFIX) && t.length() > PREFIX.length() + SUFFIX.length()
                && t.indexOf(']', PREFIX.length()) == t.length() - 2;
    }
}
