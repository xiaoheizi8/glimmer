package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.entity.ModelCallLog;
import cn.yzfy.glimmerserver.mapper.ModelCallLogMapper;
import cn.yzfy.glimmerserver.service.ModelCallLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class ModelCallLogServiceImpl implements ModelCallLogService {

    private final ModelCallLogMapper mapper;

    @Override
    public void record(ModelCallLog entry) {
        try {
            mapper.insert(entry);
        } catch (Exception e) {
            // 账单埋点绝不反噬主链路
            log.warn("model_call_log insert failed: {}", e.toString());
        }
    }
}
