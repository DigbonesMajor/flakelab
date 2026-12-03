package dev.flakelab.alert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.sun.net.httpserver.HttpServer;
import dev.flakelab.CiUploads;
import dev.flakelab.TestInfrastructure;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** From uploads to a message on a stand-in for a Slack incoming webhook. */
@SpringBootTest(
    properties = {
      "flakelab.lab.enabled=false",
      "flakelab.alerts.flaky-commits=3",
      "flakelab.alerts.send-interval=200ms",
      "flakelab.alerts.retry-delay=100ms"
    })
@AutoConfigureMockMvc
@Import(TestInfrastructure.class)
class FlakeAlertTest {

  private static final Duration DELIVERY = Duration.ofSeconds(30);

  static HttpServer slack;
  static final List<String> posted = new CopyOnWriteArrayList<>();
  static final AtomicInteger failuresLeft = new AtomicInteger();

  @Autowired MockMvc mvc;
  @Autowired JdbcClient jdbc;

  @BeforeAll
  static void startSlack() throws IOException {
    slack = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    slack.createContext(
        "/hook",
        exchange -> {
          String body =
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
          int status = failuresLeft.getAndUpdate(left -> Math.max(0, left - 1)) > 0 ? 500 : 200;
          if (status == 200) {
            posted.add(body);
          }
          exchange.sendResponseHeaders(status, -1);
          exchange.close();
        });
    slack.start();
  }

  @AfterAll
  static void stopSlack() {
    slack.stop(0);
  }

  @DynamicPropertySource
  static void slackWebhook(DynamicPropertyRegistry properties) {
    properties.add(
        "flakelab.alerts.slack.webhook-url",
        () -> "http://localhost:" + slack.getAddress().getPort() + "/hook");
  }

  @Test
  void thirdFlakyCommitRaisesOneAlert() throws Exception {
    CiUploads ci = new CiUploads(mvc, "acme/alerts");
    ci.flakyOn("c1", "chargesCardOnce");
    ci.flakyOn("c2", "chargesCardOnce");
    awaitSuspects("acme/alerts", 2);
    assertThat(alertsFor("acme/alerts")).isZero();

    ci.flakyOn("c3", "chargesCardOnce");
    await().atMost(DELIVERY).until(() -> postedAbout("acme/alerts") == 1);
    assertThat(posted)
        .anySatisfy(message ->
            assertThat(message)
                .contains("dev.example.CheckoutTest#chargesCardOnce in acme/alerts")
                .contains("flaky on 3 commits in the last 7 days"));

    ci.flakyOn("c4", "chargesCardOnce");
    awaitSuspects("acme/alerts", 4);
    assertThat(alertsFor("acme/alerts")).isEqualTo(1);
  }

  @Test
  void alertIsSentAgainAfterSlackFails() throws Exception {
    failuresLeft.set(2);
    CiUploads ci = new CiUploads(mvc, "acme/retries");
    for (String commit : List.of("c1", "c2", "c3")) {
      ci.flakyOn(commit, "refundsTwice");
    }

    await().atMost(DELIVERY).until(() -> postedAbout("acme/retries") == 1);
    var tries =
        jdbc.sql(
                """
                select attempts, extract(epoch from sent_at - raised_at) * 1000 as millis
                from alerts where repo = 'acme/retries'
                """)
            .query((rs, row) -> List.of(rs.getLong("attempts"), rs.getLong("millis")))
            .single();
    assertThat(tries.get(0)).isEqualTo(3);
    // waited 100 ms after the first failure and 200 ms after the second
    assertThat(tries.get(1)).isGreaterThanOrEqualTo(300);
  }

  private long postedAbout(String repo) {
    return posted.stream().filter(message -> message.contains(" in " + repo + " ")).count();
  }

  private long alertsFor(String repo) {
    return jdbc.sql("select count(*) from alerts where repo = :repo")
        .param("repo", repo)
        .query(Long.class)
        .single();
  }

  private void awaitSuspects(String repo, int count) {
    await()
        .atMost(DELIVERY)
        .until(
            () ->
                jdbc.sql("select count(*) from suspects where repo = :repo")
                    .param("repo", repo)
                    .query(Long.class)
                    .single(),
            found -> found == count);
  }
}
