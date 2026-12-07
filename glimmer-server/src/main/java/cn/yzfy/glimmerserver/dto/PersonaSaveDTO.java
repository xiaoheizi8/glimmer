package cn.yzfy.glimmerserver.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 自定义人格创建/编辑（POST/PUT /api/personas）。
 */
@Data
public class PersonaSaveDTO {

    @NotBlank @Size(max = 16)
    private String name;

    /** 一句话介绍（切换条副标） */
    @Size(max = 40)
    private String tagline;

    /** 人设设定文本（作为 system prompt 核心，加密落库） */
    @NotBlank @Size(min = 10, max = 2000)
    private String prompt;

    /** 头像 emoji（如 🌙），端侧渲染 */
    @Size(max = 8)
    private String avatarKey;
}
