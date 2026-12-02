package dev.flakelab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.flakelab.detect.FlakyTest;
import dev.flakelab.detect.FlakyTestQuery;
import dev.flakelab.lab.SampleRepo;
import dev.flakelab.lab.Suspect;
import dev.flakelab.lab.TestCase;
import dev.flakelab.verdict.Investigator;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The whole of Phase 2 on a real project: samples/checkout-service has a test that changes the
 * JVM's default locale and never restores it, which breaks the price formatting tests after it.
 */
@SpringBootTest(properties = {"flakelab.lab.isolation-runs=3", "flakelab.lab.shuffled-runs=8"})
@AutoConfigureMockMvc
@Testcontainers
@Import(FixedShuffleSeeds.class)
class OrderDependentEndToEndTest {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

  private static final String REPO = "example/checkout-service";
  private static final String TEST_CLASS = "dev.example.checkout.PriceFormatterTest";

  private static final String PASSING_RUN =
      """
      <testsuite name="dev.example.checkout.PriceFormatterTest">
        <testcase classname="dev.example.checkout.PriceFormatterTest" name="formatsThousands" time="0.004"/>
        <testcase classname="dev.example.checkout.PriceFormatterTest" name="formatsForGermanCustomers" time="0.002"/>
      </testsuite>
      """;

  private static final String FAILING_RUN =
      """
      <testsuite name="dev.example.checkout.PriceFormatterTest">
        <testcase classname="dev.example.checkout.PriceFormatterTest" name="formatsForGermanCustomers" time="0.002"/>
        <testcase classname="dev.example.checkout.PriceFormatterTest" name="formatsThousands" time="0.004">
          <failure message="expected: &lt;1,234.50&gt; but was: &lt;1.234,50&gt;"/>
        </testcase>
      </testsuite>
      """;

  @TempDir Path upstream;

  @Autowired MockMvc mvc;
  @Autowired FlakyTestQuery flakyTests;
  @Autowired Investigator investigator;

  @Test
  void orderDependentTestNamesThePolluter() throws Exception {
    String commitSha = SampleRepo.createIn(upstream, Path.of("samples/checkout-service"));
    upload("ci-101", commitSha, PASSING_RUN);
    upload("ci-102", commitSha, FAILING_RUN);

    List<FlakyTest> flaky = flakyTests.findFlakyTests(REPO);
    assertThat(flaky).containsExactly(new FlakyTest(TEST_CLASS, "formatsThousands", commitSha));

    FlakyTest found = flaky.getFirst();
    investigator.investigate(
        new Suspect(
            REPO,
            upstream.toUri().toString(),
            found.commitSha(),
            new TestCase(found.className(), found.testName())));

    mvc.perform(
            get("/api/verdicts/latest")
                .param("repo", REPO)
                .param("className", TEST_CLASS)
                .param("testName", "formatsThousands"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.kind").value("ORDER_DEPENDENT"))
        .andExpect(jsonPath("$.polluter").value("formatsForGermanCustomers"));
  }

  @Test
  void testWithoutAVerdictIsNotFound() throws Exception {
    mvc.perform(
            get("/api/verdicts/latest")
                .param("repo", REPO)
                .param("className", TEST_CLASS)
                .param("testName", "neverInvestigated"))
        .andExpect(status().isNotFound());
  }

  private void upload(String runId, String commitSha, String report) throws Exception {
    mvc.perform(
            multipart("/api/runs")
                .file(
                    new MockMultipartFile(
                        "reports",
                        "TEST-" + TEST_CLASS + ".xml",
                        "application/xml",
                        report.getBytes()))
                .param("repo", REPO)
                .param("commit", commitSha)
                .param("runId", runId))
        .andExpect(status().isAccepted());
  }
}
