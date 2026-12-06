package cn.yzfy.glimmerserver.common.util;

import org.springframework.beans.BeanUtils;

import java.util.List;

/**
 * DTO/Entity/VO 浅拷贝工具：同名字段自动搬运，避免成排 setter。
 * 注意：浅拷贝，嵌套对象共享引用；跨层字段名须保持一致（数据库 snake_case -> 驼峰由 MP 处理）。
 * 性能热点（如批量转换）后续可换 MapStruct 编译期生成，接口不变。
 */
public final class BeanCopyUtils {

    private BeanCopyUtils() {
    }

    public static <T> T copy(Object source, Class<T> targetClass) {
        if (source == null) {
            return null;
        }
        try {
            T target = targetClass.getDeclaredConstructor().newInstance();
            BeanUtils.copyProperties(source, target);
            return target;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("copy to " + targetClass.getSimpleName() + " failed", e);
        }
    }

    public static void copy(Object source, Object target) {
        if (source != null && target != null) {
            BeanUtils.copyProperties(source, target);
        }
    }

    public static <S, T> List<T> copyList(List<S> sources, Class<T> targetClass) {
        return sources.stream().map(s -> copy(s, targetClass)).toList();
    }
}
