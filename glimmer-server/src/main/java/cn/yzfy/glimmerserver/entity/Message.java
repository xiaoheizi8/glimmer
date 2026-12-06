package cn.yzfy.glimmerserver.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 消息：正文密文存储（AES-256-GCM），明文元数据（token/尺寸/时长）走 JSONB——账单与排障零解密。
 */
@Data
@TableName(value = "message", autoResultMap = true)
public class Message {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long conversationId;

    /** user / assistant / system */
    private String role;

    /** text / image / voice / care */
    private String kind;

    private byte[] contentEnc;

    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> contentMeta;

    /** 弱网重传幂等键 */
    private String clientMsgId;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;
}
