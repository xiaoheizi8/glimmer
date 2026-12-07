package cn.yzfy.glimmerserver.common.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

/** PG 专有类型的文本字面量（配合 JDBC stringtype=unspecified 直写 vector/text[]）。 */
public final class PgText {

    private PgText() {
    }

    /** text[] 字面量：{"a","b"}；空集合 → "{}"。元素内转义 \\ 与 \"。 */
    public static String textArray(List<String> values) {
        if (values == null || values.isEmpty()) {
            return "{}";
        }
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"')
                    .append(values.get(i).replace("\\", "\\\\").replace("\"", "\\\""))
                    .append('"');
        }
        return sb.append('}').toString();
    }

    /** vector 文本形式：[0.1,0.2,...]。 */
    public static String vector(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 8 + 2).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }

    /** text[] 字面量反解析（支持 \" 与 \\ 转义）；解析失败返回空表。 */
    public static java.util.List<String> parseTextArray(String literal) {
        if (literal == null || literal.length() < 2) {
            return java.util.List.of();
        }
        String s = literal.trim();
        if (!s.startsWith("{") || !s.endsWith("}")) {
            return java.util.List.of();
        }
        String body = s.substring(1, s.length() - 1);
        if (body.isEmpty()) {
            return java.util.List.of();
        }
        java.util.List<String> out = new java.util.ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuote = false;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '\\' && i + 1 < body.length()) {
                cur.append(body.charAt(++i));
            } else if (c == '"') {
                inQuote = !inQuote;
            } else if (c == ',' && !inQuote) {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(cur.toString());
        return out;
    }

    public static String sha256Hex(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("sha-256 unavailable", e);
        }
    }
}
