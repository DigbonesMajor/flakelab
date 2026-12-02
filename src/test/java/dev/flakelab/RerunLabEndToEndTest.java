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
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The whole rerun lab on a real project, samples/checkout-service, which has two planted bugs: a
 * test that changes the JVM's default locale and never restores it, and a tenant held in a static
 * field where each thread needs its own.
 */
@SpringBootTest(
    properties = {
      "flakelab.lab.isolation-runs=3",
      "flakelab.lab.shuffled-runs=8",
      "flakelab.lab.parallel-runs=4"
    })
@AutoConfigureMockMvc
@Testcontainers
@Import(FixedShuffleSeeds.class)
class RerunLabEndToEndTest {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

  private static final String REPO = "example/checkout-service";
  private static final String PRICE_TEST = "dev.example.checkout.PriceFormatterTest";
  private static final String INVOICE_TEST = "dev.example.checkout.InvoiceNumbersTest";

  @TempDir static Path upstream;

  private static String commitSha;

  @Autowired MockMvc mvc;
  @Autowired FlakyTestQuery flakyTests;
  @Autowired Investigator investigator;

  @BeforeAll
  static void commitSampleProject() throws Exception {
    commitSha = SampleRepo.createIn(upstream, Path.of("samples/checkout-service"));
  }

  @Test
  void orderDependentTestNamesThePolluter() throws Exception {
    upload(
        "ci-101",
        PRICE_TEST,
        """
        <testsuite name="dev.example.checkout.PriceFormatterTest">
          <testcase classname="dev.example.checkout.PriceFormatterTest" name="formatsThousands" time="0.004"/>
          <testcase classname="dev.example.checkout.PriceFormatterTest" name="formatsForGermanCustomers" time="0.002"/>
        </testsuite>
        """);
    upload(
        "ci-102",
        PRICE_TEST,
        """
        <testsuite name="dev.example.checkout.PriceFormatterTest">
          <testcase classname="dev.example.checkout.PriceFormatterTest" name="formatsForGermanCustomers" time="0.002"/>
          <testcase classname="dev.example.checkout.PriceFormatterTest" name="formatsThousands" time="0.004">
            <failure message="expected: &lt;1,234.50&gt; but was: &lt;1.234,50&gt;"/>
          </testcase>
        </testsuite>
        """);

    investigateTheFlakyTestIn(PRICE_TEST);

    latestVerdict(PRICE_TEST, "formatsThousands")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.kind").value("ORDER_DEPENDENT"))
        .andExpect(jsonPath("$.polluter").value("formatsForGermanCustomers"));
  }

  @Test
  void plantedRaceIsConcurrency() throws Exception {
    upload(
        "ci-201",
        INVOICE_TEST,
        """
        <testsuite name="dev.example.checkout.InvoiceNumbersTest">
          <testcase classname="dev.example.checkout.InvoiceNumbersTest" name="numbersAMonthOfAcmeInvoices" time="0.061"/>
          <testcase classname="dev.example.checkout.InvoiceNumbersTest" name="numbersAMonthOfGlobexInvoices" time="0.058"/>
        </testsuite>
        """);
    upload(
        "ci-202",
        INVOICE_TEST,
        """
        <testsuite name="dev.example.checkout.InvoiceNumbersTest">
          <testcase classname="dev.example.checkout.InvoiceNumbersTest" name="numbersAMonthOfAcmeInvoices" time="0.023">
            <failure message="expected: &lt;ACME-000001&gt; but was: &lt;GLOBEX-000001&gt;"/>
          </testcase>
          <testcase classname="dev.example.checkout.InvoiceNumbersTest" name="numbersAMonthOfGlobexInvoices" time="0.058"/>
        </testsuite>
        """);

    investigateTheFlakyTestIn(INVOICE_TEST);

    latestVerdict(INVOICE_TEST, "numbersAMonthOfAcmeInvoices")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.kind").value("CONCURRENCY"))
        .andExpect(jsonPath("$.attempts").value(3 + 8 + 4));
  }

  @Test
  void testWithoutAVerdictIsNotFound() throws Exception {
    latestVerdict(PRICE_TEST, "neverInvestigated").andExpect(status().isNotFound());
  }

  private void investigateTheFlakyTestIn(String className) {
    List<FlakyTest> flaky =
        flakyTests.findFlakyTests(REPO).stream()
            .filter(test -> test.className().equals(className))
            .toList();
    assertThat(flaky).hasSize(1);

    FlakyTest found = flaky.getFirst();
    assertThat(found.commitSha()).isEqualTo(commitSha);
    investigator.investigate(
        new Suspect(
            REPO,
            upstream.toUri().toString(),
            found.commitSha(),
            new TestCase(found.className(), found.testName())));
  }

  private ResultActions latestVerdict(String className, String testName) throws Exception {
    return mvc.perform(
        get("/api/verdicts/latest")
            .param("repo", REPO)
            .param("className", className)
            .param("testName", testName));
  }

  private void upload(String runId, String className, String report) throws Exception {
    mvc.perform(
            multipart("/api/runs")
                .file(
                    new MockMultipartFile(
                        "reports",
                        "TEST-" + className + ".xml",
                        "application/xml",
                        report.getBytes()))
                .param("repo", REPO)
                .param("commit", commitSha)
                .param("runId", runId))
        .andExpect(status().isAccepted());
  }
}
