package cn.yzfy.glimmerserver.vo;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.Map;

@Data
public class MessageVO {
    private Long id;
    private String role;
    private String kind;
    /** 已解密正文；解密失败（密钥轮换期/损坏）为 null 且 degraded=true */
    private String content;
    private boolean degraded;
    private Map<String, Object> meta;
    private OffsetDateTime createdAt;
}
