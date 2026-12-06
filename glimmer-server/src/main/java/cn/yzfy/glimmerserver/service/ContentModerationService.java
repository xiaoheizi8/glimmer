package cn.yzfy.glimmerserver.service;

/**
 * 内容安全挂点（选型 §3.5 红线）。M2 接阿里绿网/豆包审核，当前 noop 全放行。
 */
public interface ContentModerationService {

    boolean passInput(String text);

    void checkOutput(String text);
}
