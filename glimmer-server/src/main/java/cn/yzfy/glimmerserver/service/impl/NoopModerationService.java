package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.service.ContentModerationService;
import org.springframework.stereotype.Service;

/** M2 前全放行。接入后输入拦截、输出违规替换为兜底话术。 */
@Service
public class NoopModerationService implements ContentModerationService {

    @Override
    public boolean passInput(String text) {
        return true;
    }

    @Override
    public void checkOutput(String text) {
        // noop until M2
    }
}
