package cn.yzfy.glimmerserver.service.impl;

import cn.yzfy.glimmerserver.common.exception.BizException;
import cn.yzfy.glimmerserver.common.exception.ErrorCode;
import cn.yzfy.glimmerserver.service.MailService;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class SmtpMailService implements MailService {

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String from;

    @Value("${spring.mail.nickname:微光}")
    private String nickname;

    @Override
    public void sendCode(String to, String code, String scene) {
        String subject = "【微光】" + ("register".equals(scene) ? "注册" : "重置密码") + "验证码";
        String text = "你好呀，你的验证码是 " + code + "，5 分钟内有效。\n"
                + "如果不是本人操作，请忽略这封邮件。\n—— " + nickname;
        try {
            MimeMessage msg = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(msg, false, "UTF-8");
            helper.setFrom(from, nickname);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(text);
            mailSender.send(msg);
            log.info("mail sent to {}", to);
        } catch (Exception e) {
            log.error("mail send failed", e);
            throw BizException.of(ErrorCode.SYSTEM_ERROR);
        }
    }
}
