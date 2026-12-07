package cn.yzfy.glimmerserver.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 长期记忆条目（情节记忆）。summary_enc 密文；keywords/tags 明文数组供搜索过滤。
 * embedding / keywords / tags 是 PG 专有类型（vector/text[]），依赖 JDBC stringtype=unspecified
 * 以文本字面量直写（"[1,2]"、"{a,b}"），因此这三个字段在 Java 侧统一为 String。
 */
@Data
@TableName("memory_item")
public class MemoryItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;
    private String modality;

    private byte[] summaryEnc;

    /** @deprecated 明文实体词已废弃；保留列仅为兼容旧行，新行写 keywordsEnc */
    @Deprecated
    private String keywords;

    /** 关键词密文（AES-GCM kid||iv||ct）；数组字面量整串加密 */
    private byte[] keywordsEnc;

    /** PG text[] 字面量（固定枚举标签，无个人信息，保持明文供过滤） */
    private String tags;

    /** 明文摘要 sha256（hex），写入去重 */
    private String contentHash;

    private Long sourceMessageId;

    /** PG vector 文本形式，如 "[0.1,0.2,...]" */
    private String embedding;

    private BigDecimal heat;
    private Boolean pinned;
    /** 最近一次被召回命中（衰减豁免依据；searchTop 不 SELECT 它，touchUsed 按需更新） */
    private OffsetDateTime lastUsedAt;
    private OffsetDateTime occurredAt;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;

    /** 仅检索查询回填：1 - cosine 距离 */
    @TableField(exist = false)
    private Double score;
}
