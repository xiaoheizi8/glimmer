package cn.yzfy.glimmerserver.controller;

import cn.yzfy.glimmerserver.common.api.R;
import cn.yzfy.glimmerserver.common.util.UserContext;
import cn.yzfy.glimmerserver.service.AuthService;
import cn.yzfy.glimmerserver.vo.UserVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
public class UserController {

    private final AuthService authService;

    @GetMapping("/me")
    public R<UserVO> me() {
        return R.ok(authService.me(UserContext.get()));
    }
}
