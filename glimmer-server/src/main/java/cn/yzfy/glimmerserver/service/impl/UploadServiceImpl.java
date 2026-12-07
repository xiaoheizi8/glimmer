package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.common.exception.ErrorCode;
import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.service.UploadService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class UploadServiceImpl implements UploadService {

    /** content-type → 存储扩展名 */
    private static final Map<String, String> ALLOWED = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/webp", "webp",
            "image/gif", "gif");

    private final GlimmerProperties props;

    @Override
    public String store(MultipartFile file, Long userId) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "文件为空");
        }
        String ext = ALLOWED.get(file.getContentType() == null
                ? "" : file.getContentType().toLowerCase());
        if (ext == null) {
            throw new BizException(ErrorCode.PARAM_ERROR, "仅支持 jpg/png/webp/gif");
        }
        long max = props.getUpload().getMaxMb() * 1024 * 1024;
        if (file.getSize() > max) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "图片不能超过 " + props.getUpload().getMaxMb() + "MB");
        }
        String month = YearMonth.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        String name = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        Path dir = root().resolve(String.valueOf(userId)).resolve(month);
        try {
            Files.createDirectories(dir);
            file.transferTo(dir.resolve(name));
        } catch (IOException e) {
            log.warn("upload save failed: {}", e.toString());
            throw BizException.of(ErrorCode.SYSTEM_ERROR);
        }
        return "/uploads/" + userId + "/" + month + "/" + name;
    }

    @Override
    public String resolveAbsPath(String url) {
        if (url == null || !url.startsWith("/uploads/")) {
            return null;
        }
        try {
            Path base = root().toAbsolutePath().normalize();
            Path p = base.resolve(url.substring("/uploads/".length())).normalize();
            // 防穿越：必须仍在 uploads 根下
            if (!p.startsWith(base) || !Files.isRegularFile(p)) {
                return null;
            }
            return p.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private Path root() {
        return Paths.get(props.getUpload().getDir());
    }
}
