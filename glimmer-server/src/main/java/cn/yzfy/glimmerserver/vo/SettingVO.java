package cn.yzfy.glimmerserver.vo;

import lombok.Data;

import java.time.LocalTime;

/** 用户设置（关怀偏好/默认人格）。 */
@Data
public class SettingVO {
    private String personaCode;
    private Boolean careEnabled;
    private LocalTime quietStart;
    private LocalTime quietEnd;
    private Integer maxCarePerDay;
}
