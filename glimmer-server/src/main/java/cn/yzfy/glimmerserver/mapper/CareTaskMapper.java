package cn.yzfy.glimmerserver.mapper;

import cn.yzfy.glimmerserver.entity.CareTask;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface CareTaskMapper extends BaseMapper<CareTask> {

    /** 当日已发数（限流；被 critic 拦掉的不占额度）。 */
    @Select("SELECT count(id) FROM care_task "
            + "WHERE user_id = #{userId} AND status = 'fired' AND result = 'sent' AND fired_at >= current_date")
    long countFiredToday(@Param("userId") Long userId);

    /** 最近一次【真的发出去的】关怀是否被忽略（发了之后用户没回）；critic_blocked 不算发过。 */
    @Select("SELECT m.id IS NULL AS ignored FROM care_task t "
            + "JOIN conversation c ON c.id = (t.trigger_ref->>'conversation_id')::bigint "
            + "LEFT JOIN message m ON m.conversation_id = c.id AND m.role = 'user' "
            + "AND m.id > (t.trigger_ref->>'after_message_id')::bigint "
            + "WHERE t.user_id = #{userId} AND t.status = 'fired' AND t.result = 'sent' "
            + "ORDER BY t.fired_at DESC LIMIT 1")
    Boolean lastCareIgnored(@Param("userId") Long userId);

    /** 候选：活跃期内、静默超阈值、每用户取最近一条 chat 会话。 */
    @Select("SELECT DISTINCT ON (c.user_id) c.user_id, c.id AS conversation_id, c.persona_code, "
            + "c.last_message_at, "
            + "(SELECT max(id) FROM message m WHERE m.conversation_id = c.id) AS last_message_id "
            + "FROM conversation c "
            + "WHERE c.channel = 'chat' "
            + "AND c.last_message_at < now() - make_interval(hours => #{idleHours}) "
            + "AND c.last_message_at > now() - make_interval(days => #{activeDays}) "
            + "ORDER BY c.user_id, c.last_message_at DESC "
            + "LIMIT #{limit}")
    List<Map<String, Object>> selectIdleCandidates(@Param("idleHours") int idleHours,
                                                   @Param("activeDays") int activeDays,
                                                   @Param("limit") int limit);
}
