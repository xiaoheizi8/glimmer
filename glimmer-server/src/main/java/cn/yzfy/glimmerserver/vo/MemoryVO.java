package cn.yzfy.glimmerserver.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 记忆条目（summary 已解密；解不出给 degraded 标记不报错）。 */
@Data
public class MemoryVO {
    private Long id;
    private String modality;
    private String summary;
    private java.util.List<String> keywords;
    private java.util.List<String> tags;
    private BigDecimal heat;
    private Boolean pinned;
    private OffsetDateTime occurredAt;
    private OffsetDateTime createdAt;
    /** 向量相似度（仅搜索结果携带） */
    private Double score;
    /** 密文不可解（密钥轮换遗留） */
    private boolean degraded;
}
