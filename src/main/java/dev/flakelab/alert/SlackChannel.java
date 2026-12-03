package dev.flakelab.alert;

import java.net.URI;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Posts to a Slack incoming webhook. */
class SlackChannel implements AlertChannel {

  private final RestClient http;
  private final URI webhookUrl;
  private final AlertProperties properties;

  SlackChannel(RestClient http, URI webhookUrl, AlertProperties properties) {
    this.http = http;
    this.webhookUrl = webhookUrl;
    this.properties = properties;
  }

  @Override
  public void send(Alert alert) throws AlertNotSentException {
    AlertMessage message = AlertMessage.of(alert, properties.window());
    try {
      http.post()
          .uri(webhookUrl)
          .contentType(MediaType.APPLICATION_JSON)
          .body(Map.of("text", ":warning: " + message.body()))
          .retrieve()
          .toBodilessEntity();
    } catch (RestClientException e) {
      throw new AlertNotSentException("slack", e);
    }
  }
}
