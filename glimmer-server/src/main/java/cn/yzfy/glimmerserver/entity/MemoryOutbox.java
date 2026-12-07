package cn.yzfy.glimmerserver.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 记忆提炼 outbox（事务性发件箱）：对话热路径只入队，提炼在后台调度执行。 */
@Data
@TableName("memory_outbox")
public class MemoryOutbox {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** PG jsonb 字面量 {"user_id":1,"conversation_id":2,"op":"extract"} */
    private String payload;

    private String status;
    private Integer retryCount;
    private OffsetDateTime nextRetryAt;
    private String lastError;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;
}
