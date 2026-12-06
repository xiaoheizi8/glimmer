package cn.yzfy.glimmerserver.controller;

import cn.yzfy.glimmerserver.common.api.PageResult;
import cn.yzfy.glimmerserver.common.util.BeanCopyUtils;
import cn.yzfy.glimmerserver.common.util.UserContext;
import cn.yzfy.glimmerserver.entity.Message;
import cn.yzfy.glimmerserver.service.ConversationService;
import cn.yzfy.glimmerserver.service.CryptoService;
import cn.yzfy.glimmerserver.vo.ConversationVO;
import cn.yzfy.glimmerserver.vo.MessageVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/conversations")
@RequiredArgsConstructor
public class ConversationController {

    private final ConversationService conversationService;
    private final CryptoService cryptoService;

    /** 会话分页（last_message_at 倒序） */
    @GetMapping
    public PageResult<ConversationVO> page(@RequestParam(defaultValue = "1") long current,
                                           @RequestParam(defaultValue = "20") long size) {
        return conversationService.page(UserContext.get(), current, size);
    }

    /** Room 增量同步：返回 id > cursor 的消息（正文已解密） */
    @GetMapping("/{id}/messages")
    public List<MessageVO> sync(@PathVariable Long id,
                                @RequestParam(defaultValue = "0") long cursor,
                                @RequestParam(defaultValue = "50") int limit) {
        return conversationService.syncAfterCursor(UserContext.get(), id, cursor, limit)
                .stream().map(this::toVo).toList();
    }

    private MessageVO toVo(Message m) {
        MessageVO vo = BeanCopyUtils.copy(m, MessageVO.class);
        String plain = cryptoService.decrypt(m.getContentEnc());
        vo.setContent(plain);
        vo.setDegraded(plain == null);
        vo.setMeta(m.getContentMeta());
        return vo;
    }
}
