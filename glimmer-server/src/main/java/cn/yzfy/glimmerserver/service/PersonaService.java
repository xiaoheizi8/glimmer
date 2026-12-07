package cn.yzfy.glimmerserver.service;

import cn.yzfy.glimmerserver.dto.PersonaSaveDTO;
import cn.yzfy.glimmerserver.entity.Persona;
import cn.yzfy.glimmerserver.vo.PersonaTemplateVO;

import java.util.List;

/**
 * 人设装配：prompt 来自 persona 表（密文），为空回落 classpath:persona/{code}.md（版本化基线）。
 * 自定义人格（status=ugc）归属用户，prompt 同样密文落库。
 */
public interface PersonaService {

    String getSystemPrompt(String code);

    String getDisplayName(String code);

    /** 上架人格列表（status=official，按 sort），供 /api/personas 与客户端切换条。 */
    List<Persona> listOfficial();

    /** 官方 + 该用户自建（切换条数据源）。 */
    List<Persona> listForUser(Long userId);

    /** 创建模板库（resources/persona/templates.json）。 */
    List<PersonaTemplateVO> listTemplates();

    /** 新建自定义人格（文本过审），返回实体。 */
    Persona create(Long userId, PersonaSaveDTO dto);

    /** 编辑（仅本人 ugc 可改）。 */
    void update(Long userId, String code, PersonaSaveDTO dto);

    /** 删除（仅本人 ugc；旧会话 prompt 回落默认助手）。 */
    void delete(Long userId, String code);

    /** 会话/设置引用校验：official 或本人 ugc，否则拒绝。 */
    void validateUsable(Long userId, String code);

    /** 编辑回显：仅本人 ugc 返回实体（他人/official 拒绝——设定是平台 IP）。 */
    Persona getOwnedForEdit(Long userId, String code);

    /** 按 code 查（不存在返回 null）。 */
    Persona findByCode(String code);

    /** 设定明文（ugc 解密；official 返回 bundled md；无内容 null）。 */
    String getPromptPlain(String code);
}
