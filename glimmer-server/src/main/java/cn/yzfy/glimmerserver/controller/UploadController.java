package cn.yzfy.glimmerserver.controller;

import cn.yzfy.glimmerserver.common.api.R;
import cn.yzfy.glimmerserver.common.util.UserContext;
import cn.yzfy.glimmerserver.service.UploadService;
import cn.yzfy.glimmerserver.vo.UploadVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 图片上传（聊天附件）：登录用户可用，返回相对 URL，随后随 /api/chat/stream 的 imageUrl 发送。
 */
@RestController
@RequestMapping("/api/uploads")
@RequiredArgsConstructor
public class UploadController {

    private final UploadService uploadService;

    @PostMapping
    public R<UploadVO> upload(@RequestParam("file") MultipartFile file) {
        Long userId = UserContext.get();   // AuthInterceptor 已保证登录
        String url = uploadService.store(file, userId);
        UploadVO vo = new UploadVO();
        vo.setUrl(url);
        vo.setSize(file.getSize());
        return R.ok(vo);
    }
}
