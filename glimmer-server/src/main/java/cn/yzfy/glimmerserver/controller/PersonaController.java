package cn.yzfy.glimmerserver.controller;

import cn.yzfy.glimmerserver.common.api.R;
import cn.yzfy.glimmerserver.common.util.BeanCopyUtils;
import cn.yzfy.glimmerserver.service.PersonaService;
import cn.yzfy.glimmerserver.vo.PersonaVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 人格目录：客户端切换条数据源（登录后拉取，缓存 24h）。
 */
@RestController
@RequestMapping("/api/personas")
@RequiredArgsConstructor
public class PersonaController {

    private final PersonaService personaService;

    @GetMapping
    public R<List<PersonaVO>> list() {
        List<PersonaVO> vos = personaService.listOfficial().stream()
                .map(p -> BeanCopyUtils.copy(p, PersonaVO.class))
                .toList();
        return R.ok(vos);
    }
}
