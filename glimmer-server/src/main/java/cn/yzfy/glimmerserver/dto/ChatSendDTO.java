package cn.yzfy.glimmerserver.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ChatSendDTO {

    /** 为空则新建会话 */
    private Long conversationId;

    @NotBlank @Size(max = 4000)
    private String content;

    /** 端侧生成的幂等键（弱网重传） */
    @Size(max = 40)
    private String clientMsgId;

    /** 人格 code（listener/analyst/healer）；仅新会话生效，空则用默认 */
    @Size(max = 32)
    private String personaCode;

    /** 聊天附件图片（/api/uploads 返回的相对 URL）；非空走视觉模型 */
    @Size(max = 200)
    private String imageUrl;

    /** true=不开新线程（会话列表「新建对话」后首条消息用；conversationId 非空时无效） */
    private Boolean forceNew;
}
