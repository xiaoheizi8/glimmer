package cn.yzfy.glimmerserver.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Data
@TableName("model_call_log")
public class ModelCallLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;
    private Long conversationId;
    private Long messageId;

    /** qwen / doubao */
    private String provider;
    private String model;

    /** chat / embedding / tts / moderation */
    private String kind;

    private Integer promptTokens;
    private Integer completionTokens;
    private Integer ttsChars;
    private BigDecimal costEst;

    /** 流式首包延迟 */
    private Integer firstTokenMs;
    private Integer totalMs;

    /** chitchat / reasoning / vision / fallback */
    private String routeReason;
    private Boolean fallback;
    private Boolean success;
    private String errorCode;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;
}
