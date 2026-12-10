package com.split.support;

import com.split.mail.MailSender;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Replaces the real mail adapter in tests (the default "none" adapter would leave mails in the outbox). */
@TestConfiguration(proxyBeanMethods = false)
public class RecordingMailConfig {

    @Bean
    @Primary
    RecordingMailSender recordingMailSender() {
        return new RecordingMailSender();
    }
}
