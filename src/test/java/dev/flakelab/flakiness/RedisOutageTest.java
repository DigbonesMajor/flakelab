package dev.flakelab.flakiness;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.flakelab.CiUploads;
import dev.flakelab.TestInfrastructure;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;

@SpringBootTest(properties = "flakelab.lab.enabled=false")
@AutoConfigureMockMvc
@Import(TestInfrastructure.class)
@DirtiesContext
class RedisOutageTest {

  @Autowired MockMvc mvc;
  @Autowired KnownFlakes knownFlakes;

  @Autowired
  @Qualifier("redis")
  GenericContainer<?> redis;

  @Test
  void lookupFallsBackToPostgresWhenRedisIsDown() throws Exception {
    new CiUploads(mvc, "acme/outage").flakyOn("9f2c1e7", "chargesCardOnce");
    await().atMost(Duration.ofSeconds(30)).until(() -> lookup("chargesCardOnce").known());

    redis.stop();

    long start = System.nanoTime();
    assertThat(lookup("chargesCardOnce").known()).isTrue();
    assertThat(lookup("loadsCart").known()).isFalse();
    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));
  }

  private KnownFlake lookup(String testName) {
    return knownFlakes.lookup("acme/outage", CiUploads.CLASS_NAME, testName);
  }
}
