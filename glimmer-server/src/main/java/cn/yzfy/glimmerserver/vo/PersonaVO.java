package cn.yzfy.glimmerserver.vo;

import lombok.Data;

/** 人格卡片（切换条用；不含 prompt 等敏感字段）。 */
@Data
public class PersonaVO {
    private String code;
    private String name;
    private String tagline;
    private String avatarKey;
    private Boolean isDefault;
}
