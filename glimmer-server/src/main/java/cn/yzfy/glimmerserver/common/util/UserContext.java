package cn.yzfy.glimmerserver.common.util;

/**
 * 当前登录用户上下文：AuthInterceptor 解析 JWT 后写入，afterCompletion 清理。
 * 虚拟线程按请求隔离，ThreadLocal 安全。
 */
public final class UserContext {

    private static final ThreadLocal<Long> UID = new ThreadLocal<>();

    private UserContext() {
    }

    public static void set(Long userId) {
        UID.set(userId);
    }

    public static Long get() {
        return UID.get();
    }

    public static void clear() {
        UID.remove();
    }
}
