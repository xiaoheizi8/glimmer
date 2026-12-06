package cn.yzfy.glimmerserver.vo;

import lombok.Data;

import java.time.OffsetDateTime;

@Data
public class ConversationVO {
    private Long id;
    private String personaCode;
    private String channel;
    private String title;
    private Integer messageCount;
    private OffsetDateTime lastMessageAt;
}
