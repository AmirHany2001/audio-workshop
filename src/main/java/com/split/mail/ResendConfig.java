package com.split.mail;

import com.split.config.AppProperties;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Builds the Resend adapter with short timeouts, so a slow provider cannot hold a sending thread for long. */
@Configuration
@ConditionalOnProperty(prefix = "app.mail", name = "provider", havingValue = "resend")
class ResendConfig {

    @Bean
    MailSender resendMailSender(AppProperties properties) {
        AppProperties.Mail mail = properties.mail();
        JdkClientHttpRequestFactory factory =
                new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(10));
        RestClient client = RestClient.builder().baseUrl(mail.resendBaseUrl()).requestFactory(factory).build();
        return new ResendMailSender(client, mail.resendApiKey(), mail.from());
    }
}
