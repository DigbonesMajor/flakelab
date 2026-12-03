package dev.flakelab;

import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.flakelab.lab.Suspect;
import dev.flakelab.lab.TestCase;
import dev.flakelab.verdict.Investigator;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** From an upload to an investigation, through both topics, with the lab itself mocked out. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestInfrastructure.class)
class SuspectPipelineTest {

  private static final String REPO = "acme/payments";
  private static final Duration DELIVERY = Duration.ofSeconds(30);

  @Autowired MockMvc mvc;
  @Autowired JdbcClient jdbc;

  @MockitoBean Investigator investigator;

  @Test
  void flakyTestIsInvestigatedWithoutAskingForIt() throws Exception {
    upload("101", "9f2c1e7", report("chargesCardOnce", true));
    upload("102", "9f2c1e7", report("chargesCardOnce", false));

    verify(investigator, timeout(DELIVERY.toMillis()))
        .investigate(
            new Suspect(
                REPO,
                "https://github.com/acme/payments.git",
                "9f2c1e7",
                new TestCase("dev.example.CheckoutTest", "chargesCardOnce")));
  }

  @Test
  void moreFailuresOnTheSameCommitDontStartAnotherInvestigation() throws Exception {
    upload("201", "4b8d0a3", report("refundsTwice", true));
    upload("202", "4b8d0a3", report("refundsTwice", false));
    upload("203", "4b8d0a3", report("refundsTwice", false));
    // a repo's runs are analyzed in order, so once this commit's suspect is investigated,
    // run 203 has been analyzed too
    upload("204", "77aa01c", report("loadsCart", true));
    upload("205", "77aa01c", report("loadsCart", false));

    verify(investigator, timeout(DELIVERY.toMillis())).investigate(testNamed("loadsCart"));
    verify(investigator, times(1)).investigate(testNamed("refundsTwice"));
  }

  @Test
  void everyRunIsPublished() throws Exception {
    upload("301", "c0ffee1", report("chargesCardOnce", true));

    await()
        .atMost(DELIVERY)
        .until(
            () ->
                jdbc.sql("select count(*) from runs where published_at is null")
                    .query(Long.class)
                    .single(),
            unpublished -> unpublished == 0);
  }

  private static Suspect testNamed(String methodName) {
    return argThat(suspect -> suspect.test().methodName().equals(methodName));
  }

  private static String report(String testName, boolean passed) {
    String failure = passed ? "" : "<failure message=\"expected: &lt;1&gt; but was: &lt;2&gt;\"/>";
    return """
    <testsuite>
      <testcase classname="dev.example.CheckoutTest" name="%s" time="0.4">%s</testcase>
    </testsuite>
    """
        .formatted(testName, failure);
  }

  private void upload(String runId, String commit, String report) throws Exception {
    mvc.perform(
            multipart("/api/runs")
                .file(
                    new MockMultipartFile(
                        "reports", "TEST-A.xml", "application/xml", report.getBytes()))
                .param("repo", REPO)
                .param("commit", commit)
                .param("runId", runId))
        .andExpect(status().isAccepted());
  }
}
