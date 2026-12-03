package dev.flakelab.events;

import dev.flakelab.detect.SuspectFound;
import dev.flakelab.ingest.RunReceived;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.converter.ByteArrayJacksonJsonMessageConverter;
import org.springframework.kafka.support.converter.RecordMessageConverter;
import org.springframework.util.backoff.ExponentialBackOff;

@Configuration(proxyBeanMethods = false)
class KafkaConfiguration {

  private static final String DEAD_LETTER_SUFFIX = ".dlt";

  /** Listeners take the event record they want, converted from the JSON bytes on the topic. */
  @Bean
  RecordMessageConverter eventConverter() {
    return new ByteArrayJacksonJsonMessageConverter();
  }

  /**
   * Retries a failed event a few times, since most failures are a database or a git server that is
   * briefly away, then parks it on the topic's dead letter topic so it doesn't block the partition.
   * An event that can't be converted, or a test name the lab can't run, goes there straight away.
   */
  @Bean
  DefaultErrorHandler errorHandler(KafkaTemplate<String, byte[]> kafka) {
    var deadLetters =
        new DeadLetterPublishingRecoverer(
            kafka, (record, e) -> new TopicPartition(record.topic() + DEAD_LETTER_SUFFIX, -1));
    var backOff = new ExponentialBackOff(1_000, 4);
    backOff.setMaxAttempts(3);
    var handler = new DefaultErrorHandler(deadLetters, backOff);
    handler.addNotRetryableExceptions(IllegalArgumentException.class);
    return handler;
  }

  @Bean
  NewTopic runsTopic(@Value("${flakelab.kafka.partitions}") int partitions) {
    return TopicBuilder.name(RunReceived.TOPIC).partitions(partitions).build();
  }

  @Bean
  NewTopic suspectsTopic(@Value("${flakelab.kafka.partitions}") int partitions) {
    return TopicBuilder.name(SuspectFound.TOPIC).partitions(partitions).build();
  }

  @Bean
  NewTopic runsDeadLetterTopic() {
    return TopicBuilder.name(RunReceived.TOPIC + DEAD_LETTER_SUFFIX).partitions(1).build();
  }

  @Bean
  NewTopic suspectsDeadLetterTopic() {
    return TopicBuilder.name(SuspectFound.TOPIC + DEAD_LETTER_SUFFIX).partitions(1).build();
  }
}
