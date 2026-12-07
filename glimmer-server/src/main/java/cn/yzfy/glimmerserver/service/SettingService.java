package cn.yzfy.glimmerserver.service;

import cn.yzfy.glimmerserver.dto.SettingUpdateDTO;
import cn.yzfy.glimmerserver.vo.SettingVO;

/**
 * 用户设置：默认人格 + 主动关怀开关/静默时段/日限（PRD「打扰可控」）。
 */
public interface SettingService {

    SettingVO get(Long userId);

    SettingVO update(Long userId, SettingUpdateDTO dto);
}
