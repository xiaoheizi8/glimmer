package cn.yzfy.glimmerserver.service;

/**
 * 邮件出口（SMTP 163，配置见 spring.mail）。业务只依赖本接口。
 */
public interface MailService {

    void sendCode(String to, String code, String scene);
}
