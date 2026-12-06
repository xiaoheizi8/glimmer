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
}
