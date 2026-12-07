package cn.yzfy.glimmerserver.service;

import cn.yzfy.glimmerserver.entity.Persona;

import java.util.List;

/**
 * 人设装配：prompt 来自 persona 表（密文），为空回落 classpath:persona/{code}.md（版本化基线）。
 */
public interface PersonaService {

    String getSystemPrompt(String code);

    String getDisplayName(String code);

    /** 上架人格列表（status=official，按 sort），供 /api/personas 与客户端切换条。 */
    List<Persona> listOfficial();
}
