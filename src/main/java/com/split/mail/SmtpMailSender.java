package com.split.mail;

import com.split.config.AppProperties;
import jakarta.mail.internet.MimeMessage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/** Development adapter: plain SMTP to Mailpit (docker-compose). Not for production, where hosts block SMTP. */
@Component
@ConditionalOnProperty(prefix = "app.mail", name = "provider", havingValue = "smtp")
class SmtpMailSender implements MailSender {

    private final JavaMailSender mailSender;
    private final String from;

    SmtpMailSender(JavaMailSender mailSender, AppProperties properties) {
        this.mailSender = mailSender;
        this.from = properties.mail().from();
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public void send(MailMessage message) {
        try {
            MimeMessage mime = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mime, false, "UTF-8");
            helper.setFrom(from);
            helper.setTo(message.to());
            helper.setSubject(message.subject());
            helper.setText(message.text(), false);
            mailSender.send(mime);
        } catch (MailException | jakarta.mail.MessagingException e) {
            throw new MailSendException("SMTP send failed: " + e.getClass().getSimpleName(), true, e);
        }
    }
}
