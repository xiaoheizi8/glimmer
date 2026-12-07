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
    /** true=用户自建（可编辑/删除）；official 人格为 false */
    private boolean custom;
    /** 仅本人 ugc 详情接口回填（编辑回显）；列表与 official 恒为 null */
    private String prompt;
}
