package cn.yzfy.glimmerserver.service;

import org.springframework.web.multipart.MultipartFile;

/**
 * 图片上传（P0 图片理解的第一步）：落本地磁盘，返回可回读 URL。
 * 2C4G 成本策略：先本地存，量大再切对象存储（接口不变只换实现）。
 */
public interface UploadService {

    /**
     * 校验类型/大小后保存。
     *
     * @return 相对 URL，形如 /uploads/{userId}/{yyyyMM}/{uuid}.jpg
     */
    String store(MultipartFile file, Long userId);

    /** URL → 本地绝对路径（非法/越界返回 null）。 */
    String resolveAbsPath(String url);
}
