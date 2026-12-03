package dev.flakelab.flakiness;

import static dev.flakelab.CiUploads.CLASS_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.flakelab.CiUploads;
import dev.flakelab.TestInfrastructure;
import dev.flakelab.lab.ExperimentKind;
import dev.flakelab.lab.RerunStore;
import dev.flakelab.lab.Suspect;
import dev.flakelab.lab.TestCase;
import dev.flakelab.verdict.ExperimentIds;
import dev.flakelab.verdict.Verdict;
import dev.flakelab.verdict.VerdictStore;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

@SpringBootTest(properties = "flakelab.lab.enabled=false")
@AutoConfigureMockMvc
@Import(TestInfrastructure.class)
class KnownFlakeLookupTest {

  private static final Duration ANALYSIS = Duration.ofSeconds(30);

  @Autowired MockMvc mvc;
  @Autowired MockMvcTester api;
  @Autowired StringRedisTemplate redis;
  @Autowired RerunStore experiments;
  @Autowired VerdictStore verdicts;
  @Autowired ApplicationEventPublisher changes;

  @Test
  void testThatWasNeverFlakyIsNotKnown() {
    KnownFlake answer = lookup("acme/never", "loadsCart");

    assertThat(answer).isEqualTo(new KnownFlake(false, 0, null, null, null));
  }

  @Test
  void flakyTestIsKnown() throws Exception {
    new CiUploads(mvc, "acme/known").flakyOn("9f2c1e7", "chargesCardOnce");

    await().atMost(ANALYSIS).until(() -> lookup("acme/known", "chargesCardOnce").known());
    KnownFlake answer = lookup("acme/known", "chargesCardOnce");
    assertThat(answer.flakyCommits()).isEqualTo(1);
    assertThat(answer.lastFlakyCommit()).isEqualTo("9f2c1e7");
    assertThat(answer.latestVerdict()).isNull();
  }

  @Test
  void cachedAnswerIsDroppedWhenTheTestTurnsFlaky() throws Exception {
    CiUploads ci = new CiUploads(mvc, "acme/cached");
    lookup("acme/cached", "refundsTwice");
    assertThat(redis.opsForValue().get(key("acme/cached", "refundsTwice"))).isEmpty();

    ci.flakyOn("4b8d0a3", "refundsTwice");
    await().atMost(ANALYSIS).until(() -> lookup("acme/cached", "refundsTwice").known());

    ci.flakyOn("77aa01c", "refundsTwice");
    await().atMost(ANALYSIS).until(() -> lookup("acme/cached", "refundsTwice").flakyCommits() == 2);
    assertThat(redis.opsForValue().get(key("acme/cached", "refundsTwice"))).contains("77aa01c");
  }

  @Test
  void answerHasTheLatestVerdict() throws Exception {
    new CiUploads(mvc, "acme/verdict").flakyOn("c0ffee1", "loadsCart");
    await().atMost(ANALYSIS).until(() -> lookup("acme/verdict", "loadsCart").known());

    Suspect suspect =
        new Suspect("acme/verdict", "unused", "c0ffee1", new TestCase(CLASS_NAME, "loadsCart"));
    long isolation = experiments.startExperiment(suspect, ExperimentKind.ISOLATION);
    verdicts.save(
        suspect, new Verdict.Timing(3, 20), new ExperimentIds(isolation, null, null, null));
    changes.publishEvent(new FlakinessChanged("acme/verdict", CLASS_NAME, "loadsCart"));

    assertThat(lookup("acme/verdict", "loadsCart").latestVerdict()).isEqualTo("TIMING");
  }

  private KnownFlake lookup(String repo, String testName) {
    return api.get()
        .uri("/api/known-flakes")
        .param("repo", repo)
        .param("className", CLASS_NAME)
        .param("testName", testName)
        .exchange()
        .assertThat()
        .hasStatusOk()
        .bodyJson()
        .convertTo(KnownFlake.class)
        .actual();
  }

  private static String key(String repo, String testName) {
    return "flakelab:flakiness:" + repo + ":" + CLASS_NAME + "#" + testName;
  }
}
