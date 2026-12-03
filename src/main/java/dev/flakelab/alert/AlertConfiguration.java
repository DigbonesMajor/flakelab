package dev.flakelab.alert;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
class AlertConfiguration {

  // the sender holds row locks while it posts, so a slow webhook mustn't hang it for long
  private static final Duration SLACK_TIMEOUT = Duration.ofSeconds(5);

  @Bean
  @ConditionalOnProperty("flakelab.alerts.slack.webhook-url")
  SlackChannel slackChannel(AlertProperties properties) {
    var requestFactory =
        new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(SLACK_TIMEOUT).build());
    requestFactory.setReadTimeout(SLACK_TIMEOUT);
    return new SlackChannel(
        RestClient.builder().requestFactory(requestFactory).build(),
        properties.slack().webhookUrl(),
        properties);
  }

  @Bean
  @ConditionalOnProperty("flakelab.alerts.email.to")
  EmailChannel emailChannel(JavaMailSender mail, AlertProperties properties) {
    return new EmailChannel(mail, properties);
  }
}
