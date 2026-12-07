package cn.yzfy.glimmerserver.mapper;

import cn.yzfy.glimmerserver.entity.MemoryItem;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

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
}
