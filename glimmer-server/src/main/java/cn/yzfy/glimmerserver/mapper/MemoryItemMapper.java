package cn.yzfy.glimmerserver.mapper;

import cn.yzfy.glimmerserver.entity.MemoryItem;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface MemoryItemMapper extends BaseMapper<MemoryItem> {

    /** 去重键探测（content_hash 无唯一索引，读后跳过即可，并发窗口极小）。 */
    @Select("SELECT count(id) FROM memory_item WHERE user_id = #{userId} AND content_hash = #{hash}")
    long countByHash(@Param("userId") Long userId, @Param("hash") String hash);

    /** 向量召回：余弦距离升序，score = 1 - 距离；只取未过冷条目。 */
    @Select("SELECT id, user_id, summary_enc, heat, "
            + "1 - (embedding <=> #{vec}::text::vector) AS score "
            + "FROM memory_item "
            + "WHERE user_id = #{userId} AND embedding IS NOT NULL AND heat >= #{minHeat} "
            + "ORDER BY embedding <=> #{vec}::text::vector "
            + "LIMIT #{topK}")
    List<MemoryItem> searchTop(@Param("userId") Long userId, @Param("vec") String vec,
                               @Param("topK") int topK, @Param("minHeat") double minHeat);

    /** 管理页搜索：同 searchTop 但携带展示列（不筛热度，用户自己的记忆全可见）。 */
    @Select("SELECT id, user_id, modality, summary_enc, keywords_enc, tags, heat, pinned, "
            + "occurred_at, created_at, "
            + "1 - (embedding <=> #{vec}::text::vector) AS score "
            + "FROM memory_item "
            + "WHERE user_id = #{userId} AND embedding IS NOT NULL "
            + "ORDER BY embedding <=> #{vec}::text::vector "
            + "LIMIT #{topK}")
    List<MemoryItem> searchForManage(@Param("userId") Long userId, @Param("vec") String vec,
                                     @Param("topK") int topK);

    /** 每日热度衰减（时间遗忘曲线；pinned 与地板值 0.01 以下不动，24h 内被召回过的豁免一轮）。 */
    @Update("UPDATE memory_item SET heat = GREATEST(0.01, heat * #{factor}) "
            + "WHERE pinned = false AND heat > 0.0101 "
            + "AND (last_used_at IS NULL OR last_used_at < now() - interval '24 hours')")
    int decayAll(@Param("factor") double factor);

    /** 召回命中即"使用"：刷新 last_used_at（衰减豁免 + 未来 recency 加权的依据）。 */
    @Update("<script>UPDATE memory_item SET last_used_at = now() WHERE id IN "
            + "<foreach item='i' collection='ids' open='(' separator=',' close=')'>#{i}</foreach></script>")
    int touchUsed(@Param("ids") List<Long> ids);
}
