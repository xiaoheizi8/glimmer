package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.service.MemoryRecallService;
import org.springframework.stereotype.Service;

import java.util.List;

/** M2 前恒空；接口占位保证 ChatService 的记忆注入链路先跑通。 */
@Service
public class NoopMemoryRecallService implements MemoryRecallService {

    @Override
    public List<String> recall(Long userId, String query, int topK) {
        return List.of();
    }
}
