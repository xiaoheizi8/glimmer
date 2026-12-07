package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.config.GlimmerProperties;
import cn.yzfy.glimmerserver.dto.SettingUpdateDTO;
import cn.yzfy.glimmerserver.entity.AppUser;
import cn.yzfy.glimmerserver.entity.UserSetting;
import cn.yzfy.glimmerserver.mapper.AppUserMapper;
import cn.yzfy.glimmerserver.mapper.UserSettingMapper;
import cn.yzfy.glimmerserver.service.PersonaService;
import cn.yzfy.glimmerserver.service.SettingService;
import cn.yzfy.glimmerserver.vo.SettingVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SettingServiceImpl implements SettingService {

    private final UserSettingMapper settingMapper;
    private final AppUserMapper userMapper;
    private final PersonaService personaService;
    private final GlimmerProperties props;

    @Override
    public SettingVO get(Long userId) {
        return toVo(ensure(userId));
    }

    @Override
    public SettingVO update(Long userId, SettingUpdateDTO dto) {
        UserSetting s = ensure(userId);
        UserSetting upd = new UserSetting();
        upd.setUserId(userId);
        if (dto.getPersonaCode() != null && !dto.getPersonaCode().isBlank()) {
            personaService.validateUsable(userId, dto.getPersonaCode());   // 默认人格可为自建，但须可用
            upd.setPersonaCode(dto.getPersonaCode());
            // 同步默认人格到 app_user：聊天页 /me 与语音缺省都读这里
            AppUser u = new AppUser();
            u.setId(userId);
            u.setPersonaCode(dto.getPersonaCode());
            userMapper.updateById(u);
        }
        if (dto.getCareEnabled() != null) {
            upd.setCareEnabled(dto.getCareEnabled());
        }
        if (dto.getQuietStart() != null) {
            upd.setQuietStart(dto.getQuietStart());
        }
        if (dto.getQuietEnd() != null) {
            upd.setQuietEnd(dto.getQuietEnd());
        }
        if (dto.getMaxCarePerDay() != null) {
            upd.setMaxCarePerDay(Math.max(0, Math.min(dto.getMaxCarePerDay(), 10)));
        }
        settingMapper.updateById(upd);
        return toVo(settingMapper.selectById(userId));
    }

    private UserSetting ensure(Long userId) {
        UserSetting s = settingMapper.selectById(userId);
        if (s == null) {
            s = new UserSetting();
            s.setUserId(userId);
            s.setPersonaCode(props.getPersona().getDefaultId());
            s.setCareEnabled(true);
            s.setMaxCarePerDay(props.getCare().getMaxPerDay());
            s.setConsecutiveIgnored(0);
            settingMapper.insert(s);
        }
        return s;
    }

    private SettingVO toVo(UserSetting s) {
        SettingVO vo = new SettingVO();
        vo.setPersonaCode(s.getPersonaCode());
        vo.setCareEnabled(s.getCareEnabled());
        vo.setQuietStart(s.getQuietStart());
        vo.setQuietEnd(s.getQuietEnd());
        vo.setMaxCarePerDay(s.getMaxCarePerDay());
        return vo;
    }
}
