package cn.yzfy.glimmerserver.service;

import cn.yzfy.glimmerserver.dto.LoginDTO;
import cn.yzfy.glimmerserver.dto.RefreshDTO;
import cn.yzfy.glimmerserver.dto.RegisterDTO;
import cn.yzfy.glimmerserver.vo.TokenPairVO;
import cn.yzfy.glimmerserver.vo.UserVO;

/**
 * 邮箱注册登录（本 turn 需求变更：设备直登 → 邮箱验证码注册 + 密码登录）。
 */
public interface AuthService {

    void sendRegisterCode(String email);

    void sendResetCode(String email);

    /** 验证码重置密码；成功后旧 token 全部失效（端侧需重新登录）。 */
    void resetPassword(cn.yzfy.glimmerserver.dto.ResetPasswordDTO dto);

    /** 登出：吊销当前 access + refresh（无 Redis 模式为端侧清 token 的语义端点）。 */
    void logout(String accessToken, String refreshToken);

    TokenPairVO register(RegisterDTO dto);

    TokenPairVO login(LoginDTO dto);

    TokenPairVO refresh(RefreshDTO dto);

    UserVO me(Long userId);
}
