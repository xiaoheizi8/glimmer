package cn.yzfy.glimmerserver.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Data
@TableName(value = "persona", autoResultMap = true)
public class Persona {

    @TableId(type = IdType.INPUT)
    private String code;

    private String name;
    private String tagline;
    private String avatarKey;

    /** 人设 system prompt（AES-GCM 密文；为空则回落 classpath:persona/{code}.md） */
    private byte[] promptEnc;

    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> voice;

    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<String> welcome;

    private String status;
    private Boolean isDefault;
    private Integer sort;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;
}
