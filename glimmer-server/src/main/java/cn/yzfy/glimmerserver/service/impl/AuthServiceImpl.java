package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.common.exception.ErrorCode;
import cn.yzfy.glimmerserver.common.util.BeanCopyUtils;
import cn.yzfy.glimmerserver.dto.LoginDTO;
import cn.yzfy.glimmerserver.dto.RefreshDTO;
import cn.yzfy.glimmerserver.dto.RegisterDTO;
import cn.yzfy.glimmerserver.entity.AppUser;
import cn.yzfy.glimmerserver.entity.UserSetting;
import cn.yzfy.glimmerserver.mapper.AppUserMapper;
import cn.yzfy.glimmerserver.mapper.UserSettingMapper;
import cn.yzfy.glimmerserver.service.AuthService;
import cn.yzfy.glimmerserver.service.TokenService;
import cn.yzfy.glimmerserver.service.VerificationCodeService;
import cn.yzfy.glimmerserver.vo.TokenPairVO;
import cn.yzfy.glimmerserver.vo.UserVO;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.HashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();

    private final AppUserMapper userMapper;
    private final UserSettingMapper settingMapper;
    private final VerificationCodeService codeService;
    private final TokenService tokenService;
    private final cn.yzfy.glimmerserver.config.GlimmerProperties props;

    @Override
    public void sendRegisterCode(String email) {
        if (findByEmail(email) != null) {
            throw BizException.of(ErrorCode.EMAIL_EXISTS);
        }
        codeService.send(email, "register");
    }

    @Override
    public void sendResetCode(String email) {
        if (findByEmail(email) == null) {
            throw new BizException(ErrorCode.LOGIN_FAILED, "该邮箱未注册");
        }
        codeService.send(email, "reset");
    }

    @Override
    public void resetPassword(cn.yzfy.glimmerserver.dto.ResetPasswordDTO dto) {
        if (!codeService.verify(dto.getEmail(), "reset", dto.getCode())) {
            throw BizException.of(ErrorCode.CODE_INVALID);
        }
        AppUser u = findByEmail(dto.getEmail());
        if (u == null) {
            throw new BizException(ErrorCode.LOGIN_FAILED, "该邮箱未注册");
        }
        AppUser upd = new AppUser();
        upd.setId(u.getId());
        upd.setPasswordHash(ENCODER.encode(dto.getNewPassword()));
        userMapper.updateById(upd);
        // 重置密码后旧 token 全部作废（按 uid 吊销到自然过期）
        tokenService.revokeAllForUser(u.getId());
        log.info("password reset uid={}", u.getId());
    }

    @Override
    public void logout(String accessToken, String refreshToken) {
        if (accessToken != null && accessToken.startsWith("Bearer ")) {
            accessToken = accessToken.substring(7);
        }
        if (accessToken != null && !accessToken.isBlank()) {
            tokenService.revoke(accessToken);
        }
        if (refreshToken != null && !refreshToken.isBlank()) {
            tokenService.revoke(refreshToken);
        }
    }

    @Override
    @Transactional
    public TokenPairVO register(RegisterDTO dto) {
        if (!codeService.verify(dto.getEmail(), "register", dto.getCode())) {
            throw BizException.of(ErrorCode.CODE_INVALID);
        }
        AppUser u = new AppUser();
        u.setEmail(dto.getEmail().toLowerCase());
        u.setPasswordHash(ENCODER.encode(dto.getPassword()));
        u.setNickname(dto.getNickname() == null || dto.getNickname().isBlank()
                ? "旅人" + Math.abs(u.getEmail().hashCode() % 1000) : dto.getNickname());
        u.setStatus(0);
        u.setLastActiveAt(OffsetDateTime.now());
        try {
            userMapper.insert(u);
        } catch (DuplicateKeyException e) {
            throw BizException.of(ErrorCode.EMAIL_EXISTS);
        }
        UserSetting s = new UserSetting();
        s.setUserId(u.getId());
        s.setPersonaCode(props.getPersona().getDefaultId());
        s.setCareEnabled(true);
        s.setMaxCarePerDay(props.getCare().getMaxPerDay());
        s.setConsecutiveIgnored(0);
        s.setPrefs(new HashMap<>());
        settingMapper.insert(s);
        return tokens(u);
    }

    @Override
    public TokenPairVO login(LoginDTO dto) {
        AppUser u = findByEmail(dto.getEmail());
        if (u == null || u.getPasswordHash() == null || !ENCODER.matches(dto.getPassword(), u.getPasswordHash())) {
            throw BizException.of(ErrorCode.LOGIN_FAILED);
        }
        if (u.getStatus() != null && u.getStatus() == 1) {
            throw BizException.of(ErrorCode.USER_DISABLED);
        }
        AppUser touch = new AppUser();
        touch.setId(u.getId());
        touch.setLastActiveAt(OffsetDateTime.now());
        userMapper.updateById(touch);
        return tokens(u);
    }

    @Override
    public TokenPairVO refresh(RefreshDTO dto) {
        Long uid = tokenService.parseRefreshToken(dto.getRefreshToken());
        AppUser u = userMapper.selectById(uid);
        if (u == null || (u.getStatus() != null && u.getStatus() == 1)) {
            throw BizException.of(ErrorCode.TOKEN_INVALID);
        }
        return tokens(u);
    }

    @Override
    public UserVO me(Long userId) {
        AppUser u = userMapper.selectById(userId);
        if (u == null) {
            throw BizException.of(ErrorCode.UNAUTHORIZED);
        }
        UserSetting s = settingMapper.selectById(userId);
        UserVO vo = BeanCopyUtils.copy(u, UserVO.class);
        vo.setPersonaCode(s == null ? props.getPersona().getDefaultId() : s.getPersonaCode());
        return vo;
    }

    private AppUser findByEmail(String email) {
        return userMapper.selectOne(Wrappers.<AppUser>lambdaQuery()
                .eq(AppUser::getEmail, email.toLowerCase()).last("limit 1"));
    }

    private TokenPairVO tokens(AppUser u) {
        TokenPairVO vo = new TokenPairVO();
        vo.setAccessToken(tokenService.issueAccessToken(u.getId()));
        vo.setRefreshToken(tokenService.issueRefreshToken(u.getId()));
        vo.setTokenType("Bearer");
        vo.setExpiresIn(props.getAuth().getAccessTtlMinutes() * 60);
        vo.setUser(BeanCopyUtils.copy(u, UserVO.class));
        vo.getUser().setPersonaCode(props.getPersona().getDefaultId());
        return vo;
    }
}
