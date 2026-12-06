package cn.yzfy.glimmerserver.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.Map;

@Data
@TableName(value = "user_setting", autoResultMap = true)
public class UserSetting {

    @TableId(type = IdType.INPUT)
    private Long userId;

    private String personaCode;
    private String pushToken;
    private String pushChannel;
    private Boolean careEnabled;
    private LocalTime quietStart;
    private LocalTime quietEnd;
    private Integer maxCarePerDay;

    /** 关怀退避计数（连续未回复） */
    private Integer consecutiveIgnored;
    private OffsetDateTime careCooldownUntil;

    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> prefs;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;
}
