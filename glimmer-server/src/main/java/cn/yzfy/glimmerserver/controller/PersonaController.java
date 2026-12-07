package cn.yzfy.glimmerserver.controller;

import cn.yzfy.glimmerserver.common.api.R;
import cn.yzfy.glimmerserver.common.util.BeanCopyUtils;
import cn.yzfy.glimmerserver.common.util.UserContext;
import cn.yzfy.glimmerserver.dto.PersonaSaveDTO;
import cn.yzfy.glimmerserver.entity.Persona;
import cn.yzfy.glimmerserver.service.PersonaService;
import cn.yzfy.glimmerserver.vo.PersonaTemplateVO;
import cn.yzfy.glimmerserver.vo.PersonaVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 人格目录：客户端切换条数据源（登录后拉取）+ 用户自定义人格 CRUD。
 */
@RestController
@RequestMapping("/api/personas")
@RequiredArgsConstructor
public class PersonaController {

    private final PersonaService personaService;

    /** 官方 + 我的自建（切换条） */
    @GetMapping
    public R<List<PersonaVO>> list() {
        return R.ok(personaService.listForUser(UserContext.get()).stream()
                .map(this::toVo).toList());
    }

    /** 创建模板库（新建人格页一键预填） */
    @GetMapping("/templates")
    public R<List<PersonaTemplateVO>> templates() {
        return R.ok(personaService.listTemplates());
    }

    /** 详情：本人 ugc 带设定文本（编辑回显）；official 仅公开字段 */
    @GetMapping("/{code}")
    public R<PersonaVO> detail(@PathVariable String code) {
        Long uid = UserContext.get();
        personaService.validateUsable(uid, code);
        Persona p = personaService.findByCode(code);
        PersonaVO vo = toVo(p);
        if ("ugc".equals(p.getStatus()) && uid.equals(p.getUserId())) {
            vo.setPrompt(personaService.getPromptPlain(code));
        }
        return R.ok(vo);
    }

    @PostMapping
    public R<PersonaVO> create(@Valid @RequestBody PersonaSaveDTO dto) {
        return R.ok(toVo(personaService.create(UserContext.get(), dto)));
    }

    @PutMapping("/{code}")
    public R<Void> update(@PathVariable String code, @Valid @RequestBody PersonaSaveDTO dto) {
        personaService.update(UserContext.get(), code, dto);
        return R.ok(null);
    }

    @DeleteMapping("/{code}")
    public R<Void> delete(@PathVariable String code) {
        personaService.delete(UserContext.get(), code);
        return R.ok(null);
    }

    private PersonaVO toVo(Persona p) {
        PersonaVO vo = BeanCopyUtils.copy(p, PersonaVO.class);
        vo.setCustom("ugc".equals(p.getStatus()));
        return vo;
    }
}
