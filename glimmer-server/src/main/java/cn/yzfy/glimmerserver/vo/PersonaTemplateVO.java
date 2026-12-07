package cn.yzfy.glimmerserver.vo;

import lombok.Data;

/**
 * 人格创建模板（GET /api/personas/templates）：一键预填再自由改。
 */
@Data
public class PersonaTemplateVO {
    private String name;
    private String tagline;
    private String avatarKey;
    private String prompt;
}
