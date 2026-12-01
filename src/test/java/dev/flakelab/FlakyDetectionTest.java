package dev.flakelab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class FlakyDetectionTest {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

  private static final String PASSING =
      """
      <testsuite>
        <testcase classname="dev.example.CheckoutTest" name="chargesCardOnce" time="0.4"/>
        <testcase classname="dev.example.CheckoutTest" name="loadsCart" time="0.1"/>
      </testsuite>
      """;

  private static final String FAILING =
      """
      <testsuite>
        <testcase classname="dev.example.CheckoutTest" name="chargesCardOnce" time="1.2">
          <failure message="expected: &lt;1&gt; but was: &lt;2&gt;"/>
        </testcase>
        <testcase classname="dev.example.CheckoutTest" name="loadsCart" time="0.1"/>
      </testsuite>
      """;

  @Autowired MockMvc mvc;
  @Autowired JdbcClient jdbc;

  @BeforeEach
  void emptyDatabase() {
    jdbc.sql("truncate runs cascade").update();
  }

  @Test
  void testThatPassesAndFailsOnTheSameCommitIsFlaky() throws Exception {
    upload("101", "9f2c1e7", PASSING);
    upload("102", "9f2c1e7", FAILING);

    mvc.perform(get("/api/flaky-tests").param("repo", "acme/payments"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].className").value("dev.example.CheckoutTest"))
        .andExpect(jsonPath("$[0].testName").value("chargesCardOnce"))
        .andExpect(jsonPath("$[0].commitSha").value("9f2c1e7"));
  }

  @Test
  void failureOnADifferentCommitIsNotFlaky() throws Exception {
    upload("101", "9f2c1e7", PASSING);
    upload("102", "4b8d0a3", FAILING);

    mvc.perform(get("/api/flaky-tests").param("repo", "acme/payments"))
        .andExpect(jsonPath("$.length()").value(0));
  }

  @Test
  void resentRunIsStoredOnce() throws Exception {
    upload("101", "9f2c1e7", PASSING);
    upload("101", "9f2c1e7", FAILING);

    long results = jdbc.sql("select count(*) from test_results").query(Long.class).single();
    assertThat(results).isEqualTo(2);
  }

  private void upload(String runId, String commit, String report) throws Exception {
    mvc.perform(
            multipart("/api/runs")
                .file(
                    new MockMultipartFile(
                        "reports", "TEST-A.xml", "application/xml", report.getBytes()))
                .param("repo", "acme/payments")
                .param("commit", commit)
                .param("runId", runId))
        .andExpect(status().isAccepted());
  }
}
