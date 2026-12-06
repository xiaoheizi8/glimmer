package cn.yzfy.glimmerserver.service;

/**
 * 人设装配：prompt 来自 persona 表（密文），为空回落 classpath:persona/{code}.md（版本化基线）。
 */
public interface PersonaService {

    String getSystemPrompt(String code);

    String getDisplayName(String code);
}
