package dev.flakelab;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.test.context.ActiveProfiles;

/** Each Kubernetes Deployment runs the same image with one profile; check what each one runs. */
class RolesTest {

  @Nested
  @SpringBootTest
  @Import(TestInfrastructure.class)
  @ActiveProfiles("api")
  class Api {

    @Autowired ApplicationContext context;
    @Autowired KafkaListenerEndpointRegistry listeners;

    @Test
    void takesUploadsAndPublishesThemButAnalyzesNothing() {
      assertThat(context.containsBean("runRelay")).isTrue();
      assertThat(context.containsBean("alertSender")).isTrue();
      assertThat(listeners.getListenerContainer("analyzer").isRunning()).isFalse();
      assertThat(listeners.getListenerContainer("rerun-lab").isRunning()).isFalse();
    }
  }

  @Nested
  @SpringBootTest
  @Import(TestInfrastructure.class)
  @ActiveProfiles("analyzer")
  class Analyzer {

    @Autowired ApplicationContext context;
    @Autowired KafkaListenerEndpointRegistry listeners;

    @Test
    void onlyAnalyzesRuns() {
      assertThat(context.containsBean("runRelay")).isFalse();
      assertThat(context.containsBean("alertSender")).isFalse();
      assertThat(listeners.getListenerContainer("analyzer").isRunning()).isTrue();
      assertThat(listeners.getListenerContainer("rerun-lab").isRunning()).isFalse();
    }
  }

  @Nested
  @SpringBootTest
  @Import(TestInfrastructure.class)
  @ActiveProfiles("lab")
  class Lab {

    @Autowired ApplicationContext context;
    @Autowired KafkaListenerEndpointRegistry listeners;

    @Test
    void onlyInvestigatesSuspectsOneAtATime() {
      assertThat(context.containsBean("runRelay")).isFalse();
      assertThat(context.containsBean("alertSender")).isFalse();
      assertThat(listeners.getListenerContainer("analyzer").isRunning()).isFalse();
      assertThat(listeners.getListenerContainer("rerun-lab").isRunning()).isTrue();
      var lab =
          (ConcurrentMessageListenerContainer<?, ?>) listeners.getListenerContainer("rerun-lab");
      assertThat(lab.getConcurrency()).isEqualTo(1);
    }
  }
}
