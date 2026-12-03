package dev.flakelab.events;

import java.util.concurrent.CompletableFuture;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends events as plain JSON, with no Java type names in headers, so any consumer can read them.
 */
@Component
public class EventPublisher {

  private final KafkaTemplate<String, byte[]> kafka;
  private final JsonMapper json;

  public EventPublisher(KafkaTemplate<String, byte[]> kafka, JsonMapper json) {
    this.kafka = kafka;
    this.json = json;
  }

  public CompletableFuture<SendResult<String, byte[]>> publish(
      String topic, String key, Object event) {
    return kafka.send(topic, key, json.writeValueAsBytes(event));
  }
}
