package cn.yzfy.glimmerserver.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalTime;

@Data
public class SettingUpdateDTO {

    @Size(max = 32)
    private String personaCode;

    private Boolean careEnabled;

    /** "22:30" 形式 */
    private LocalTime quietStart;

    private LocalTime quietEnd;

    private Integer maxCarePerDay;
}
