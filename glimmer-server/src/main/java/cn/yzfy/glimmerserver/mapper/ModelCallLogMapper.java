package cn.yzfy.glimmerserver.mapper;

import cn.yzfy.glimmerserver.entity.ModelCallLog;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Mapper
public interface ModelCallLogMapper extends BaseMapper<ModelCallLog> {

    /** 账单页：v_cost_daily 按用户 + 日期区间聚合。 */
    @Select("SELECT day, provider, kind, calls, prompt_tokens, completion_tokens, cost_est "
            + "FROM v_cost_daily WHERE user_id = #{userId} "
            + "AND day >= #{from}::date AND day <= #{to}::date ORDER BY day DESC, cost_est DESC")
    List<Map<String, Object>> dailyCost(@Param("userId") Long userId,
                                        @Param("from") LocalDate from,
                                        @Param("to") LocalDate to);
}
