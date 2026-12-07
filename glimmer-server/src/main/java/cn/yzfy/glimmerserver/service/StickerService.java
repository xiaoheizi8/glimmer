package cn.yzfy.glimmerserver.service;

import java.util.List;

/**
 * 表情包素材服务：LLM 在回复里写 [[sticker:情绪词]]，本服务负责把情绪词解析成真实图片 URL。
 * <p>
 * 双源（本地优先）：<ol>
 *   <li>用户上传目录 &lt;upload.dir&gt;/stickers/&lt;情绪&gt;/ 下的本地图片（经 /uploads/** 回读）</li>
 *   <li>内置 ChineseBQB manifest（classpath，构建期预生成，运行时零外部 API 调用）</li>
 * </ol>
 */
public interface StickerService {

    /** 总开关（glimmer.sticker.enabled） */
    boolean enabled();

    /** 可用情绪词（本地 + 内置并集），注入 system prompt 供模型选择 */
    List<String> availableEmotions();

    /**
     * 解析 [[sticker:...]] 标记的内部内容。
     *
     * @param inner 标记内文本：情绪词（可能带修饰，如「超级开心」）或模型抄回的 URL
     * @return 可下发的图片 URL；无法解析返回 null（调用方应丢弃该标记）
     */
    String resolveMarker(String inner);
}
