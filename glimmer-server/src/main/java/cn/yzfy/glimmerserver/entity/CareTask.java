package cn.yzfy.glimmerserver.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 主动关怀任务：打分、去重、观测（为什么发/为什么没发）都落这张表。 */
@Data
@TableName("care_task")
public class CareTask {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;
    private String kind;

    /** PG jsonb 字面量，如 {"conversation_id":12} */
    private String triggerRef;

    private BigDecimal score;
    private OffsetDateTime dueAt;
    private String status;

    /** sent / quiet_hours / suppressed / critic_blocked / failed */
    private String result;

    private OffsetDateTime firedAt;
    private String lastError;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;
}
