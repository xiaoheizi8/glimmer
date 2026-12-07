package cn.yzfy.glimmerserver.mapper;

import cn.yzfy.glimmerserver.entity.MemoryOutbox;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface MemoryOutboxMapper extends BaseMapper<MemoryOutbox> {

    /** 同会话只允许排队一条待提炼任务（防刷对话重复入队）。 */
    @Select("SELECT count(id) FROM memory_outbox "
            + "WHERE status = 'pending' AND payload->>'conversation_id' = #{convId}")
    long countPendingForConv(@Param("convId") String convId);

    /** 取到即置 processing，防多副本重入（当前单实例，语义先做对）。 */
    @Select("SELECT * FROM memory_outbox "
            + "WHERE status = 'pending' AND next_retry_at <= now() "
            + "ORDER BY id LIMIT #{limit} FOR UPDATE SKIP LOCKED")
    List<MemoryOutbox> fetchPending(@Param("limit") int limit);

    @Update("UPDATE memory_outbox SET status = 'done', updated_at = now() WHERE id = #{id}")
    int markDone(@Param("id") Long id);

    @Update("UPDATE memory_outbox SET status = CASE WHEN retry_count + 1 >= #{maxRetry} "
            + "THEN 'failed' ELSE 'pending' END, retry_count = retry_count + 1, "
            + "next_retry_at = now() + make_interval(mins => #{backoffMinutes}), "
            + "last_error = #{error}, updated_at = now() WHERE id = #{id}")
    int markRetry(@Param("id") Long id, @Param("maxRetry") int maxRetry,
                  @Param("backoffMinutes") int backoffMinutes, @Param("error") String error);
}
