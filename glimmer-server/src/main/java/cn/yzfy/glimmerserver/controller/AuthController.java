package cn.yzfy.glimmerserver.controller;

import cn.yzfy.glimmerserver.common.api.R;
import cn.yzfy.glimmerserver.dto.LoginDTO;
import cn.yzfy.glimmerserver.dto.RefreshDTO;
import cn.yzfy.glimmerserver.dto.RegisterDTO;
import cn.yzfy.glimmerserver.dto.SendCodeDTO;
import cn.yzfy.glimmerserver.service.AuthService;
import cn.yzfy.glimmerserver.vo.TokenPairVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/code/send")
    public R<Void> sendCode(@RequestBody @Valid SendCodeDTO dto) {
        if ("reset".equals(dto.getScene())) {
            authService.sendResetCode(dto.getEmail());
        } else {
            authService.sendRegisterCode(dto.getEmail());
        }
        return R.ok();
    }

    @PostMapping("/register")
    public R<TokenPairVO> register(@RequestBody @Valid RegisterDTO dto) {
        return R.ok(authService.register(dto));
    }

    @PostMapping("/login")
    public R<TokenPairVO> login(@RequestBody @Valid LoginDTO dto) {
        return R.ok(authService.login(dto));
    }

    @PostMapping("/refresh")
    public R<TokenPairVO> refresh(@RequestBody @Valid RefreshDTO dto) {
        return R.ok(authService.refresh(dto));
    }
}
