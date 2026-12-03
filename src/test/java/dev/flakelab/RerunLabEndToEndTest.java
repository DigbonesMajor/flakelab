package dev.flakelab;

import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.flakelab.lab.SampleRepo;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * The whole pipeline on a real project, samples/checkout-service, which has two planted bugs: a
 * test that changes the JVM's default locale and never restores it, and a tenant held in a static
 * field where each thread needs its own. Nothing but CI uploads starts an investigation.
 */
@SpringBootTest(
    properties = {
      "flakelab.lab.workers=1",
      "flakelab.lab.isolation-runs=3",
      "flakelab.lab.shuffled-runs=8",
      "flakelab.lab.parallel-runs=4"
    })
@AutoConfigureMockMvc
@Import({TestInfrastructure.class, FixedShuffleSeeds.class})
class RerunLabEndToEndTest {

  private static final String REPO = "example/checkout-service";
  private static final String PRICE_TEST = "dev.example.checkout.PriceFormatterTest";
  private static final String INVOICE_TEST = "dev.example.checkout.InvoiceNumbersTest";

  @TempDir static Path upstream;

  private static String commitSha;

  @Autowired MockMvc mvc;

  @BeforeAll
  static void commitSampleProject() throws Exception {
    commitSha = SampleRepo.createIn(upstream.resolve(REPO), Path.of("samples/checkout-service"));
  }

  @DynamicPropertySource
  static void cloneFromTheSampleRepo(DynamicPropertyRegistry registry) {
    registry.add("flakelab.lab.repo-url-template", () -> upstream.toUri() + "{repo}");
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

    awaitVerdict(PRICE_TEST, "formatsThousands")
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

    awaitVerdict(INVOICE_TEST, "numbersAMonthOfAcmeInvoices")
        .andExpect(jsonPath("$.kind").value("CONCURRENCY"))
        .andExpect(jsonPath("$.attempts").value(3 + 8 + 4));
  }

  @Test
  void testWithoutAVerdictIsNotFound() throws Exception {
    latestVerdict(PRICE_TEST, "neverInvestigated").andExpect(status().isNotFound());
  }

  private ResultActions awaitVerdict(String className, String testName) {
    return await()
        .atMost(Duration.ofMinutes(5))
        .pollInterval(Duration.ofSeconds(1))
        .until(
            () -> latestVerdict(className, testName),
            verdict -> verdict.andReturn().getResponse().getStatus() == 200);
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
