package cn.yzfy.glimmerserver.vo;

import lombok.Data;

import java.time.OffsetDateTime;

@Data
public class UserVO {
    private Long id;
    private String email;
    private String nickname;
    private String personaCode;
    private OffsetDateTime createdAt;
}
