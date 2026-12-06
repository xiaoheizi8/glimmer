package cn.yzfy.glimmerserver.service;

import cn.yzfy.glimmerserver.entity.ModelCallLog;

/**
 * 模型调用账单埋点（每次 LLM 调用一行，PRD 账单页与 SLA 数据源）。
 */
public interface ModelCallLogService {

    void record(ModelCallLog entry);
}
